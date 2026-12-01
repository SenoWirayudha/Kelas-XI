<?php

namespace App\Http\Controllers\Api;

use App\Exceptions\BookingException;
use App\Http\Controllers\Controller;
use App\Models\Schedule;
use App\Services\PendingOrderCleanupService;
use App\Services\TicketOrderService;
use App\Support\ApiAuth;
use Illuminate\Http\Request;

class OrderController extends Controller
{
    public function __construct(
        private readonly PendingOrderCleanupService $pendingOrderCleanupService,
        private readonly TicketOrderService $ticketOrderService
    ) {
    }

    /**
     * POST /api/v1/orders
     * Body: { schedule_id, seats: [1,2,3], user_id? }
     *
     * Creates a pending order, locks the requested seats inside a DB
     * transaction (guarded by the unique schedule+seat constraint) and
     * generates QR tickets. The heavy lifting lives in TicketOrderService so
     * the staff cashier shares exactly the same rules.
     */
    public function store(Request $request)
    {
        $this->pendingOrderCleanupService->cleanupExpiredPendingOrders();

        $validated = $request->validate([
            'schedule_id' => 'required|integer|exists:schedules,id',
            // Hard cap per order: seats are locked, so unlimited arrays are abuse.
            'seats'       => 'required|array|min:1|max:10',
            'seats.*'     => 'integer|distinct|exists:seats,id',
            'user_id'     => 'nullable|integer|exists:users,id',
        ], [
            'seats.max' => 'Maksimal 10 kursi per pemesanan.',
            'seats.*.distinct' => 'Kursi yang sama tidak boleh dipilih dua kali.',
        ]);

        // The owner of the order must be the token holder, never a body id alone.
        if (!empty($validated['user_id']) && !ApiAuth::owns($request, (int) $validated['user_id'])) {
            return response()->json([
                'success' => false,
                'message' => 'Anda tidak berhak membuat pesanan untuk akun ini.',
            ], 403);
        }

        $schedule = Schedule::findOrFail($validated['schedule_id']);

        try {
            $order = $this->ticketOrderService->create($schedule, $validated['seats'], [
                'user_id' => $validated['user_id'] ?? null,
                'status'  => 'pending',
                'channel' => 'online',
            ]);
        } catch (BookingException $e) {
            return response()->json([
                'success' => false,
                'message' => $e->getMessage(),
                'data'    => ['seat_codes' => $e->seatCodes],
            ], $e->status);
        }

        $order->load(['orderSeats.seat', 'tickets']);

        return response()->json([
            'success' => true,
            'data'    => [
                'order_id'    => $order->id,
                'order_code'  => $order->order_code,
                'ticket_code' => $order->ticket_code,
                'total_price' => (float) $order->total_price,
                'status'      => $order->status,
                'expired_at'  => $order->expired_at->toIso8601String(),
                'seats'       => $order->orderSeats->map(fn ($os) => [
                    'seat_id'   => $os->seat_id,
                    'seat_code' => $os->seat->seat_code,
                    'price'     => (float) $os->price,
                ]),
                'tickets'     => $order->tickets->map(fn ($t) => [
                    'ticket_id' => $t->id,
                    'qr_code'   => $t->qr_code,
                    'seat_id'   => $t->seat_id,
                ]),
            ],
        ], 201);
    }
}

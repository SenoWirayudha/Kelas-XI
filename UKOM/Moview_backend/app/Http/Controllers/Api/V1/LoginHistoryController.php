<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Services\LoginHistoryService;
use App\Support\ApiAuth;
use Carbon\Carbon;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * Riwayat Login: the signed-in user's 20 most recent successful logins,
 * newest first. The row matching the current request's device (and IP when
 * it still matches) is flagged `is_current` for the "Perangkat ini" badge.
 */
class LoginHistoryController extends Controller
{
    public function index(Request $request)
    {
        $user = ApiAuth::user($request);

        if (! $user) {
            return response()->json([
                'success' => false,
                'message' => 'Unauthorized',
            ], 401);
        }

        try {
            $rows = DB::table('login_history')
                ->where('user_id', $user->id)
                ->orderByDesc('created_at')
                ->orderByDesc('id')
                ->limit(20)
                ->get();

            $currentLabel = LoginHistoryService::deviceLabel($request->userAgent());
            $currentIp = LoginHistoryService::clientIp($request);

            $currentId = $this->currentRowId($rows, $currentLabel, $currentIp);

            $timezone = config('app.timezone', 'Asia/Jakarta');

            $history = $rows->map(function ($row) use ($currentId, $timezone) {
                $createdAt = $row->created_at
                    ? Carbon::parse($row->created_at, $timezone)
                    : null;

                return [
                    'id' => (int) $row->id,
                    'device_label' => $row->device_label,
                    'ip_address' => $row->ip_address,
                    'login_method' => $row->login_method,
                    'created_at' => $createdAt?->toIso8601String(),
                    // Epoch milliseconds, so the app can format "2 jam lalu"
                    // without guessing the server's timezone.
                    'created_at_ts' => $createdAt ? $createdAt->getTimestamp() * 1000 : null,
                    'is_current' => $row->id === $currentId,
                ];
            })->values();

            return response()->json([
                'success' => true,
                'data' => [
                    'current_device' => [
                        'device_label' => $currentLabel,
                        'ip_address' => $currentIp,
                    ],
                    'history' => $history,
                ],
            ]);
        } catch (\Throwable $e) {
            return response()->json([
                'success' => false,
                'message' => 'Gagal memuat riwayat login.',
            ], 500);
        }
    }

    /**
     * The row that represents this session: newest matching device + IP, then
     * newest matching device only (mobile IPs change between login and opening
     * this screen), otherwise null.
     */
    private function currentRowId($rows, string $deviceLabel, string $ip): ?int
    {
        foreach ($rows as $row) {
            if ($row->device_label === $deviceLabel && $row->ip_address === $ip) {
                return (int) $row->id;
            }
        }

        foreach ($rows as $row) {
            if ($row->device_label === $deviceLabel) {
                return (int) $row->id;
            }
        }

        return null;
    }
}

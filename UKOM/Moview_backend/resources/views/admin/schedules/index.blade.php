@extends('layouts.admin')

@section('title', 'Jadwal Tayang')
@section('page-title', 'Jadwal Tayang')
@section('page-subtitle', 'Kelola jadwal penayangan film di bioskop')

@section('content')
@php
    $listReturn = \App\Support\ReturnUrl::current();
    $tab = $tab ?? 'reguler';
    $isFestivalTab = $tab === 'festival';
    // Keep any current query (search/filter in the future) when switching tabs.
    $tabLink = function (string $target) use ($panelPrefix) {
        $query = request()->query();
        unset($query['page']);
        $query['tab'] = $target;

        return route($panelPrefix.'.schedules.index', $query);
    };
@endphp
<div class="p-0 sm:p-6">

    {{-- Alert --}}
    @if(session('success'))
        <div class="mb-4 px-4 py-3 bg-green-100 border border-green-400 text-green-800 rounded-lg flex items-center">
            <i class="fas fa-check-circle mr-2"></i> {{ session('success') }}
        </div>
    @endif
    @if(session('error'))
        <div class="mb-4 px-4 py-3 bg-red-100 border border-red-400 text-red-800 rounded-lg flex items-center">
            <i class="fas fa-circle-exclamation mr-2"></i> {{ session('error') }}
        </div>
    @endif

    {{-- Existing schedules whose film program belongs to another network: reported, not deleted. --}}
    @if(!empty($networkViolations) && $networkViolations->isNotEmpty())
        <div class="mb-6 rounded-lg border border-amber-300 bg-amber-50 p-4 text-sm text-amber-900">
            <p class="mb-2 font-semibold">
                <i class="fas fa-triangle-exclamation mr-2"></i>
                {{ $networkViolations->count() }} jadwal lama memakai film dari program jaringan lain
            </p>
            <p class="mb-3 text-amber-800">
                Jadwal ini tidak dihapus otomatis. Silakan tinjau dan hapus manual bila perlu.
            </p>
            <ul class="max-h-56 space-y-1 overflow-y-auto">
                @foreach($networkViolations as $violation)
                    <li class="flex flex-wrap items-center gap-x-2">
                        <span class="font-medium">{{ $violation->movie?->title ?? 'Film tidak ditemukan' }}</span>
                        <span class="text-amber-700">
                            ({{ $violation->studio?->cinema?->cinema_name ?? 'Bioskop' }} ·
                            {{ $violation->studio?->studio_name ?? 'Studio' }} ·
                            {{ \Illuminate\Support\Carbon::parse($violation->show_date)->format('d M Y') }} {{ \Illuminate\Support\Carbon::parse($violation->show_time)->format('H:i') }})
                        </span>
                    </li>
                @endforeach
            </ul>
        </div>
    @endif

    {{-- Header action --}}
    <div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <p class="text-gray-500 text-sm">
            Total:
            <strong>{{ $schedules->total() }}</strong>
            {{ $isFestivalTab ? 'sesi festival' : 'jadwal reguler' }}
        </p>
        @if($isFestivalTab)
            <a href="{{ route($panelPrefix.'.events.index') }}"
               class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-gray-100 px-4 py-2 text-sm font-medium text-gray-700 transition hover:bg-gray-200">
                <i class="fas fa-calendar-days mr-2"></i> Kelola Sesi Festival
            </a>
        @else
            <a href="{{ \App\Support\ReturnUrl::add(route($panelPrefix.'.schedules.create'), $listReturn) }}"
               class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white transition hover:bg-blue-700">
                <i class="fas fa-plus mr-2"></i> Tambah Jadwal
            </a>
        @endif
    </div>

    {{-- Tabs: Reguler (default) / Festival --}}
    <div class="mb-4 border-b border-gray-200">
        <nav class="-mb-px flex space-x-8">
            <a href="{{ $tabLink('reguler') }}" @if(!$isFestivalTab) aria-current="page" @endif
               class="whitespace-nowrap py-4 px-1 border-b-2 font-medium text-sm transition-colors duration-200 {{ !$isFestivalTab ? 'border-blue-600 text-blue-600' : 'border-transparent text-gray-500 hover:text-gray-700 hover:border-gray-300' }}">
                <i class="fas fa-film mr-2"></i>
                Reguler ({{ $regulerCount }})
            </a>
            <a href="{{ $tabLink('festival') }}" @if($isFestivalTab) aria-current="page" @endif
               class="whitespace-nowrap py-4 px-1 border-b-2 font-medium text-sm transition-colors duration-200 {{ $isFestivalTab ? 'border-blue-600 text-blue-600' : 'border-transparent text-gray-500 hover:text-gray-700 hover:border-gray-300' }}">
                <i class="fas fa-star mr-2"></i>
                Festival ({{ $festivalCount }})
            </a>
        </nav>
    </div>

    {{-- Table --}}
    <div class="overflow-x-auto rounded-xl bg-white shadow">
        <table class="mv-table min-w-[980px] divide-y divide-gray-200 text-sm">
            <thead class="bg-gray-50">
                <tr>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">#</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Film</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Bioskop</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Studio</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Studio Type</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Tanggal</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Jam</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Harga</th>
                    <th class="px-4 py-3 text-left font-semibold text-gray-600">Status</th>
                    <th class="px-4 py-3 text-center font-semibold text-gray-600">Aksi</th>
                </tr>
            </thead>
            <tbody class="divide-y divide-gray-100">
                @forelse($schedules as $schedule)
                <tr class="hover:bg-gray-50 transition">
                    <td class="px-4 py-3 text-gray-400">{{ $loop->iteration + ($schedules->currentPage() - 1) * $schedules->perPage() }}</td>
                    <td class="px-4 py-3">
                        @if($isFestivalTab)
                            <div class="flex flex-wrap items-center gap-2">
                                <span class="font-medium text-gray-800">
                                    {{ $schedule->session_title ?: ($schedule->movie->title ?? 'Sesi Festival') }}
                                </span>
                                <span class="inline-flex px-2 py-0.5 bg-purple-100 text-purple-700 rounded text-[10px] font-semibold uppercase tracking-wide">Festival</span>
                            </div>
                            @if($schedule->event)
                                <p class="mt-0.5 text-xs text-gray-400">{{ $schedule->event->title }}</p>
                            @endif
                        @else
                            <span class="font-medium text-gray-800">{{ $schedule->movie->title ?? '-' }}</span>
                        @endif
                    </td>
                    <td class="px-4 py-3 text-gray-600">{{ $schedule->studio->cinema->cinema_name ?? '-' }}</td>
                    <td class="px-4 py-3 text-gray-600">{{ $schedule->studio->studio_name ?? '-' }}</td>
                    <td class="px-4 py-3 text-gray-600">{{ $schedule->studio->studio_type ?? 'Regular 2D' }}</td>
                    <td class="px-4 py-3 text-gray-600">{{ \Carbon\Carbon::parse($schedule->show_date)->isoFormat('D MMM Y') }}</td>
                    <td class="px-4 py-3 text-gray-600">{{ substr($schedule->show_time, 0, 5) }}</td>
                    <td class="px-4 py-3 text-gray-700 font-medium">
                        @php $range = \App\Http\Controllers\Admin\ScheduleController::priceRangeFor($schedule); @endphp
                        @if($range['min'] === $range['max'])
                            Rp {{ number_format($range['min'], 0, ',', '.') }}
                        @else
                            Rp {{ number_format($range['min'], 0, ',', '.') }}
                            <span class="text-gray-400">–</span>
                            Rp {{ number_format($range['max'], 0, ',', '.') }}
                        @endif
                    </td>
                    <td class="px-4 py-3">
                        @if(($schedule->status ?? 'active') === 'active')
                            <span class="inline-flex px-2 py-0.5 bg-green-100 text-green-700 rounded text-xs font-semibold">active</span>
                        @elseif(($schedule->status ?? 'active') === 'expired')
                            <span class="inline-flex px-2 py-0.5 bg-gray-200 text-gray-700 rounded text-xs font-semibold">expired</span>
                        @else
                            <span class="inline-flex px-2 py-0.5 bg-red-100 text-red-700 rounded text-xs font-semibold">{{ $schedule->status }}</span>
                        @endif
                    </td>
                    <td class="px-4 py-3 text-center">
                        <div class="flex items-center justify-center gap-2">
                            @if($isFestivalTab)
                                {{-- Festival sessions keep the existing session flow: edit locks
                                     time/studio/line-up once orders exist, and delete is refused
                                     when a session already has orders. --}}
                                <a href="{{ route($panelPrefix.'.events.sessions.edit', [$schedule->event_id, $schedule->id]) }}"
                                   class="inline-flex items-center px-3 py-1.5 bg-amber-100 hover:bg-amber-200 text-amber-700 rounded-lg text-xs font-medium transition">
                                    <i class="fas fa-pen mr-1"></i> Edit
                                </a>
                                <form action="{{ route($panelPrefix.'.events.sessions.destroy', [$schedule->event_id, $schedule->id]) }}" method="POST"
                                      onsubmit="return requireConfirm(event, 'Hapus sesi festival ini?', { form: this })">
                                    @csrf
                                    @method('DELETE')
                                    <button type="submit"
                                            class="inline-flex items-center px-3 py-1.5 bg-red-100 hover:bg-red-200 text-red-700 rounded-lg text-xs font-medium transition">
                                        <i class="fas fa-trash mr-1"></i> Hapus
                                    </button>
                                </form>
                            @else
                                <a href="{{ \App\Support\ReturnUrl::add(route($panelPrefix.'.schedules.edit', $schedule->id), $listReturn) }}"
                                   class="inline-flex items-center px-3 py-1.5 bg-amber-100 hover:bg-amber-200 text-amber-700 rounded-lg text-xs font-medium transition">
                                    <i class="fas fa-pen mr-1"></i> Edit
                                </a>
                                <form action="{{ route($panelPrefix.'.schedules.destroy', $schedule->id) }}" method="POST"
                                      onsubmit="return requireConfirm(event, 'Hapus jadwal ini?', { form: this })">
                                    @csrf
                                    @method('DELETE')
                                    <input type="hidden" name="return" value="{{ $listReturn }}">
                                    <button type="submit"
                                            class="inline-flex items-center px-3 py-1.5 bg-red-100 hover:bg-red-200 text-red-700 rounded-lg text-xs font-medium transition">
                                        <i class="fas fa-trash mr-1"></i> Hapus
                                    </button>
                                </form>
                            @endif
                        </div>
                    </td>
                </tr>
                @empty
                <tr>
                    <td colspan="10" class="px-4 py-10 text-center text-gray-400">
                        <i class="fas fa-calendar-times text-3xl mb-2 block"></i>
                        {{ $isFestivalTab ? 'Belum ada sesi festival.' : 'Belum ada jadwal tayang.' }}
                    </td>
                </tr>
                @endforelse
            </tbody>
        </table>
    </div>

    {{-- Pagination --}}
    @if($schedules->hasPages())
        <div class="mt-4">{{ $schedules->links() }}</div>
    @endif

</div>
@endsection

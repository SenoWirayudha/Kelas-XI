@extends('layouts.admin')

@section('title', 'Edit Jadwal')
@section('page-title', 'Edit Jadwal')
@section('page-subtitle', 'Perbarui jadwal tayang film')

@section('content')
@php
    $returnUrl = \App\Support\ReturnUrl::fromRequest(request());
    $backUrl = $returnUrl ?? route($panelPrefix.'.schedules.index');
@endphp
<div class="max-w-2xl p-0 sm:p-6">

    <div class="mb-4">
        <a href="{{ $backUrl }}" data-no-history
           class="inline-flex items-center text-sm text-gray-500 hover:text-gray-800 transition">
            <i class="fas fa-arrow-left mr-2"></i> Kembali ke Daftar Jadwal
        </a>
    </div>

    <div class="bg-white rounded-xl shadow p-6">

        @if($errors->any())
            <div class="mb-4 px-4 py-3 bg-red-50 border border-red-300 text-red-700 rounded-lg text-sm">
                <ul class="list-disc list-inside space-y-1">
                    @foreach($errors->all() as $error)
                        <li>{{ $error }}</li>
                    @endforeach
                </ul>
            </div>
        @endif

        <form action="{{ route($panelPrefix.'.schedules.update', $schedule->id) }}" method="POST" x-data="scheduleForm()" x-init="init()">
            @csrf
            @method('PUT')
            <input type="hidden" name="return" value="{{ $returnUrl }}">

            <div class="mb-5">
                <label class="block text-sm font-medium text-gray-700 mb-1">Movie <span class="text-red-500">*</span></label>
                <select name="movie_id" required
                        class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    <option value="">-- Pilih Film --</option>
                    @foreach($movies as $movie)
                        <option value="{{ $movie->id }}" {{ old('movie_id', $schedule->movie_id) == $movie->id ? 'selected' : '' }}>
                            {{ $movie->title }}{{ $movie->release_date ? ' — Rilis: ' . \Carbon\Carbon::parse($movie->release_date)->translatedFormat('d M Y') : '' }}
                        </option>
                    @endforeach
                </select>
            </div>

            {{-- Cinema hidden for managers: their own cinema is applied by the backend. --}}
            <div class="mb-5 {{ $isManager ? 'hidden' : '' }}">
                <label class="block text-sm font-medium text-gray-700 mb-1">Cinema <span class="text-red-500">*</span></label>
                <select name="cinema_id" {{ $isManager ? '' : 'required' }}
                        x-model="cinemaId"
                        @change="onCinemaChanged()"
                        class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    <option value="">-- Pilih Bioskop --</option>
                    @foreach($cinemas as $cinema)
                        <option value="{{ $cinema->id }}" {{ old('cinema_id', $schedule->studio->cinema_id ?? '') == $cinema->id ? 'selected' : '' }}>
                            {{ $cinema->cinema_name }}{{ $cinema->city ? ' — ' . $cinema->city : '' }}
                        </option>
                    @endforeach
                </select>
            </div>

            <div class="mb-5">
                <label class="block text-sm font-medium text-gray-700 mb-1">Studio <span class="text-red-500">*</span></label>
                <select name="studio_id" required
                        x-model="selectedStudioId"
                        :disabled="!cinemaId || loadingStudios"
                        :class="(!cinemaId || loadingStudios) ? 'bg-gray-100 text-gray-400 cursor-not-allowed' : ''"
                        class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    <option value="" x-text="cinemaId ? '-- Pilih Studio --' : 'Pilih bioskop terlebih dahulu'"></option>
                </select>
                <p class="text-xs text-gray-400 mt-1" x-show="!cinemaId">Pilih bioskop terlebih dahulu untuk memfilter studio.</p>
            </div>

            <div class="mb-5 grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-1">Show Date <span class="text-red-500">*</span></label>
                    <input type="date" name="show_date" required
                           value="{{ old('show_date', \Carbon\Carbon::parse($schedule->show_date)->format('Y-m-d')) }}"
                           class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                </div>
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-1">Show Time <span class="text-red-500">*</span></label>
                    <input type="text" name="show_time" required
                           value="{{ old('show_time', substr($schedule->show_time, 0, 5)) }}"
                           placeholder="17:30"
                           inputmode="numeric" maxlength="5"
                           pattern="([01][0-9]|2[0-3]):[0-5][0-9]"
                           title="Format 24 jam, contoh: 17:30"
                           oninput="this.value = this.value.replace(/\D/g,'').slice(0,4).replace(/^(\d{2})/, '$1:')"
                           class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    <p class="text-xs text-gray-400 mt-1">Format 24 jam (WIB), contoh: 17:30</p>
                </div>
            </div>

            {{-- Harga dasar (Reguler). Tipe kursi lain menambah nominal di bawah. --}}
            <div class="mb-6">
                <label class="block text-sm font-medium text-gray-700 mb-1">Harga Dasar (Reguler) (Rp) <span class="text-red-500">*</span></label>
                <input type="text" inputmode="numeric" autocomplete="off" required
                       :value="basePrice ? formatRupiah(basePrice) : ''"
                       @input="basePrice = parseRupiah($event.target.value)"
                       class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none"
                       placeholder="Contoh: 34.000">
                <input type="hidden" name="ticket_price" :value="basePrice">
                <p class="mt-1 text-xs text-gray-400">Tulis dengan atau tanpa titik, contoh: 34.000</p>
                <div class="mt-3 rounded-lg border border-gray-200 bg-gray-50 p-3">
                    <p class="mb-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Pratinjau harga kursi</p>
                    <template x-if="selectedStudio && priceRange()">
                        <div>
                            <p class="text-base font-semibold text-gray-900" x-text="priceRange()"></p>
                            <p class="mt-0.5 text-xs text-gray-500" x-text="priceDetail()"></p>
                        </div>
                    </template>
                    <p class="text-xs text-gray-400" x-show="!selectedStudio">Pilih studio untuk melihat pratinjau harga.</p>
                    <p class="text-xs text-gray-400" x-show="selectedStudio && !priceRange()">Studio ini belum punya kursi.</p>
                </div>
            </div>

            <div class="flex flex-wrap items-center gap-3">
                <button type="submit"
                        class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-blue-600 px-6 py-2 text-sm font-medium text-white transition hover:bg-blue-700">
                    <i class="fas fa-save mr-2"></i> Update Jadwal
                </button>
                <a href="{{ $backUrl }}"
                   data-no-history
                   class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-gray-100 px-6 py-2 text-sm font-medium text-gray-700 transition hover:bg-gray-200">
                    Batal
                </a>
            </div>
        </form>
    </div>
</div>

<script>
function scheduleForm() {
    // Effective cinema: managers always use their own (the select is hidden).
    const lockedCinemaId = @json($lockedCinemaId);
    return {
        cinemaId: lockedCinemaId != null
            ? String(lockedCinemaId)
            : '{{ old('cinema_id', $schedule->studio->cinema_id ?? '') }}',
        basePrice: {{ (int) old('ticket_price', (int) $schedule->ticket_price) }},
        studios: [],
        selectedStudioId: '{{ old('studio_id', $schedule->studio_id) }}',
        loadingStudios: false,
        get selectedStudio() {
            return this.studios.find(s => String(s.id) === String(this.selectedStudioId)) || null;
        },
        formatRupiah(value) {
            return new Intl.NumberFormat('id-ID').format(Number(value) || 0);
        },
        // "34.000" -> 34000, so the typed separators never reach the server.
        parseRupiah(raw) {
            return Number(String(raw || '').replace(/\D/g, '')) || 0;
        },
        // Price of each seat type in use = base price + that type's surcharge.
        priceRows() {
            const studio = this.selectedStudio;
            if (!studio) return [];
            const base = Number(this.basePrice) || 0;
            return (studio.surcharges || []).map(t => ({
                label: t.label,
                price: base + Number(t.surcharge || 0),
            }));
        },
        priceRange() {
            const rows = this.priceRows();
            if (!rows.length) return '';
            const prices = rows.map(r => r.price);
            const min = Math.min(...prices);
            const max = Math.max(...prices);
            return min === max
                ? 'Rp ' + this.formatRupiah(min)
                : 'Rp ' + this.formatRupiah(min) + ' \u2013 Rp ' + this.formatRupiah(max);
        },
        priceDetail() {
            return this.priceRows()
                .map(r => r.label + ' ' + this.formatRupiah(r.price))
                .join(' \u00b7 ');
        },
        init() {
            if (this.cinemaId) {
                this.loadStudios('{{ old('studio_id', $schedule->studio_id) }}');
            } else {
                this.resetStudios();
            }
        },
        /** Cinema switched: drop the studio and everything derived from it. */
        onCinemaChanged() {
            this.resetStudios();
            if (this.cinemaId) this.loadStudios(null);
        },
        resetStudios() {
            this.studios = [];
            this.selectedStudioId = '';
            const select = document.querySelector('select[name="studio_id"]');
            if (!select) return;
            while (select.options.length > 1) select.remove(1);
            select.options[0].textContent = this.cinemaId
                ? '-- Pilih Studio --'
                : 'Pilih bioskop terlebih dahulu';
            select.value = '';
        },
        loadStudios(preselect) {
            const select = document.querySelector('select[name="studio_id"]');
            if (!select) return;

            if (!this.cinemaId) {
                this.resetStudios();
                return;
            }

            this.loadingStudios = true;
            fetch(`/{{ $panelPrefix }}/cinemas/${this.cinemaId}/studios`)
                .then(r => r.json())
                .then(studios => {
                    this.studios = Array.isArray(studios) ? studios : [];
                    while (select.options.length > 1) select.remove(1);
                    select.options[0].textContent = '-- Pilih Studio --';
                    this.studios.forEach(s => {
                        const opt = document.createElement('option');
                        opt.value = s.id;
                        opt.textContent = `${s.studio_name} (${s.total_seats} kursi)`;
                        select.appendChild(opt);
                    });

                    const wanted = preselect == null ? '' : String(preselect);
                    this.selectedStudioId = this.studios.some(s => String(s.id) === wanted)
                        ? wanted
                        : '';
                })
                .catch(() => {
                    this.studios = [];
                    this.selectedStudioId = '';
                })
                .finally(() => {
                    this.loadingStudios = false;
                });
        }
    }
}
</script>
@endsection

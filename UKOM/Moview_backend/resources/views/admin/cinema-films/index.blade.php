@extends('layouts.admin')

@section('title', 'Film Bioskop')
@section('page-title', 'Film Bioskop')
@section('page-subtitle', 'Atur status bioskop, rating LSF, dan program film')

@section('content')

{{-- Success flash comes from the admin layout; only the error flash is shown here. --}}
@if(session('error'))
    <div class="mb-4 rounded-lg border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-700">
        {{ session('error') }}
    </div>
@endif
@if($errors->any())
    <div class="mb-4 rounded-lg border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-700">
        <ul class="list-inside list-disc space-y-0.5">
            @foreach($errors->all() as $error)
                <li>{{ $error }}</li>
            @endforeach
        </ul>
    </div>
@endif

<div class="mb-4 inline-flex rounded-lg bg-white p-1 shadow">
    <a href="{{ route('admin.cinema-films.index', ['tab' => 'films']) }}"
       class="inline-flex items-center rounded-md px-4 py-2 text-sm font-medium transition {{ $tab === 'films' ? 'bg-blue-600 text-white' : 'text-gray-600 hover:bg-gray-50' }}">
        <i class="fas fa-film mr-2"></i>Daftar Film
    </a>
    <a href="{{ route('admin.cinema-films.index', ['tab' => 'programs']) }}"
       class="inline-flex items-center rounded-md px-4 py-2 text-sm font-medium transition {{ $tab === 'programs' ? 'bg-blue-600 text-white' : 'text-gray-600 hover:bg-gray-50' }}">
        <i class="fas fa-layer-group mr-2"></i>Program
    </a>
</div>

@if($tab === 'films')
@php
    $statusLabels = [
        'now_showing' => ['label' => 'Now Showing', 'class' => 'bg-green-100 text-green-800', 'icon' => 'fa-play-circle', 'dot' => 'bg-green-500'],
        'upcoming' => ['label' => 'Upcoming', 'class' => 'bg-blue-100 text-blue-800', 'icon' => 'fa-clock', 'dot' => 'bg-blue-500'],
        'coming_soon' => ['label' => 'Coming Soon', 'class' => 'bg-orange-100 text-orange-800', 'icon' => 'fa-hourglass-half', 'dot' => 'bg-orange-500'],
    ];
    $hasFilter = $search !== '' || $programFilter !== null;

    // Options for the shared custom dropdown component (x-admin.searchable-select).
    $programsOptionList = $programs->map(fn ($p) => ['id' => (string) $p->id, 'label' => $p->name])->all();
    $filterProgramOptions = array_merge([
        ['id' => '', 'label' => 'Semua Program'],
        ['id' => 'none', 'label' => 'Tanpa Program'],
    ], $programsOptionList);
    $programOptions = array_merge([['id' => '', 'label' => 'Tanpa Program']], $programsOptionList);
    $bulkProgramOptions = array_merge([['id' => '', 'label' => 'Pilih program']], $programsOptionList);
    $statusOptions = collect($statusLabels)->map(fn ($meta, $key) => ['id' => $key, 'label' => $meta['label'], 'color' => $meta['dot']])->values()->all();
    // Extra row action: removes the Theatrical service rows, so the film leaves this list.
    $statusOptions[] = ['id' => 'stopped', 'label' => 'Berhenti tayang', 'color' => 'bg-gray-400'];
    $lsfOptions = array_merge(
        [['id' => '', 'label' => '—']],
        collect(\App\Support\AgeRating::LSF_OPTIONS)->map(fn ($opt) => ['id' => $opt, 'label' => $opt])->all()
    );
@endphp
<div x-data="{ addOpen: false, addSearch: '' }">
    {{-- Toolbar: same shell as the Films page, every control applies itself. --}}
    <div class="mb-6 rounded-lg bg-white p-4 shadow sm:p-6">
        <form method="GET" action="{{ route('admin.cinema-films.index') }}" id="cinemaFilterForm"
              class="flex flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-center sm:justify-between">
            <input type="hidden" name="tab" value="films">
            <div class="flex flex-col gap-3 sm:flex-1 sm:flex-row sm:space-x-4">
                <div class="relative min-w-0 flex-1">
                    <input type="text" name="search" value="{{ $search }}" placeholder="Cari judul film..."
                           class="w-full rounded-lg border border-gray-300 py-2 pl-10 pr-4 focus:outline-none focus:ring-2 focus:ring-blue-500">
                    <i class="fas fa-search absolute left-3 top-3 text-gray-400"></i>
                </div>
                <div class="w-full sm:w-56">
                    <x-admin.searchable-select
                        name="program"
                        :options="$filterProgramOptions"
                        :selected="(string) ($programFilter ?? '')"
                        placeholder="Semua Program"
                        :sort="false"
                        autosubmit
                    />
                </div>
                @if($hasFilter)
                    <a href="{{ route('admin.cinema-films.index', ['tab' => 'films']) }}"
                       class="inline-flex min-h-[40px] items-center justify-center whitespace-nowrap rounded-lg bg-gray-200 px-6 py-2 text-gray-700 transition-colors hover:bg-gray-300">
                        <i class="fas fa-times mr-2"></i>Clear
                    </a>
                @endif
            </div>
            <div class="flex flex-col gap-3 sm:flex-row">
                <button type="button" @click="addOpen = true"
                        class="inline-flex min-h-[40px] w-full items-center justify-center whitespace-nowrap rounded-lg bg-blue-600 px-6 py-2 text-white hover:bg-blue-700 sm:w-auto">
                    <i class="fas fa-plus mr-2"></i>Tambah Film
                </button>
            </div>
        </form>
    </div>

    {{-- Hidden per-row forms, referenced by the form="" attribute on inline controls. --}}
    @if($films)
        @foreach($films as $film)
            <form id="rowForm{{ $film->id }}" method="POST" action="{{ route('admin.cinema-films.update-row', $film->id) }}" class="hidden">
                @csrf
                @method('PUT')
                <input type="hidden" name="theatrical" value="{{ $film->movieServices->contains(fn ($ms) => $ms->service && $ms->service->type === 'theatrical') ? 1 : 0 }}">
            </form>
        @endforeach
    @endif

    <form method="POST" action="{{ route('admin.cinema-films.bulk') }}"
          x-data="{ selected: 0, refresh() { this.selected = this.$el.querySelectorAll('.row-check:checked').length } }"
          @change="refresh()">
        @csrf
        <div x-show="selected > 0" x-cloak
             class="mb-3 flex flex-wrap items-center gap-3 rounded-lg bg-white p-3 shadow">
            <span class="text-sm font-medium text-gray-700">
                <span x-text="selected"></span> film dipilih:
            </span>
            <div class="w-full sm:w-56">
                <x-admin.searchable-select
                    name="action"
                    :options="[
                        ['id' => 'theatrical_on', 'label' => 'Masukkan ke Bioskop'],
                        ['id' => 'theatrical_off', 'label' => 'Keluarkan dari Bioskop'],
                        ['id' => 'program_add', 'label' => 'Masukkan ke Program'],
                        ['id' => 'program_remove', 'label' => 'Keluarkan dari Program'],
                    ]"
                    selected="theatrical_on"
                    placeholder="Pilih aksi"
                    :sort="false"
                />
            </div>
            <div class="w-full sm:w-56">
                <x-admin.searchable-select
                    name="program_id"
                    :options="$bulkProgramOptions"
                    selected=""
                    placeholder="Pilih program"
                    :sort="false"
                />
            </div>
            <button type="submit" class="inline-flex min-h-[40px] items-center justify-center whitespace-nowrap rounded-lg bg-blue-600 px-6 py-2 text-white hover:bg-blue-700">
                <i class="fas fa-check mr-2"></i>Terapkan
            </button>
        </div>

        <div class="overflow-x-auto rounded-lg bg-white shadow">
            <table class="mv-table min-w-[1000px] table-fixed divide-y divide-gray-200 text-sm">
                <thead class="bg-gray-50">
                    <tr>
                        <th style="width:4%" class="px-4 py-3 text-left">
                            <input type="checkbox" id="checkAllFilms" class="rounded border-gray-300">
                        </th>
                        <th style="width:26%" class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-gray-500">Film</th>
                        <th style="width:6%" class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-gray-500">Tahun</th>
                        <th style="width:12%" class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-gray-500">Rating LSF</th>
                        <th style="width:16%" class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-gray-500">Program</th>
                        <th style="width:22%" class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-gray-500">Status</th>
                        <th style="width:14%" class="px-4 py-3 text-right text-xs font-medium uppercase tracking-wider text-gray-500">Aksi</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-gray-200 bg-white">
                    @forelse($films as $film)
                        @php
                            $poster = $film->posters->firstWhere('is_default', true) ?? $film->posters->first();
                            $posterUrl = $poster
                                ? \App\Support\MediaPath::url($poster->media_path)
                                : ($film->default_poster_path ? \App\Support\MediaPath::url($film->default_poster_path) : null);
                            $filmProgramId = optional($film->programs->first())->id;
                            $filmDate = $film->movieServices
                                ->filter(fn ($ms) => $ms->service && $ms->service->type === 'theatrical')
                                ->pluck('release_date')
                                ->filter()
                                ->sort()
                                ->first();
                        @endphp
                        <tr class="hover:bg-gray-50"
                            data-title="{{ $film->title }}"
                            data-release-date="{{ $filmDate }}">
                            <td class="px-4 py-3">
                                <input type="checkbox" name="movie_ids[]" value="{{ $film->id }}" class="row-check rounded border-gray-300">
                            </td>
                            <td class="px-4 py-3">
                                <div class="flex items-center gap-3">
                                    @if($posterUrl)
                                        <img src="{{ $posterUrl }}" alt="{{ $film->title }}" class="h-14 w-10 flex-shrink-0 rounded object-cover">
                                    @else
                                        <div class="flex h-14 w-10 flex-shrink-0 items-center justify-center rounded bg-gray-100 text-gray-400">
                                            <i class="fas fa-film"></i>
                                        </div>
                                    @endif
                                    <div class="min-w-0">
                                        <div class="truncate text-sm font-medium text-gray-900" title="{{ $film->title }}">{{ $film->title }}</div>
                                        @if($film->original_title && $film->original_title !== $film->title)
                                            <div class="truncate text-xs text-gray-400" title="{{ $film->original_title }}">{{ $film->original_title }}</div>
                                        @endif
                                    </div>
                                </div>
                            </td>
                            <td class="whitespace-nowrap px-4 py-3 text-sm text-gray-900">{{ $film->release_year ?: '' }}</td>
                            <td class="px-4 py-3">
                                <x-admin.searchable-select
                                    name="lsf_rating"
                                    :options="$lsfOptions"
                                    :selected="(string) ($film->lsf_rating ?? '')"
                                    placeholder="—"
                                    :form="'rowForm' . $film->id"
                                    :sort="false"
                                    :searchable="false"
                                    autosubmit
                                />
                            </td>
                            <td class="px-4 py-3">
                                <x-admin.searchable-select
                                    name="program_id"
                                    :options="$programOptions"
                                    :selected="(string) ($filmProgramId ?? '')"
                                    placeholder="Tanpa Program"
                                    :form="'rowForm' . $film->id"
                                    :sort="false"
                                    autosubmit
                                />
                            </td>
                            <td class="px-4 py-3">
                                <x-admin.searchable-select
                                    name="status"
                                    :options="$statusOptions"
                                    :selected="(string) ($cinemaStatuses[$film->id] ?? '')"
                                    placeholder="Pilih status"
                                    :form="'rowForm' . $film->id"
                                    :sort="false"
                                    :searchable="false"
                                />
                            </td>
                            <td class="whitespace-nowrap px-4 py-3 text-right text-sm font-medium">
                                <a href="{{ route('admin.films.show', $film->id) }}" title="Detail"
                                   class="inline-flex items-center rounded-lg bg-gray-100 px-2.5 py-1.5 text-xs font-medium text-gray-700 hover:bg-gray-200">
                                    <i class="fas fa-eye mr-1"></i>Detail
                                </a>
                            </td>
                        </tr>
                    @empty
                        <tr>
                            <td colspan="7" class="px-6 py-10 text-center text-sm text-gray-500">Tidak ada film yang cocok dengan filter.</td>
                        </tr>
                    @endforelse
                </tbody>
            </table>
        </div>

        <div class="mt-6">
            {{ $films->links() }}
        </div>
    </form>

    {{-- Add Film from catalog modal: animation follows the landing page list modal. --}}
    <div x-show="addOpen" x-cloak
         x-transition:enter="transition-opacity ease-out duration-200"
         x-transition:enter-start="opacity-0"
         x-transition:enter-end="opacity-100"
         x-transition:leave="transition-opacity ease-in duration-200"
         x-transition:leave-start="opacity-100"
         x-transition:leave-end="opacity-0"
         class="fixed inset-0 z-[120] flex items-center justify-center p-4">
        <div class="absolute inset-0 bg-black/50" @click="addOpen = false"></div>
        <div x-show="addOpen"
             x-transition:enter="transition ease-out duration-[220ms] ease-[cubic-bezier(0.22,0.61,0.36,1)]"
             x-transition:enter-start="opacity-0 translate-y-4 scale-[0.985]"
             x-transition:enter-end="opacity-100 translate-y-0 scale-100"
             x-transition:leave="transition ease-in duration-200"
             x-transition:leave-start="opacity-100 translate-y-0 scale-100"
             x-transition:leave-end="opacity-0 translate-y-4 scale-[0.985]"
             class="relative flex max-h-[90vh] w-full max-w-3xl flex-col rounded-xl bg-white shadow-2xl">
            <div class="flex items-center justify-between border-b border-gray-200 px-5 py-4">
                <h3 class="text-base font-semibold text-gray-900">
                    <i class="fas fa-plus mr-2 text-blue-600"></i>Tambah Film dari Katalog
                </h3>
                <button type="button" @click="addOpen = false" class="text-gray-400 hover:text-gray-600">
                    <i class="fas fa-times text-lg"></i>
                </button>
            </div>
            <form method="POST" action="{{ route('admin.cinema-films.add') }}" class="flex min-h-0 flex-1 flex-col">
                @csrf
                <div class="flex flex-col gap-3 border-b border-gray-100 px-5 py-3 sm:flex-row">
                    <input type="text" x-model="addSearch" placeholder="Cari film..."
                           class="flex-1 rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                    <div class="w-full sm:w-56">
                        <x-admin.searchable-select
                            name="program_id"
                            :options="$programOptions"
                            selected=""
                            placeholder="Tanpa Program"
                            :sort="false"
                        />
                    </div>
                </div>
                <div class="min-h-0 flex-1 overflow-y-auto px-5 py-3">
                    <div class="space-y-2">
                        @foreach($catalogMovies as $catalog)
                            <label class="flex cursor-pointer items-center gap-3 rounded-lg border border-gray-200 px-3 py-2 hover:bg-gray-50"
                                   x-show="@js(mb_strtolower($catalog->title)).includes(addSearch.toLowerCase())">
                                <input type="checkbox" name="movie_ids[]" value="{{ $catalog->id }}" class="rounded border-gray-300">
                                <span class="min-w-0 flex-1">
                                    <span class="block text-sm font-medium text-gray-900">{{ $catalog->title }}</span>
                                    <span class="block text-xs text-gray-500">{{ $catalog->release_year ?: 'Tanpa tahun' }}</span>
                                </span>
                            </label>
                        @endforeach
                    </div>
                </div>
                {{-- Service Theatrical: same field shape as the film detail page. --}}
                <div class="border-t border-gray-200 px-5 py-3">
                    <p class="mb-2 text-sm font-medium text-gray-700">Service Theatrical</p>
                    <div class="space-y-2">
                        @foreach($theatricalServices as $service)
                            <div class="flex flex-wrap items-center gap-3 rounded-lg border border-gray-200 px-3 py-2">
                                <label class="flex items-center gap-2 text-sm font-medium text-gray-800">
                                    <input type="checkbox"
                                           name="services[{{ $service->id }}][theatrical][enabled]"
                                           value="1" @checked($loop->first)
                                           class="rounded border-gray-300">
                                    {{ $service->name }}
                                </label>
                                <input type="hidden"
                                       name="services[{{ $service->id }}][theatrical][availability_type]"
                                       value="theatrical">
                                <input type="date"
                                       name="services[{{ $service->id }}][theatrical][release_date]"
                                       class="rounded-lg border border-gray-300 px-2 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                <label class="flex items-center gap-2 text-sm text-gray-700">
                                    <input type="hidden"
                                           name="services[{{ $service->id }}][theatrical][is_coming_soon]"
                                           value="0">
                                    <input type="checkbox"
                                           name="services[{{ $service->id }}][theatrical][is_coming_soon]"
                                           value="1" class="rounded border-gray-300">
                                    Coming Soon
                                </label>
                            </div>
                        @endforeach
                    </div>
                </div>
                <div class="flex justify-end gap-2 border-t border-gray-200 px-5 py-4">
                    <button type="button" @click="addOpen = false"
                            class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50">Batal</button>
                    <button type="submit"
                            class="rounded-lg bg-blue-600 px-5 py-2 text-sm font-medium text-white hover:bg-blue-700">
                        Tambah ke Bioskop
                    </button>
                </div>
            </form>
        </div>
    </div>

    <script>
        (function () {
            const checkAll = document.getElementById('checkAllFilms');
            if (checkAll) {
                checkAll.addEventListener('change', function (e) {
                    document.querySelectorAll('.row-check').forEach(cb => { cb.checked = e.target.checked; });
                    checkAll.form?.dispatchEvent(new Event('change', { bubbles: true }));
                });
            }

            // Search applies itself, like the status/program dropdowns.
            const form = document.getElementById('cinemaFilterForm');
            const search = form?.querySelector('input[name="search"]');
            if (form && search) {
                let timer;
                search.addEventListener('input', function () {
                    clearTimeout(timer);
                    timer = setTimeout(() => form.submit(), 450);
                });
            }
        })();
    </script>

    {{-- Upcoming / Coming Soon need a release date on the Theatrical service rows. --}}
    <div id="statusDateModal" class="fixed inset-0 z-[130] hidden items-center justify-center p-4">
        <div class="absolute inset-0 bg-black/50" data-status-date-cancel></div>
        <div class="relative w-full max-w-sm rounded-xl bg-white p-5 shadow-2xl">
            <h3 id="statusDateTitle" class="text-base font-semibold text-gray-900">Tanggal rilis</h3>
            <p id="statusDateFilm" class="mt-1 truncate text-sm text-gray-500"></p>
            <label class="mt-4 block text-sm font-medium text-gray-700" for="statusDateInput">Tanggal aktif service Theatrical</label>
            <input type="date" id="statusDateInput"
                   class="mt-1 w-full rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
            <p id="statusDateHint" class="mt-2 text-xs text-gray-500"></p>
            <div class="mt-5 flex justify-end gap-2">
                <button type="button" class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50"
                        data-status-date-cancel>Batal</button>
                <button type="button" id="statusDateSave"
                        class="rounded-lg bg-blue-600 px-5 py-2 text-sm font-medium text-white hover:bg-blue-700">Simpan</button>
            </div>
        </div>
    </div>

    <script>
        (function () {
            const modal = document.getElementById('statusDateModal');
            if (!modal) return;

            const titleEl = document.getElementById('statusDateTitle');
            const filmEl = document.getElementById('statusDateFilm');
            const hintEl = document.getElementById('statusDateHint');
            const dateInput = document.getElementById('statusDateInput');
            const saveBtn = document.getElementById('statusDateSave');

            let targetForm = null;

            const openModal = (formEl, status, row) => {
                targetForm = formEl;
                titleEl.textContent = status === 'coming_soon' ? 'Tanggal Coming Soon' : 'Tanggal Upcoming';
                filmEl.textContent = row?.dataset.title || '';
                hintEl.textContent = status === 'coming_soon'
                    ? 'Tanggal harus setelah hari ini.'
                    : 'Dipakai sebagai tanggal tayang service Theatrical (boleh tanggal yang sudah lewat).';
                const fallback = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 10);
                dateInput.value = row?.dataset.releaseDate || fallback;
                modal.classList.remove('hidden');
                modal.classList.add('flex');
                dateInput.focus();
            };

            const closeModal = () => {
                modal.classList.add('hidden');
                modal.classList.remove('flex');
                targetForm = null;
            };

            // Status dropdowns are plain hidden inputs: react to their change event.
            document.addEventListener('change', function (e) {
                const input = e.target;
                if (!input || input.type !== 'hidden' || input.name !== 'status') return;

                const rowForm = input.form;
                if (!rowForm) return;

                const row = input.closest('tr');
                const status = input.value;
                const needsDate = status === 'upcoming' || status === 'coming_soon';
                const hasDate = !!(row && row.dataset.releaseDate);

                if (needsDate && !hasDate) {
                    openModal(rowForm, status, row);
                    return;
                }

                rowForm.submit();
            });

            modal.querySelectorAll('[data-status-date-cancel]').forEach(el => el.addEventListener('click', () => {
                closeModal();
                window.location.reload();
            }));

            saveBtn.addEventListener('click', () => {
                if (!targetForm || !dateInput.value) return;

                let hidden = targetForm.querySelector('input[name="release_date"]');
                if (!hidden) {
                    hidden = document.createElement('input');
                    hidden.type = 'hidden';
                    hidden.name = 'release_date';
                    targetForm.appendChild(hidden);
                }
                hidden.value = dateInput.value;
                targetForm.submit();
            });
        })();
    </script>
</div>
@else
    @php
        $networkOptions = array_merge(
            [['id' => '', 'label' => 'Semua jaringan']],
            collect($networks)->map(fn ($n) => ['id' => $n, 'label' => $n === 'CINEPOLIS' ? 'Cinepolis' : $n])->all()
        );
    @endphp
    <div class="mb-4 rounded-lg bg-white p-4 shadow">
        <h2 class="mb-1 text-lg font-semibold text-gray-900">Tambah Program</h2>
        <p class="mb-4 text-sm text-gray-500">Program seperti Sala de Arte atau CGV Arthouse. Satu program bisa berisi banyak film.</p>
        <form method="POST" action="{{ route('admin.cinema-films.programs.store') }}" class="grid gap-4 sm:grid-cols-3">
            @csrf
            <div>
                <label class="mb-1 block text-sm font-medium text-gray-700">Nama Program</label>
                <input type="text" name="name" required maxlength="120" value="{{ old('name') }}"
                       class="w-full rounded-lg border border-gray-300 px-3 py-2 text-sm">
            </div>
            <div>
                <label class="mb-1 block text-sm font-medium text-gray-700">Jaringan Bioskop (opsional)</label>
                <x-admin.searchable-select
                    name="cinema_network"
                    :options="$networkOptions"
                    :selected="(string) old('cinema_network', '')"
                    placeholder="Semua jaringan"
                    :sort="false"
                />
            </div>
            <div>
                <label class="mb-1 block text-sm font-medium text-gray-700">Deskripsi singkat</label>
                <input type="text" name="description" maxlength="1000" value="{{ old('description') }}"
                       class="w-full rounded-lg border border-gray-300 px-3 py-2 text-sm">
            </div>
            <div class="sm:col-span-3">
                <button type="submit" class="rounded-lg bg-blue-600 px-5 py-2 text-sm font-medium text-white hover:bg-blue-700">
                    <i class="fas fa-plus mr-1"></i>Simpan Program
                </button>
            </div>
        </form>
    </div>

    <div class="overflow-x-auto rounded-lg bg-white shadow">
        <table class="mv-table min-w-[900px] text-sm">
            <thead class="bg-gray-50">
                <tr>
                    <th class="px-5 py-3 text-left text-xs font-semibold uppercase tracking-wide text-gray-500">Nama Program</th>
                    <th class="px-5 py-3 text-left text-xs font-semibold uppercase tracking-wide text-gray-500">Jaringan Bioskop</th>
                    <th class="px-5 py-3 text-left text-xs font-semibold uppercase tracking-wide text-gray-500">Deskripsi</th>
                    <th class="px-5 py-3 text-center text-xs font-semibold uppercase tracking-wide text-gray-500">Jumlah Film</th>
                    <th class="px-5 py-3 text-right text-xs font-semibold uppercase tracking-wide text-gray-500">Aksi</th>
                </tr>
            </thead>
            <tbody class="divide-y divide-gray-100">
                @forelse($programs as $program)
                    <tr class="hover:bg-gray-50">
                        <td class="px-5 py-4 font-medium text-gray-900">{{ $program->name }}</td>
                        <td class="px-5 py-4 text-gray-700">{{ $program->cinema_network ? ($program->cinema_network === 'CINEPOLIS' ? 'Cinepolis' : $program->cinema_network) : 'Semua jaringan' }}</td>
                        <td class="px-5 py-4 text-gray-600">{{ \Illuminate\Support\Str::limit($program->description, 100) ?: 'Belum ada deskripsi' }}</td>
                        <td class="px-5 py-4 text-center">
                            <a href="{{ route('admin.cinema-films.index', ['tab' => 'films', 'program' => $program->id]) }}"
                               class="inline-flex items-center rounded-full bg-blue-100 px-3 py-1 text-xs font-semibold text-blue-700 hover:bg-blue-200">
                                {{ $program->movies_count }} film
                            </a>
                        </td>
                        <td class="px-5 py-4 text-right">
                            <div class="flex items-center justify-end gap-2">
                                <details class="relative">
                                    <summary class="inline-flex cursor-pointer list-none items-center rounded-lg bg-amber-100 px-3 py-1.5 text-xs font-medium text-amber-700 hover:bg-amber-200">
                                        <i class="fas fa-pen mr-1"></i>Edit
                                    </summary>
                                    <div class="mt-2 w-80 rounded-xl border border-gray-200 bg-white p-4 text-left shadow">
                                        <form method="POST" action="{{ route('admin.cinema-films.programs.update', $program->id) }}" class="space-y-3">
                                            @csrf
                                            @method('PUT')
                                            <div>
                                                <label class="mb-1 block text-xs font-medium text-gray-600">Nama Program</label>
                                                <input type="text" name="name" value="{{ $program->name }}" required maxlength="120"
                                                       class="w-full rounded-lg border border-gray-300 px-3 py-2 text-sm">
                                            </div>
                                            <div>
                                                <label class="mb-1 block text-xs font-medium text-gray-600">Jaringan Bioskop</label>
                                                <x-admin.searchable-select
                                                    name="cinema_network"
                                                    :options="$networkOptions"
                                                    :selected="(string) ($program->cinema_network ?? '')"
                                                    placeholder="Semua jaringan"
                                                    :sort="false"
                                                />
                                            </div>
                                            <div>
                                                <label class="mb-1 block text-xs font-medium text-gray-600">Deskripsi</label>
                                                <textarea name="description" rows="2" maxlength="1000"
                                                          class="w-full rounded-lg border border-gray-300 px-3 py-2 text-sm">{{ $program->description }}</textarea>
                                            </div>
                                            <div class="flex justify-end gap-2">
                                                <button type="submit" class="rounded-lg bg-blue-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-blue-700">Simpan</button>
                                            </div>
                                        </form>
                                    </div>
                                </details>
                                <form method="POST" action="{{ route('admin.cinema-films.programs.destroy', $program->id) }}" class="inline"
                                      onsubmit="return confirm('Hapus program ini? Film-filmnya tidak akan dihapus.')">
                                    @csrf
                                    @method('DELETE')
                                    <button type="submit" class="inline-flex items-center rounded-lg bg-red-50 px-3 py-1.5 text-xs font-medium text-red-700 hover:bg-red-100">
                                        <i class="fas fa-trash mr-1"></i>Hapus
                                    </button>
                                </form>
                            </div>
                        </td>
                    </tr>
                @empty
                    <tr>
                        <td colspan="5" class="px-5 py-10 text-center text-sm text-gray-500">Belum ada program.</td>
                    </tr>
                @endforelse
            </tbody>
        </table>
    </div>
@endif

@endsection

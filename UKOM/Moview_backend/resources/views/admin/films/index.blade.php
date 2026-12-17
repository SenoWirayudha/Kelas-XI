@extends('layouts.admin')

@section('title', 'Films Management')
@section('page-title', 'Films Management')
@section('page-subtitle', 'Manage your film collection')

@section('content')
<!-- Search & Filters -->
@php
    $allFilterKeys = ['status', 'release_type', 'release_status', 'sort_by',
        'filter_genre', 'filter_theme', 'filter_country', 'filter_language',
        'filter_production_house', 'filter_service', 'filter_director', 'filter_cast', 'filter_crew'];
    $activeFilterCount = collect($allFilterKeys)->filter(fn($k) => request($k))->count();
    $listReturn = \App\Support\ReturnUrl::current();
@endphp
<div class="mb-6 rounded-lg bg-white p-4 shadow sm:p-6"
     x-data="{ filterOpen: false }"
     @moview-modal-close.window="filterOpen = false">
    <form method="GET" action="{{ route('admin.films.index') }}" id="filterForm">
        <div class="mb-4 flex flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-center sm:justify-between">
            <div class="flex flex-col gap-3 sm:flex-1 sm:flex-row sm:space-x-4">
                <div class="relative min-w-0 flex-1">
                    <input type="text" 
                           name="search"
                           value="{{ request('search') }}"
                           placeholder="Search films..." 
                           class="w-full rounded-lg border border-gray-300 py-2 pl-10 pr-4 focus:outline-none focus:ring-2 focus:ring-blue-500">
                    <i class="fas fa-search absolute left-3 top-3 text-gray-400"></i>
                </div>
                <button type="button" 
                        @click="filterOpen = true; window.moviewHistoryUI?.openModal()"
                        class="min-h-[40px] whitespace-nowrap rounded-lg bg-blue-600 px-6 py-2 text-white transition-colors hover:bg-blue-700">
                    <i class="fas fa-filter mr-2"></i>Filter
                    @if($activeFilterCount > 0)
                        <span class="ml-1 px-2 py-0.5 rounded-full bg-blue-400 text-white text-xs font-bold">
                            {{ $activeFilterCount }}
                        </span>
                    @endif
                </button>
                @if($activeFilterCount > 0 || request('search'))
                    <a href="{{ route('admin.films.index') }}" 
                       class="inline-flex min-h-[40px] items-center justify-center whitespace-nowrap rounded-lg bg-gray-200 px-6 py-2 text-gray-700 transition-colors hover:bg-gray-300">
                        <i class="fas fa-times mr-2"></i>Clear
                    </a>
                @endif
            </div>
            <div class="flex flex-col gap-3 sm:flex-row">
                <div x-data="tmdbImportModal()">
                    <button type="button"
                            id="btnImporTmdb"
                            @click="openModal()"
                            class="inline-flex min-h-[40px] w-full items-center justify-center whitespace-nowrap rounded-lg bg-purple-600 px-6 py-2 text-white hover:bg-purple-700 sm:w-auto">
                        <i class="fas fa-cloud-download-alt mr-2"></i>
                        Impor dari TMDB
                    </button>

                    <!-- Import from TMDB Modal -->
                    <div x-show="open" x-cloak class="fixed inset-0 z-[130] flex items-center justify-center p-4">
                        <div class="absolute inset-0 bg-black bg-opacity-50" @click="closeModal()"></div>
                        <div class="relative flex max-h-[92vh] w-full max-w-5xl flex-col rounded-lg bg-white shadow-xl">
                            <div class="flex items-start justify-between border-b border-gray-200 px-6 py-4">
                                <div>
                                    <h3 class="text-lg font-semibold text-gray-900">
                                        <i class="fas fa-cloud-download-alt mr-2 text-purple-600"></i>Impor Film dari TMDB
                                    </h3>
                                    <p class="mt-1 text-sm text-gray-500">
                                        Cari judul, pilih hasil, review preview, lalu simpan sebagai draft.
                                    </p>
                                </div>
                                <div class="flex items-center gap-3">
                                    <img src="{{ asset('images/tmdb-logo.svg') }}" alt="TMDB" class="h-4 w-auto">
                                    <button type="button" @click="closeModal()" class="text-gray-400 hover:text-gray-600" :disabled="saving">
                                        <i class="fas fa-times text-xl"></i>
                                    </button>
                                </div>
                            </div>

                            <div class="flex-1 overflow-y-auto px-6 py-5">
                                <div x-show="error" class="mb-4 rounded-lg border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-700">
                                    <i class="fas fa-exclamation-circle mr-1"></i>
                                    <span x-text="error"></span>
                                </div>

                                <!-- Step 1: search -->
                                <div x-show="step === 'search'">
                                    <div class="flex flex-col gap-2 sm:flex-row">
                                        <div class="relative flex-1">
                                            <i class="fas fa-search absolute left-3 top-1/2 -translate-y-1/2 text-gray-400"></i>
                                            <input type="text"
                                                   x-model="query"
                                                   @keydown.enter.prevent="search(1)"
                                                   placeholder="Ketik judul film, mis. Inception..."
                                                   class="w-full rounded-lg border border-gray-300 py-2 pl-9 pr-3 text-sm focus:outline-none focus:ring-2 focus:ring-purple-500">
                                        </div>
                                        <button type="button"
                                                @click="search(1)"
                                                :disabled="searching || !query.trim()"
                                                class="inline-flex items-center justify-center rounded-lg bg-purple-600 px-5 py-2 text-sm font-medium text-white hover:bg-purple-700 disabled:cursor-not-allowed disabled:opacity-50">
                                            <i class="fas fa-search mr-2"></i>
                                            <span x-text="searching ? 'Mencari...' : 'Cari' "></span>
                                        </button>
                                    </div>

                                    <div x-show="searching" class="py-8 text-center text-sm text-gray-500">
                                        <i class="fas fa-spinner fa-spin mr-1"></i>Mencari film di TMDB...
                                    </div>

                                    <div x-show="!searching && searched && results.length === 0" class="py-8 text-center text-sm text-gray-500">
                                        Film tidak ditemukan. Coba kata kunci lain.
                                    </div>

                                    <div class="mt-4 space-y-2">
                                        <template x-for="item in results" :key="item.tmdb_id">
                                            <div class="flex gap-4 rounded-lg border border-gray-200 p-3 hover:border-purple-300 hover:bg-purple-50/30">
                                                <div class="h-24 w-16 flex-shrink-0 overflow-hidden rounded bg-gray-100">
                                                    <template x-if="item.poster_url">
                                                        <img :src="item.poster_url" :alt="item.title" class="h-full w-full object-cover">
                                                    </template>
                                                    <template x-if="!item.poster_url">
                                                        <div class="flex h-full w-full items-center justify-center text-gray-300">
                                                            <i class="fas fa-film"></i>
                                                        </div>
                                                    </template>
                                                </div>
                                                <div class="min-w-0 flex-1">
                                                    <div class="flex flex-wrap items-center gap-2">
                                                        <p class="font-semibold text-gray-900" x-text="item.title"></p>
                                                        <span class="text-xs text-gray-500" x-text="item.release_year || 'Tahun tidak diketahui'"></span>
                                                        <span x-show="item.already_imported" class="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-700">
                                                            Sudah diimpor
                                                        </span>
                                                    </div>
                                                    <p x-show="item.original_title && item.original_title !== item.title" class="text-xs text-gray-500" x-text="item.original_title"></p>
                                                    <p class="mt-1 line-clamp-2 text-xs text-gray-600" x-text="item.overview || 'Tidak ada sinopsis.'"></p>
                                                    <p x-show="item.already_imported" class="mt-1 text-xs text-amber-700" x-text="'Tersimpan sebagai: ' + (item.local_title || '-')"></p>
                                                </div>
                                                <div class="flex flex-shrink-0 items-center">
                                                    <button type="button"
                                                            @click="selectResult(item)"
                                                            :disabled="item.already_imported || loadingPreview"
                                                            class="inline-flex items-center rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:cursor-not-allowed disabled:bg-gray-300">
                                                        <i class="fas fa-eye mr-2"></i>
                                                        <span x-text="loadingPreview ? 'Memuat...' : 'Pilih & Preview'"></span>
                                                    </button>
                                                </div>
                                            </div>
                                        </template>
                                    </div>

                                    <div x-show="totalPages > 1" class="mt-4 flex items-center justify-between text-sm text-gray-600">
                                        <button type="button" @click="search(page - 1)" :disabled="page <= 1 || searching" class="rounded border border-gray-300 px-3 py-1.5 disabled:opacity-40">Sebelumnya</button>
                                        <span>Halaman <span x-text="page"></span> dari <span x-text="totalPages"></span></span>
                                        <button type="button" @click="search(page + 1)" :disabled="page >= totalPages || searching" class="rounded border border-gray-300 px-3 py-1.5 disabled:opacity-40">Berikutnya</button>
                                    </div>
                                </div>

                                <!-- Step 2: preview -->
                                <div x-show="step === 'preview'">
                                    <template x-if="preview">
                                        <div class="space-y-5">
                                            <div class="grid grid-cols-1 gap-5 md:grid-cols-3">
                                                <div class="space-y-3">
                                                    <div class="aspect-[2/3] w-full overflow-hidden rounded-lg bg-gray-100">
                                                        <template x-if="preview.poster_url">
                                                            <img :src="preview.poster_url" :alt="preview.title" class="h-full w-full object-cover">
                                                        </template>
                                                        <template x-if="!preview.poster_url">
                                                            <div class="flex h-full w-full items-center justify-center text-gray-300"><i class="fas fa-film text-3xl"></i></div>
                                                        </template>
                                                    </div>
                                                    <template x-if="preview.trailer_url">
                                                        <a :href="preview.trailer_url" target="_blank" rel="noopener" class="inline-flex w-full items-center justify-center rounded-lg bg-red-600 px-4 py-2 text-sm font-medium text-white hover:bg-red-700">
                                                            <i class="fab fa-youtube mr-2"></i>Buka Trailer
                                                        </a>
                                                    </template>
                                                </div>
                                                <div class="md:col-span-2 space-y-4">
                                                    <div>
                                                        <h4 class="text-xl font-bold text-gray-900" x-text="preview.title"></h4>
                                                        <p x-show="preview.original_title && preview.original_title !== preview.title" class="text-sm text-gray-500" x-text="preview.original_title"></p>
                                                    </div>
                                                    <div class="grid grid-cols-2 gap-3 text-sm sm:grid-cols-3">
                                                        <div><span class="text-gray-500">Tahun:</span> <span class="font-medium" x-text="preview.release_year || '-' "></span></div>
                                                        <div><span class="text-gray-500">Durasi:</span> <span class="font-medium" x-text="preview.runtime ? preview.runtime + ' menit' : '-' "></span></div>
                                                        <div><span class="text-gray-500">TMDB ID:</span> <span class="font-medium" x-text="preview.tmdb_id"></span></div>
                                                    </div>
                                                    <div x-show="preview.genres && preview.genres.length" class="text-sm">
                                                        <span class="font-medium text-gray-700">Genre:</span>
                                                        <span class="text-gray-600" x-text="(preview.genres || []).join(', ')"></span>
                                                    </div>
                                                    <div x-show="preview.directors && preview.directors.length" class="text-sm">
                                                        <span class="font-medium text-gray-700">Sutradara:</span>
                                                        <span class="text-gray-600" x-text="(preview.directors || []).map(d => d.name).join(', ')"></span>
                                                    </div>
                                                    <div x-show="preview.cast && preview.cast.length" class="text-sm">
                                                        <span class="font-medium text-gray-700">Cast:</span>
                                                        <span class="text-gray-600" x-text="(preview.cast || []).slice(0, 10).map(c => c.name).join(', ')"></span>
                                                    </div>
                                                    <div class="text-sm">
                                                        <span class="font-medium text-gray-700">Media TMDB:</span>
                                                        <span class="text-gray-600" x-text="(preview.poster_count || 0) + ' poster, ' + (preview.backdrop_count || 0) + ' backdrop'"></span>
                                                    </div>
                                                    <div>
                                                        <p class="mb-1 text-sm font-medium text-gray-700">Sinopsis</p>
                                                        <p class="text-sm leading-relaxed text-gray-600" x-text="preview.overview || 'Tidak ada sinopsis.'"></p>
                                                    </div>
                                                </div>
                                            </div>

                                            <template x-if="preview.backdrop_url">
                                                <div class="overflow-hidden rounded-lg bg-gray-100">
                                                    <img :src="preview.backdrop_url" :alt="preview.title" class="max-h-64 w-full object-cover">
                                                </div>
                                            </template>

                                            <div>
                                                <p class="mb-2 text-sm font-semibold text-gray-800">Track Rilis <span class="font-normal text-gray-500">(Indonesia → negara asal → US, per tipe)</span></p>
                                                <div class="max-h-64 overflow-auto rounded-lg border border-gray-200">
                                                    <table class="min-w-full divide-y divide-gray-200 text-sm">
                                                        <thead class="bg-gray-50">
                                                            <tr>
                                                                <th class="px-3 py-2 text-left text-xs font-medium uppercase text-gray-500">Tipe</th>
                                                                <th class="px-3 py-2 text-left text-xs font-medium uppercase text-gray-500">Negara</th>
                                                                <th class="px-3 py-2 text-left text-xs font-medium uppercase text-gray-500">Nama</th>
                                                                <th class="px-3 py-2 text-left text-xs font-medium uppercase text-gray-500">Tanggal</th>
                                                            </tr>
                                                        </thead>
                                                        <tbody class="divide-y divide-gray-100 bg-white">
                                                            <template x-for="(rel, ri) in (preview.release_track || [])" :key="ri">
                                                                <tr>
                                                                    <td class="px-3 py-2 capitalize" x-text="rel.type"></td>
                                                                    <td class="px-3 py-2" x-text="rel.country_code"></td>
                                                                    <td class="px-3 py-2" x-text="rel.name || '-'"></td>
                                                                    <td class="px-3 py-2" x-text="rel.release_date"></td>
                                                                </tr>
                                                            </template>
                                                            <tr x-show="!(preview.release_track || []).length">
                                                                <td colspan="4" class="px-3 py-4 text-center text-gray-400">Tidak ada track rilis untuk tipe yang didukung.</td>
                                                            </tr>
                                                        </tbody>
                                                    </table>
                                                </div>
                                            </div>

                                            <div class="rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
                                                <i class="fas fa-info-circle mr-1"></i>
                                                Klasifikasi usia dan service <strong>tidak</strong> diisi otomatis. Film disimpan sebagai <strong>draft</strong>; lengkapi datanya setelah import.
                                            </div>
                                        </div>
                                    </template>
                                </div>
                            </div>

                            <div class="flex items-center justify-between gap-3 border-t border-gray-200 px-6 py-4">
                                <button type="button"
                                        x-show="step === 'preview'"
                                        @click="backToSearch()"
                                        :disabled="saving"
                                        class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50 disabled:opacity-50">
                                    <i class="fas fa-arrow-left mr-2"></i>Pilih Film Lain
                                </button>
                                <div class="ml-auto flex gap-3">
                                    <button type="button" @click="closeModal()" :disabled="saving" class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50 disabled:opacity-50">Batal</button>
                                    <button type="button"
                                            x-show="step === 'preview'"
                                            @click="saveImport()"
                                            :disabled="saving || !preview"
                                            class="inline-flex items-center rounded-lg bg-blue-600 px-5 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50">
                                        <i class="fas fa-save mr-2"></i>
                                        <span x-text="saving ? 'Menyimpan...' : 'Simpan Film'"></span>
                                    </button>
                                </div>
                            </div>
                        </div>
                    </div>
                </div>

                <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.create'), $listReturn) }}" class="inline-flex min-h-[40px] items-center justify-center whitespace-nowrap rounded-lg bg-blue-600 px-6 py-2 text-white hover:bg-blue-700">
                    <i class="fas fa-plus mr-2"></i>
                    Add New Film
                </a>
            </div>
        </div>

        <!-- Filter Modal -->
        <div x-show="filterOpen" x-cloak class="fixed inset-0 z-[120] flex items-center justify-center p-4">
            <div class="absolute inset-0 bg-black bg-opacity-50" @click="filterOpen = false; window.moviewHistoryUI?.closeModal()"></div>
            <div class="relative bg-white rounded-lg shadow-xl w-full max-w-2xl">
                <div class="flex items-center justify-between px-6 py-4 border-b border-gray-200">
                    <h3 class="text-lg font-semibold text-gray-900">
                        <i class="fas fa-filter mr-2 text-blue-600"></i>Filter & Sort Films
                    </h3>
                    <button type="button" @click="filterOpen = false; window.moviewHistoryUI?.closeModal()" class="text-gray-400 hover:text-gray-600">
                        <i class="fas fa-times text-xl"></i>
                    </button>
                </div>
                <div class="px-6 py-5 space-y-5 max-h-[70vh] overflow-y-auto">

                    <!-- SORT SECTION -->
                    <div class="border-b border-gray-200 pb-4">
                        <h4 class="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">
                            <i class="fas fa-sort mr-1"></i>Sort By
                        </h4>
                        <div class="grid grid-cols-2 gap-3">
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Sort Field</label>
                                <select name="sort_by" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">Default (Newest)</option>
                                    <option value="release_year" {{ request('sort_by') == 'release_year' ? 'selected' : '' }}>Release Year</option>
                                    <option value="primary_date" {{ request('sort_by') == 'primary_date' ? 'selected' : '' }}>Primary Release Date</option>
                                    <option value="rating" {{ request('sort_by') == 'rating' ? 'selected' : '' }}>Average Rating</option>
                                    <option value="title" {{ request('sort_by') == 'title' ? 'selected' : '' }}>Title (A–Z)</option>
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Order</label>
                                <select name="sort_order" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="desc" {{ request('sort_order', 'desc') == 'desc' ? 'selected' : '' }}>Newest / Highest / Z–A</option>
                                    <option value="asc" {{ request('sort_order') == 'asc' ? 'selected' : '' }}>Oldest / Lowest / A–Z</option>
                                </select>
                            </div>
                        </div>
                    </div>

                    <!-- STATUS & RELEASE -->
                    <div>
                        <h4 class="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">
                            <i class="fas fa-info-circle mr-1"></i>Status & Release
                        </h4>
                        <div class="grid grid-cols-3 gap-3">
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Publication</label>
                                <select name="status" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All</option>
                                    <option value="published" {{ request('status') == 'published' ? 'selected' : '' }}>Published</option>
                                    <option value="draft" {{ request('status') == 'draft' ? 'selected' : '' }}>Draft</option>
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Release Type</label>
                                <select name="release_type" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All</option>
                                    <option value="theatrical" {{ request('release_type') == 'theatrical' ? 'selected' : '' }}>Theatrical</option>
                                    <option value="streaming" {{ request('release_type') == 'streaming' ? 'selected' : '' }}>Streaming</option>
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Release Status</label>
                                <select name="release_status" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All</option>
                                    <option value="released" {{ request('release_status') == 'released' ? 'selected' : '' }}>Released</option>
                                    <option value="coming_soon" {{ request('release_status') == 'coming_soon' ? 'selected' : '' }}>Coming Soon</option>
                                </select>
                            </div>
                        </div>
                    </div>

                    <!-- CONTENT FILTERS -->
                    <div>
                        <h4 class="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">
                            <i class="fas fa-film mr-1"></i>Content
                        </h4>
                        <div class="grid grid-cols-2 gap-3">
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Genre</label>
                                <select name="filter_genre" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Genres</option>
                                    @foreach($allGenres as $g)
                                        <option value="{{ $g->id }}" {{ request('filter_genre') == $g->id ? 'selected' : '' }}>{{ $g->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Theme</label>
                                <select name="filter_theme" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Themes</option>
                                    @foreach($allThemes as $t)
                                        <option value="{{ $t->id }}" {{ request('filter_theme') == $t->id ? 'selected' : '' }}>{{ $t->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Service</label>
                                <select name="filter_service" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Services</option>
                                    @foreach($allServices as $s)
                                        <option value="{{ $s->id }}" {{ request('filter_service') == $s->id ? 'selected' : '' }}>{{ $s->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Country</label>
                                <select name="filter_country" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Countries</option>
                                    @foreach($allCountries as $c)
                                        <option value="{{ $c->id }}" {{ request('filter_country') == $c->id ? 'selected' : '' }}>{{ $c->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Language</label>
                                <select name="filter_language" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Languages</option>
                                    @foreach($allLanguages as $l)
                                        <option value="{{ $l->id }}" {{ request('filter_language') == $l->id ? 'selected' : '' }}>{{ $l->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Production House</label>
                                <select name="filter_production_house" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All</option>
                                    @foreach($allProductionHouses as $ph)
                                        <option value="{{ $ph->id }}" {{ request('filter_production_house') == $ph->id ? 'selected' : '' }}>{{ $ph->name }}</option>
                                    @endforeach
                                </select>
                            </div>
                        </div>
                    </div>

                    <!-- PEOPLE FILTERS -->
                    <div>
                        <h4 class="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">
                            <i class="fas fa-users mr-1"></i>People
                        </h4>
                        <div class="grid grid-cols-3 gap-3">
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Director</label>
                                <select name="filter_director" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Directors</option>
                                    @foreach($allDirectors as $d)
                                        <option value="{{ $d->id }}" {{ request('filter_director') == $d->id ? 'selected' : '' }}>{{ $d->full_name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Cast</label>
                                <select name="filter_cast" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Cast</option>
                                    @foreach($allCast as $c)
                                        <option value="{{ $c->id }}" {{ request('filter_cast') == $c->id ? 'selected' : '' }}>{{ $c->full_name }}</option>
                                    @endforeach
                                </select>
                            </div>
                            <div>
                                <label class="block text-xs text-gray-500 mb-1">Crew</label>
                                <select name="filter_crew" class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="">All Crew</option>
                                    @foreach($allCrew as $cr)
                                        <option value="{{ $cr->id }}" {{ request('filter_crew') == $cr->id ? 'selected' : '' }}>{{ $cr->full_name }}</option>
                                    @endforeach
                                </select>
                            </div>
                        </div>
                    </div>

                </div>
                <div class="px-6 py-4 border-t border-gray-200 flex justify-end space-x-3">
                    <a href="{{ route('admin.films.index') }}" 
                       @click="filterOpen = false"
                       class="px-4 py-2 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50">
                        <i class="fas fa-times mr-2"></i>Clear
                    </a>
                    <button type="submit" class="px-6 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700">
                        <i class="fas fa-check mr-2"></i>Apply
                    </button>
                </div>
            </div>
        </div>
    </form>
</div>

<!-- Active Filters Display -->
@php
    $filterLabels = [
        'status' => 'Status: ' . ucfirst(request('status')),
        'release_type' => 'Type: ' . ucfirst(request('release_type')),
        'release_status' => 'Release: ' . (request('release_status') == 'coming_soon' ? 'Coming Soon' : 'Already Released'),
        'sort_by' => 'Sort: ' . str_replace('_', ' ', ucfirst(request('sort_by'))) . ' (' . strtoupper(request('sort_order', 'desc')) . ')',
        'filter_genre' => 'Genre: ' . ($allGenres->firstWhere('id', request('filter_genre'))->name ?? ''),
        'filter_theme' => 'Theme: ' . ($allThemes->firstWhere('id', request('filter_theme'))->name ?? ''),
        'filter_country' => 'Country: ' . ($allCountries->firstWhere('id', request('filter_country'))->name ?? ''),
        'filter_language' => 'Language: ' . ($allLanguages->firstWhere('id', request('filter_language'))->name ?? ''),
        'filter_production_house' => 'Production: ' . ($allProductionHouses->firstWhere('id', request('filter_production_house'))->name ?? ''),
        'filter_service' => 'Service: ' . ($allServices->firstWhere('id', request('filter_service'))->name ?? ''),
        'filter_director' => 'Director: ' . ($allDirectors->firstWhere('id', request('filter_director'))->full_name ?? ''),
        'filter_cast' => 'Cast: ' . ($allCast->firstWhere('id', request('filter_cast'))->full_name ?? ''),
        'filter_crew' => 'Crew: ' . ($allCrew->firstWhere('id', request('filter_crew'))->full_name ?? ''),
    ];
    $activePills = collect($filterLabels)->filter(fn($v, $k) => request($k))->values();
@endphp
@if(request('search') || $activePills->isNotEmpty())
<div class="bg-blue-50 border border-blue-200 rounded-lg p-4 mb-6">
    <div class="flex items-center flex-wrap gap-2">
        <span class="text-sm font-semibold text-blue-900">
            <i class="fas fa-filter mr-1"></i>Active Filters:
        </span>
        @if(request('search'))
            <span class="inline-flex items-center px-3 py-1 rounded-full text-sm bg-blue-600 text-white">
                Search: {{ request('search') }}
                <a href="{{ request()->fullUrlWithQuery(['search' => null]) }}" class="ml-2 hover:text-blue-200">
                    <i class="fas fa-times"></i>
                </a>
            </span>
        @endif
        @foreach($filterLabels as $key => $label)
            @if(request($key))
                <span class="inline-flex items-center px-3 py-1 rounded-full text-sm bg-blue-600 text-white">
                    {{ $label }}
                    <a href="{{ request()->fullUrlWithQuery([$key => null]) }}" class="ml-2 hover:text-blue-200">
                        <i class="fas fa-times"></i>
                    </a>
                </span>
            @endif
        @endforeach
        <span class="text-sm text-blue-700 ml-auto">
            Showing {{ $films->total() }} result{{ $films->total() != 1 ? 's' : '' }}
        </span>
    </div>
</div>
@endif

<!-- Stats Cards -->
<div class="stat-grid mb-6">
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Total Films</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $totalFilms])
                </div>
            </div>
            <div class="bg-blue-100 p-3 rounded-full">
                <i class="fas fa-film text-blue-600 text-2xl"></i>
            </div>
        </div>
    </div>
    
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Published</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $totalPublished])
                </div>
            </div>
            <div class="bg-green-100 p-3 rounded-full">
                <i class="fas fa-check-circle text-green-600 text-2xl"></i>
            </div>
        </div>
    </div>
    
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Draft</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $totalDraft])
                </div>
            </div>
            <div class="bg-yellow-100 p-3 rounded-full">
                <i class="fas fa-edit text-yellow-600 text-2xl"></i>
            </div>
        </div>
    </div>
</div>

<!-- Films Table View -->
<div class="overflow-x-auto rounded-lg bg-white shadow">
    <table class="mv-table min-w-[1000px] table-fixed divide-y divide-gray-200">
        <thead class="bg-gray-50">
            <tr>
                <th style="width:28%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Film</th>
                <th style="width:6%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Year</th>
                <th style="width:8%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Runtime</th>
                <th style="width:9%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Status</th>
                <th style="width:15%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Release</th>
                <th style="width:7%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Rating</th>
                <th style="width:8%" class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Reviews</th>
                <th style="width:19%" class="px-6 py-3 text-right text-xs font-medium text-gray-500 uppercase tracking-wider">Actions</th>
            </tr>
        </thead>
        <tbody class="bg-white divide-y divide-gray-200">
            @foreach($films as $film)
            <tr class="hover:bg-gray-50">
                <td class="px-6 py-4">
                    <div class="flex items-start">
                        @php
                            $poster = $film->posters()->where('is_default', true)->first() ?? $film->posters()->first();
                        @endphp
                        <img src="{{ $poster ? \App\Support\MediaPath::url($poster->media_path) : 'https://via.placeholder.com/100x150' }}" alt="{{ $film->title }}" class="w-12 h-16 object-cover rounded flex-shrink-0">
                        <div class="ml-4 min-w-0">
                            <div class="text-sm font-medium text-gray-900 break-words">{{ $film->title }}</div>
                            @if($film->original_title)
                                <div class="text-xs text-gray-400 break-words">{{ $film->original_title }}</div>
                            @endif
                            <div class="text-sm text-gray-500 break-words">{{ $film->movieGenres->pluck('genre.name')->implode(', ') }}</div>
                        </div>
                    </div>
                </td>
                <td class="px-6 py-4 whitespace-nowrap text-sm text-gray-900">{{ $film->release_year }}</td>
                <td class="px-6 py-4 whitespace-nowrap text-sm text-gray-900">{{ $film->duration }} min</td>
                <td class="px-6 py-4 whitespace-nowrap">
                    <span class="px-3 py-1 inline-flex text-xs leading-5 font-semibold rounded-full 
                        {{ $film->status === 'published' ? 'bg-green-100 text-green-800' : 'bg-yellow-100 text-yellow-800' }}">
                        {{ ucfirst($film->status) }}
                    </span>
                </td>
                <td class="px-6 py-4 whitespace-nowrap">
                    @php
                        $releaseStatus = $film->release_status;
                        $earliestDate = $film->movieReleases
                            ->filter(function ($release) {
                                return $release->release_date
                                    && in_array($release->type, ['theatrical', 'streaming']);
                            })
                            ->sortBy('release_date')
                            ->first();
                    @endphp
                    @if($film->movieReleases->isEmpty())
                        <span class="px-3 py-1 inline-flex text-xs leading-5 font-semibold rounded-full bg-gray-100 text-gray-500">No release data</span>
                    @else
                        @if($releaseStatus === 'coming_soon')
                            <span class="px-3 py-1 inline-flex text-xs leading-5 font-semibold rounded-full bg-orange-100 text-orange-800">
                                <i class="fas fa-clock mr-1"></i>Coming Soon
                            </span>
                        @else
                            <span class="px-3 py-1 inline-flex text-xs leading-5 font-semibold rounded-full bg-blue-100 text-blue-800">
                                <i class="fas fa-play-circle mr-1"></i>Released
                            </span>
                        @endif
                        @if($earliestDate)
                            <div class="text-xs text-gray-500 mt-1">{{ \Carbon\Carbon::parse($earliestDate->release_date)->format('d M Y') }}</div>
                        @endif
                    @endif
                </td>
                <td class="px-6 py-4 whitespace-nowrap">
                    <div class="flex items-center">
                        <i class="fas fa-star text-yellow-400 mr-1"></i>
                        <span class="text-sm font-medium text-gray-900">{{ number_format($film->rating_average ?? 0, 1) }}</span>
                    </div>
                </td>
                <td class="px-6 py-4 whitespace-nowrap text-sm text-gray-900">{{ number_format($film->total_reviews ?? 0) }}</td>
                <td class="px-6 py-4 whitespace-nowrap text-right text-sm font-medium">
                    <div class="flex justify-end space-x-2">
                        <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.show', $film->id), $listReturn) }}" 
                           class="text-blue-600 hover:text-blue-900" title="View">
                            <i class="fas fa-eye"></i>
                        </a>
                        <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.edit', $film->id), $listReturn) }}" 
                           class="text-indigo-600 hover:text-indigo-900" title="Edit">
                            <i class="fas fa-edit"></i>
                        </a>
                        <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.cast-crew', $film->id), $listReturn) }}" 
                           class="text-purple-600 hover:text-purple-900" title="Cast & Crew">
                            <i class="fas fa-users"></i>
                        </a>
                        <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.reviews', $film->id), $listReturn) }}" 
                           class="text-green-600 hover:text-green-900" title="Reviews">
                            <i class="fas fa-star"></i>
                        </a>
                        <form action="{{ route('admin.films.destroy', $film->id) }}" method="POST" class="inline"
                              onsubmit="return requireConfirm(event, 'Hapus film &quot;' + {{ json_encode($film->title) }} + '&quot;? Semua data terkait (review, jadwal, media) ikut terhapus.', { form: this })">
                            @csrf
                            @method('DELETE')
                            <input type="hidden" name="return" value="{{ $listReturn }}">
                            <button type="submit" class="text-red-600 hover:text-red-900" title="Delete">
                                <i class="fas fa-trash"></i>
                            </button>
                        </form>
                    </div>
                </td>
            </tr>
            @endforeach
        </tbody>
    </table>
</div>

<!-- Pagination -->
<div class="mt-6">
    <div class="flex justify-between items-center">
        <p class="text-sm text-gray-600">
            Showing {{ $films->firstItem() ?? 0 }} to {{ $films->lastItem() ?? 0 }} of {{ $films->total() }} films
        </p>
        <div>
            {{ $films->links() }}
        </div>
    </div>
</div>
@endsection

@push('scripts')
<script>
window.tmdbImportModal = function () {
    const routes = {
        search: @json(route('admin.films.tmdb.search')),
        preview: @json(url('/admin/films/tmdb/preview')),
        import: @json(route('admin.films.tmdb.import')),
    };
    const csrf = () => document.querySelector('meta[name="csrf-token"]')?.content || '';
    const readJson = async (resp) => {
        try { return await resp.json(); } catch (e) { return { success: false, message: 'Respons server tidak valid.' }; }
    };

    return {
        open: false,
        step: 'search',
        query: '',
        results: [],
        searched: false,
        searching: false,
        page: 1,
        totalPages: 1,
        loadingPreview: false,
        preview: null,
        saving: false,
        error: '',

        openModal() {
            this.reset();
            this.open = true;
        },
        closeModal() {
            if (this.saving) return;
            this.open = false;
        },
        reset() {
            this.step = 'search';
            this.query = '';
            this.results = [];
            this.searched = false;
            this.searching = false;
            this.page = 1;
            this.totalPages = 1;
            this.loadingPreview = false;
            this.preview = null;
            this.saving = false;
            this.error = '';
        },
        backToSearch() {
            if (this.saving) return;
            this.step = 'search';
            this.error = '';
        },
        async search(page) {
            const q = (this.query || '').trim();
            if (!q || this.searching) return;
            const requestedPage = Math.max(1, parseInt(page, 10) || 1);
            this.searching = true;
            this.error = '';
            try {
                const params = new URLSearchParams({ query: q, page: String(requestedPage) });
                const resp = await fetch(routes.search + '?' + params.toString(), {
                    headers: { 'Accept': 'application/json' }
                });
                const data = await readJson(resp);
                if (!resp.ok || !data.success) {
                    throw new Error(data.message || 'Pencarian TMDB gagal.');
                }
                this.results = data.results || [];
                this.page = data.page || requestedPage;
                this.totalPages = data.total_pages || 1;
                this.searched = true;
            } catch (e) {
                this.results = [];
                this.searched = true;
                this.error = e.message || 'Terjadi kesalahan saat mencari film di TMDB.';
            } finally {
                this.searching = false;
            }
        },
        async selectResult(item) {
            if (!item || item.already_imported || this.loadingPreview) return;
            this.error = '';
            this.loadingPreview = true;
            try {
                const resp = await fetch(routes.preview + '/' + item.tmdb_id, {
                    headers: { 'Accept': 'application/json' }
                });
                const data = await readJson(resp);
                if (!resp.ok || !data.success) {
                    throw new Error(data.message || 'Gagal memuat preview film dari TMDB.');
                }
                this.preview = data.movie;
                this.step = 'preview';
            } catch (e) {
                this.error = e.message || 'Gagal memuat preview film dari TMDB.';
            } finally {
                this.loadingPreview = false;
            }
        },
        async saveImport() {
            if (!this.preview || this.saving) return;
            this.saving = true;
            this.error = '';
            try {
                const resp = await fetch(routes.import, {
                    method: 'POST',
                    headers: {
                        'Accept': 'application/json',
                        'Content-Type': 'application/json',
                        'X-CSRF-TOKEN': csrf()
                    },
                    body: JSON.stringify({ tmdb_id: this.preview.tmdb_id })
                });
                const data = await readJson(resp);
                if (!resp.ok || !data.success) {
                    throw new Error(data.message || 'Gagal menyimpan film dari TMDB.');
                }
                if (data.redirect) {
                    window.location.href = data.redirect;
                    return;
                }
                window.location.reload();
            } catch (e) {
                this.error = e.message || 'Gagal menyimpan film dari TMDB.';
                this.saving = false;
            }
        },
    };
};
</script>
@endpush

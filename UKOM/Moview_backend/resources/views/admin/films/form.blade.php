@extends('layouts.admin')

@section('title', isset($film) ? 'Edit Film' : 'Add New Film')
@section('page-title', isset($film) ? 'Edit Film' : 'Add New Film')
@section('page-subtitle', isset($film) ? 'Update film information' : 'Add a new film to the collection')

@section('content')
@php
    $returnUrl = \App\Support\ReturnUrl::fromRequest(request());
    $backUrl = $returnUrl ?? route('admin.films.index');
@endphp
<div class="max-w-6xl">
    <!-- Back Button & Status Badge -->
    <div class="mb-6 flex items-center justify-between gap-3">
        <a href="{{ $backUrl }}" data-no-history class="text-blue-600 hover:text-blue-800 flex items-center">
            <i class="fas fa-arrow-left mr-2"></i>
            Back to Films
        </a>
        @if(isset($film))
            <div class="flex flex-wrap items-center justify-end gap-3">
                <div x-data="tmdbSyncModal({ tmdbId: {{ (int) ($film->tmdb_id ?? 0) }}, movieId: {{ (int) $film->id }}, filmTitle: {{ json_encode($film->title) }} })">
                    <div class="flex flex-wrap items-center justify-end gap-3">
                        <label class="inline-flex cursor-pointer select-none items-center gap-2 rounded-lg border border-gray-200 bg-white px-3 py-2"
                               title="Aktif: sinkron sekalian menambah poster & backdrop TMDB. Nonaktif: hanya data teks/cast/crew/rilis.">
                            <button type="button"
                                    role="switch"
                                    @click="includeMedia = !includeMedia"
                                    :aria-checked="includeMedia ? 'true' : 'false'"
                                    :class="includeMedia ? 'bg-purple-600' : 'bg-gray-300'"
                                    class="relative inline-flex h-5 w-9 flex-shrink-0 items-center rounded-full transition-colors">
                                <span :class="includeMedia ? 'translate-x-4' : 'translate-x-0.5'"
                                      class="inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform"></span>
                            </button>
                            <span class="text-xs font-medium text-gray-700">Poster &amp; backdrop</span>
                        </label>

                        <button type="button"
                                id="btnSinkronTmdb"
                                @click="handleButtonClick()"
                                :disabled="saving"
                                class="inline-flex items-center rounded-lg bg-purple-600 px-4 py-2 text-sm font-medium text-white hover:bg-purple-700 disabled:cursor-not-allowed disabled:opacity-60">
                            <i class="fas fa-sync-alt mr-2" :class="saving ? 'fa-spin' : ''"></i>
                            <span x-text="saving ? 'Menyinkronkan...' : 'Sinkron TMDB'"></span>
                        </button>
                    </div>

                    <!-- Sync TMDB Modal -->
                    <div x-show="open" x-cloak class="fixed inset-0 z-[130] flex items-center justify-center p-4">
                        <div class="absolute inset-0 bg-black bg-opacity-50" @click="closeModal()"></div>
                        <div class="relative flex max-h-[92vh] w-full max-w-4xl flex-col rounded-lg bg-white shadow-xl">
                            <div class="flex items-start justify-between border-b border-gray-200 px-6 py-4">
                                <div>
                                    <h3 class="text-lg font-semibold text-gray-900">
                                        <i class="fas fa-sync-alt mr-2 text-purple-600"></i>Sinkron TMDB
                                    </h3>
                                    <p class="mt-1 text-sm text-gray-500">
                                        Hanya mengisi field yang masih kosong. Data yang sudah ada tidak ditimpa.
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

                                <div class="mb-4 flex items-center justify-between gap-3 rounded-lg border border-gray-200 bg-gray-50 px-4 py-3">
                                    <div>
                                        <p class="text-sm font-medium text-gray-800">Sinkronkan poster &amp; backdrop</p>
                                        <p class="text-xs text-gray-500">Jika nonaktif, media film tidak ditambah atau diubah saat sinkron.</p>
                                    </div>
                                    <button type="button"
                                            role="switch"
                                            @click="includeMedia = !includeMedia"
                                            :aria-checked="includeMedia ? 'true' : 'false'"
                                            :class="includeMedia ? 'bg-purple-600' : 'bg-gray-300'"
                                            class="relative inline-flex h-5 w-9 flex-shrink-0 items-center rounded-full transition-colors">
                                        <span :class="includeMedia ? 'translate-x-4' : 'translate-x-0.5'"
                                              class="inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform"></span>
                                    </button>
                                </div>

                                <div x-show="tmdbId" class="mb-4 rounded-lg border border-blue-200 bg-blue-50 px-4 py-3 text-sm text-blue-800">
                                    Film ini sudah tertaut ke TMDB ID <strong x-text="tmdbId"></strong>. Sinkron akan memakai film tersebut.
                                </div>

                                <!-- Search step (only when film has no tmdb_id) -->
                                <div x-show="step === 'search'">
                                    <div x-show="!tmdbId" class="mb-4 rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
                                        <i class="fas fa-info-circle mr-1"></i>
                                        Film ini belum punya TMDB ID. Cari dan pilih film yang cocok terlebih dahulu.
                                    </div>
                                    <div class="flex flex-col gap-2 sm:flex-row">
                                        <div class="relative flex-1">
                                            <i class="fas fa-search absolute left-3 top-1/2 -translate-y-1/2 text-gray-400"></i>
                                            <input type="text"
                                                   x-model="query"
                                                   @keydown.enter.prevent="search(1)"
                                                   placeholder="Ketik judul film di TMDB..."
                                                   class="w-full rounded-lg border border-gray-300 py-2 pl-9 pr-3 text-sm focus:outline-none focus:ring-2 focus:ring-purple-500">
                                        </div>
                                        <button type="button"
                                                @click="search(1)"
                                                :disabled="searching || !query.trim()"
                                                class="inline-flex items-center justify-center rounded-lg bg-purple-600 px-5 py-2 text-sm font-medium text-white hover:bg-purple-700 disabled:cursor-not-allowed disabled:opacity-50">
                                            <i class="fas fa-search mr-2"></i>
                                            <span x-text="searching ? 'Mencari...' : 'Cari'"></span>
                                        </button>
                                    </div>

                                    <div x-show="searching" class="py-6 text-center text-sm text-gray-500">
                                        <i class="fas fa-spinner fa-spin mr-1"></i>Mencari film di TMDB...
                                    </div>
                                    <div x-show="!searching && searched && results.length === 0" class="py-6 text-center text-sm text-gray-500">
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
                                                        <div class="flex h-full w-full items-center justify-center text-gray-300"><i class="fas fa-film"></i></div>
                                                    </template>
                                                </div>
                                                <div class="min-w-0 flex-1">
                                                    <div class="flex flex-wrap items-center gap-2">
                                                        <p class="font-semibold text-gray-900" x-text="item.title"></p>
                                                        <span class="text-xs text-gray-500" x-text="item.release_year || 'Tahun tidak diketahui'"></span>
                                                        <span x-show="item.already_imported" class="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-700">Sudah tertaut ke film lain</span>
                                                    </div>
                                                    <p class="mt-1 line-clamp-2 text-xs text-gray-600" x-text="item.overview || 'Tidak ada sinopsis.'"></p>
                                                    <p x-show="item.already_imported" class="mt-1 text-xs text-amber-700" x-text="'Film lokal: ' + (item.local_title || '-')"></p>
                                                </div>
                                                <div class="flex flex-shrink-0 items-center">
                                                    <button type="button"
                                                            @click="selectResult(item)"
                                                            :disabled="item.already_imported || loadingPreview"
                                                            class="inline-flex items-center rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:cursor-not-allowed disabled:bg-gray-300">
                                                        <i class="fas fa-check mr-2"></i>
                                                        <span x-text="loadingPreview ? 'Memuat...' : 'Pilih'"></span>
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

                                <!-- Preview / confirm step -->
                                <div x-show="step === 'preview'">
                                    <div x-show="loadingPreview" class="py-8 text-center text-sm text-gray-500">
                                        <i class="fas fa-spinner fa-spin mr-1"></i>Memuat data TMDB...
                                    </div>
                                    <template x-if="preview && !loadingPreview">
                                        <div class="space-y-4">
                                            <div class="flex gap-4">
                                                <div class="h-36 w-24 flex-shrink-0 overflow-hidden rounded-lg bg-gray-100">
                                                    <template x-if="preview.poster_url">
                                                        <img :src="preview.poster_url" :alt="preview.title" class="h-full w-full object-cover">
                                                    </template>
                                                    <template x-if="!preview.poster_url">
                                                        <div class="flex h-full w-full items-center justify-center text-gray-300"><i class="fas fa-film text-2xl"></i></div>
                                                    </template>
                                                </div>
                                                <div class="min-w-0 flex-1 space-y-1">
                                                    <h4 class="text-lg font-bold text-gray-900" x-text="preview.title"></h4>
                                                    <p x-show="preview.original_title && preview.original_title !== preview.title" class="text-sm text-gray-500" x-text="preview.original_title"></p>
                                                    <p class="text-sm text-gray-600">
                                                        <span x-text="preview.release_year || '-'"></span> ·
                                                        <span x-text="preview.runtime ? preview.runtime + ' menit' : '-'"></span>
                                                    </p>
                                                    <p class="text-sm text-gray-600"><span class="font-medium">Genre:</span> <span x-text="(preview.genres || []).join(', ') || '-'"></span></p>
                                                    <p class="text-sm text-gray-600"><span class="font-medium">Sutradara:</span> <span x-text="(preview.directors || []).map(d => d.name).join(', ') || '-'"></span></p>
                                                    <p class="text-sm text-gray-600"><span class="font-medium">Cast:</span> <span x-text="(preview.cast || []).slice(0, 8).map(c => c.name).join(', ') || '-'"></span></p>
                                                    <p class="text-sm text-gray-600"><span class="font-medium">Media TMDB:</span> <span x-text="(preview.poster_count || 0) + ' poster, ' + (preview.backdrop_count || 0) + ' backdrop'"></span></p>
                                                </div>
                                            </div>
                                            <div>
                                                <p class="mb-1 text-sm font-medium text-gray-700">Sinopsis</p>
                                                <p class="text-sm leading-relaxed text-gray-600" x-text="preview.overview || 'Tidak ada sinopsis.'"></p>
                                            </div>
                                            <div>
                                                <p class="mb-2 text-sm font-semibold text-gray-800">Track Rilis</p>
                                                <div class="max-h-48 overflow-y-auto rounded-lg border border-gray-200">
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
                                                Hanya field yang kosong (judul asli, durasi, sinopsis, trailer, genre, sutradara, cast, poster, backdrop, track rilis) yang akan diisi. Klasifikasi usia dan service tidak disentuh.
                                            </div>
                                        </div>
                                    </template>
                                </div>
                            </div>

                            <div class="flex items-center justify-between gap-3 border-t border-gray-200 px-6 py-4">
                                <button type="button"
                                        x-show="step === 'preview' && !tmdbId"
                                        @click="backToSearch()"
                                        :disabled="saving"
                                        class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50 disabled:opacity-50">
                                    <i class="fas fa-arrow-left mr-2"></i>Pilih Film Lain
                                </button>
                                <div class="ml-auto flex gap-3">
                                    <button type="button" @click="closeModal()" :disabled="saving" class="rounded-lg border border-gray-300 px-4 py-2 text-sm text-gray-700 hover:bg-gray-50 disabled:opacity-50">Batal</button>
                                    <button type="button"
                                            x-show="step === 'preview'"
                                            @click="sync()"
                                            :disabled="saving || loadingPreview || !preview"
                                            class="inline-flex items-center rounded-lg bg-purple-600 px-5 py-2 text-sm font-medium text-white hover:bg-purple-700 disabled:cursor-not-allowed disabled:opacity-50">
                                        <i class="fas fa-sync-alt mr-2"></i>
                                        <span x-text="saving ? 'Menyinkronkan...' : 'Sinkronkan Sekarang'"></span>
                                    </button>
                                </div>
                            </div>
                        </div>
                    </div>
                </div>
                <span class="inline-flex items-center px-3 py-1 rounded-lg text-sm font-medium {{ $film->status === 'published' ? 'bg-green-100 text-green-800' : 'bg-yellow-100 text-yellow-800' }}">
                    <i class="fas {{ $film->status === 'published' ? 'fa-circle-check' : 'fa-file' }} mr-2"></i>
                    {{ $film->status === 'published' ? 'Published' : 'Draft' }}
                </span>
            </div>
        @endif
    </div>

    <form method="POST" action="{{ isset($film) ? route('admin.films.update', $film->id) : route('admin.films.store') }}" class="space-y-6">
        @csrf
        @if(isset($film))
            @method('PUT')
        @endif
        <input type="hidden" name="return" value="{{ $returnUrl }}">
        
        <!-- Basic Information -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-info-circle text-blue-600 mr-2"></i>
                Basic Information
            </h3>
            
            <div class="grid grid-cols-1 md:grid-cols-2 gap-6">
                <div class="md:col-span-2">
                    <label class="block text-sm font-medium text-gray-700 mb-2">Title *</label>
                    <input type="text" 
                           name="title"
                           value="{{ old('title', $film->title ?? '') }}" 
                           class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 @error('title') border-red-500 @enderror"
                           placeholder="Enter film title"
                           required>
                    @error('title')
                        <p class="mt-1 text-sm text-red-600">{{ $message }}</p>
                    @enderror
                </div>

                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Original Title (Judul Asli)</label>
                    <input type="text" 
                           name="original_title"
                           value="{{ old('original_title', $film->original_title ?? '') }}" 
                           class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 @error('original_title') border-red-500 @enderror"
                           placeholder="Contoh: 霸王别姬"
                           >
                    @error('original_title')
                        <p class="mt-1 text-sm text-red-600">{{ $message }}</p>
                    @enderror
                </div>
                
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Release Year *</label>
                    <input type="number" 
                           name="release_year"
                           value="{{ old('release_year', $film->release_year ?? '') }}" 
                           class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 @error('release_year') border-red-500 @enderror"
                           placeholder="2024"
                           required>
                    @error('release_year')
                        <p class="mt-1 text-sm text-red-600">{{ $message }}</p>
                    @enderror
                </div>
                
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Runtime (minutes)</label>
                    <input type="number" 
                           name="duration"
                           value="{{ old('duration', $film->duration ?? '') }}" 
                           class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 @error('duration') border-red-500 @enderror"
                           placeholder="120">
                    @error('duration')
                        <p class="mt-1 text-sm text-red-600">{{ $message }}</p>
                    @enderror
                </div>
                
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Klasifikasi usia (LSF)</label>
                    <select name="lsf_rating" class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 @error('lsf_rating') border-red-500 @enderror">
                        <option value="" {{ old('lsf_rating', $film->lsf_rating ?? '') === '' ? 'selected' : '' }}>Tidak ada / belum ditetapkan</option>
                        @foreach(\App\Support\AgeRating::LSF_OPTIONS as $lsfOption)
                            <option value="{{ $lsfOption }}" {{ old('lsf_rating', $film->lsf_rating ?? '') === $lsfOption ? 'selected' : '' }}>{{ $lsfOption }}</option>
                        @endforeach
                    </select>
                    <p class="mt-1 text-xs text-gray-500">Dipakai lebih dulu di semua tampilan. Kosongkan untuk memakai Age Rating internasional.</p>
                    @error('lsf_rating')
                        <p class="mt-1 text-sm text-red-600">{{ $message }}</p>
                    @enderror
                </div>

                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Age Rating</label>
                    <select name="age_rating" class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
                        <option value="">Select age rating</option>
                        <option value="G" {{ old('age_rating', $film->age_rating ?? '') === 'G' ? 'selected' : '' }}>G - General Audiences</option>
                        <option value="PG" {{ old('age_rating', $film->age_rating ?? '') === 'PG' ? 'selected' : '' }}>PG - Parental Guidance</option>
                        <option value="PG-13" {{ old('age_rating', $film->age_rating ?? '') === 'PG-13' ? 'selected' : '' }}>PG-13 - Parents Strongly Cautioned</option>
                        <option value="R" {{ old('age_rating', $film->age_rating ?? '') === 'R' ? 'selected' : '' }}>R - Restricted</option>
                        <option value="NC-17" {{ old('age_rating', $film->age_rating ?? '') === 'NC-17' ? 'selected' : '' }}>NC-17 - Adults Only</option>
                        <option value="Not Rated" {{ old('age_rating', $film->age_rating ?? '') === 'Not Rated' ? 'selected' : '' }}>Not Rated</option>
                    </select>
                </div>
                
                <div>
                    <label class="block text-sm font-medium text-gray-700 mb-2">Release Status</label>
                    <input type="hidden" name="status" value="{{ old('status', $film->status ?? 'draft') }}">
                    @if(isset($film) && $film->release_status === 'released')
                        <span class="inline-flex items-center px-4 py-2 rounded-lg text-sm font-medium bg-green-100 text-green-700">
                            <i class="fas fa-circle-check mr-2"></i>
                            Rilis
                        </span>
                    @else
                        <span class="inline-flex items-center px-4 py-2 rounded-lg text-sm font-medium bg-yellow-100 text-yellow-700">
                            <i class="fas fa-clock mr-2"></i>
                            Coming Soon
                        </span>
                    @endif
                    <p class="mt-1 text-xs text-gray-500">
                        <i class="fas fa-info-circle mr-1"></i>
                        Status rilis dihitung otomatis dari data Release Dates di bawah: "Rilis" jika sudah ada tanggal theatrical/streaming yang lewat.
                    </p>
                </div>
                
                <div class="md:col-span-2">
                    <label class="block text-sm font-medium text-gray-700 mb-2">Synopsis</label>
                    <textarea name="synopsis" rows="5" 
                              class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500"
                              placeholder="Enter film synopsis">{{ old('synopsis', $film->synopsis ?? '') }}</textarea>
                </div>

                <div class="md:col-span-2">
                    <label class="block text-sm font-medium text-gray-700 mb-2">
                        Trailer URL
                        <span class="text-gray-400 font-normal">(Optional)</span>
                    </label>
                    <input type="url" 
                           name="trailer_url" 
                           value="{{ old('trailer_url', $film->trailer_url ?? '') }}"
                           class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500"
                           placeholder="https://www.youtube.com/watch?v=...">
                    <p class="mt-1 text-xs text-gray-500">
                        <i class="fas fa-info-circle mr-1"></i>
                        Enter YouTube, Vimeo, or other video platform URL
                    </p>
                </div>
            </div>
        </div>

        <!-- Image Management -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-images text-blue-600 mr-2"></i>
                Image Management
            </h3>
            
            @if(isset($film))
                <!-- Edit Mode: Show link to manage media -->
                <div class="bg-blue-50 border border-blue-200 rounded-lg p-6 text-center">
                    <i class="fas fa-info-circle text-blue-600 text-3xl mb-3"></i>
                    <p class="text-gray-700 mb-4">
                        Untuk mengelola poster dan backdrop, gunakan halaman detail film.
                    </p>
                    <a href="{{ \App\Support\ReturnUrl::add(route('admin.films.show', $film->id), $returnUrl) }}" 
                       class="inline-flex items-center bg-blue-600 hover:bg-blue-700 text-white px-6 py-3 rounded-lg font-medium transition-colors duration-200">
                        <i class="fas fa-images mr-2"></i>
                        Kelola Media ({{ $film->movieMedia->count() }} media)
                    </a>
                </div>
            @else
                <!-- Create Mode: Show info message -->
                <div class="bg-yellow-50 border border-yellow-200 rounded-lg p-6 text-center">
                    <i class="fas fa-exclamation-triangle text-yellow-600 text-3xl mb-3"></i>
                    <p class="text-gray-700 mb-2 font-medium">
                        Upload poster dan backdrop hanya tersedia setelah film disimpan
                    </p>
                    <p class="text-sm text-gray-600">
                        Simpan film terlebih dahulu, kemudian Anda dapat menambahkan media dari halaman detail film.
                    </p>
                </div>
            @endif
        </div>

        <!-- Genres -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-tags text-blue-600 mr-2"></i>
                Genres
            </h3>
            <x-admin.searchable-multiselect
                name="genres[]"
                :options="$genres"
                :selected="old('genres', isset($film) ? $film->movieGenres->pluck('genre_id')->all() : [])"
                placeholder="Search genres..."
            />
        </div>

        <!-- Streaming Services -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-tv text-blue-600 mr-2"></i>
                Available on Streaming Services
            </h3>
            
            <div class="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-4">
                @foreach($services as $service)
                <label class="flex items-center space-x-3 cursor-pointer p-3 border-2 rounded-lg hover:bg-gray-50 
                       {{ isset($film) && $film->movieServices->pluck('service_id')->contains($service->id) ? 'border-blue-500 bg-blue-50' : 'border-gray-200' }}">
                    <input type="checkbox" 
                           name="services[]"
                           value="{{ $service->id }}"
                           {{ isset($film) && $film->movieServices->pluck('service_id')->contains($service->id) ? 'checked' : '' }}
                           class="rounded text-blue-600 focus:ring-2 focus:ring-blue-500">
                    <div class="flex items-center space-x-2">
                        <span class="text-sm font-medium">{{ $service->name }}</span>
                    </div>
                </label>
                @endforeach
            </div>
        </div>

        <!-- Countries -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-globe text-blue-600 mr-2"></i>
                Countries
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Searchable multi-select — {{ $countries->count() }} countries total.
            </p>
            <x-admin.searchable-multiselect
                name="countries[]"
                :options="$countries"
                :selected="old('countries', isset($film) ? $film->movieCountries->pluck('country_id')->all() : [])"
                placeholder="Search countries..."
            />
        </div>

        <!-- Languages -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-language text-blue-600 mr-2"></i>
                Languages
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Searchable multi-select — {{ $languages->count() }} languages total.
            </p>
            <x-admin.searchable-multiselect
                name="languages[]"
                :options="$languages"
                :selected="old('languages', isset($film) ? $film->movieLanguages->pluck('language_id')->all() : [])"
                placeholder="Search languages..."
            />
        </div>

        <!-- Production Houses -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-building text-blue-600 mr-2"></i>
                Production Houses
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Bisa pilih dari {{ $productionHouses->count() }} production house yang ada, atau tambahkan baru langsung dari dropdown.
            </p>
            <x-admin.searchable-multiselect
                name="production_houses[]"
                :options="$productionHouses"
                :selected="old('production_houses', isset($film) ? $film->movieProductionHouses->pluck('production_house_id')->all() : [])"
                placeholder="Search production houses..."
                add-url="{{ route('admin.production-houses.store') }}"
                add-label="+ Add Production House"
                add-placeholder="Production house name... e.g. A24"
                add-button-text="Add"
            />
        </div>

        <!-- Themes -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-4 flex items-center">
                <i class="fas fa-palette text-purple-600 mr-2"></i>
                Themes
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Tema/mood film seperti "Coming of age" atau "Mind-bending twists" — {{ $themes->count() }} themes tersedia, bisa tambah baru.
            </p>
            <x-admin.searchable-multiselect
                name="themes[]"
                :options="$themes"
                :selected="old('themes', isset($film) ? $film->movieThemes->pluck('theme_id')->all() : [])"
                placeholder="Search themes..."
                add-url="{{ route('admin.themes.store') }}"
                add-label="+ Add Theme"
                add-placeholder="Theme name... e.g. Mind-bending twists"
                add-button-text="Add"
            />
        </div>

        <!-- Release Dates -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-2 flex items-center">
                <i class="fas fa-calendar-alt text-blue-600 mr-2"></i>
                Release Dates
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Multiple releases per film — premiere/festival, theatrical, streaming. Satu baris per rilis. Tanggal premiere paling awal dipakai sebagai primary release date.
            </p>

            @php
                $releaseErrorIndexes = [];
                foreach ($errors->messages() as $errorKey => $messages) {
                    if (preg_match('/^releases\.(\d+)\./', (string) $errorKey, $m)) {
                        $releaseErrorIndexes[] = (int) $m[1];
                    }
                }
                $releaseErrorIndexes = array_values(array_unique($releaseErrorIndexes));
            @endphp
            <div
                x-data="releaseManager({
                    countries: {{ \Illuminate\Support\Js::from($releaseCountries->map(fn ($c) => ['id' => (int) $c->id, 'name' => $c->name, 'code' => $c->code])->all()) }},
                    rows: {{ \Illuminate\Support\Js::from($existingReleases) }},
                    errorIndexes: {{ \Illuminate\Support\Js::from($releaseErrorIndexes) }}
                })"
            >
                <!-- Skeleton Release Dates: tampil dari HTML awal sampai Alpine selesai render -->
                <div x-show="!ready" id="release-timeline-skeleton" class="border border-gray-200 rounded-lg p-4 mb-3 bg-gray-50/50">
                    <p class="text-sm text-gray-500 mb-3">
                        <i class="fas fa-spinner fa-spin mr-2 text-blue-500"></i>Memuat daftar release…
                    </p>
                    <div class="h-10 bg-gray-200 rounded animate-pulse mb-2"></div>
                    <div class="h-10 bg-gray-200 rounded animate-pulse mb-2"></div>
                    <div class="h-10 bg-gray-200 rounded animate-pulse"></div>
                </div>
                <!-- Fallback bila Alpine gagal termuat (dikelola vanilla JS, bukan Alpine) -->
                <div id="release-timeline-fallback" style="display:none" class="border border-amber-300 bg-amber-50 rounded-lg p-4 mb-3 text-sm text-amber-800">
                    <i class="fas fa-exclamation-triangle mr-2"></i>
                    JavaScript belum termuat — daftar release tidak dapat ditampilkan.
                    <a href="{{ request()->fullUrl() }}" class="font-semibold underline">Muat ulang halaman</a>.
                </div>
                <script>
                    window.__moviewReleaseReady = function () {
                        window.__moviewReleaseReadyFired = true;
                        var sk = document.getElementById('release-timeline-skeleton');
                        var fb = document.getElementById('release-timeline-fallback');
                        if (sk) sk.style.display = 'none';
                        if (fb) fb.style.display = 'none';
                    };
                    setTimeout(function () {
                        if (window.__moviewReleaseReadyFired) return;
                        var sk = document.getElementById('release-timeline-skeleton');
                        var fb = document.getElementById('release-timeline-fallback');
                        if (sk) sk.style.display = 'none';
                        if (fb) fb.style.display = '';
                    }, 15000);
                </script>
                <template x-for="(row, index) in visibleRows" :key="index">
                    <div class="border border-gray-200 rounded-lg p-4 mb-3 bg-gray-50/50"
                         :class="hasError(index) ? 'ring-2 ring-red-500 border-red-300' : ''">
                        <div class="grid grid-cols-1 md:grid-cols-12 gap-4 items-start">
                            <!-- Type -->
                            <div class="md:col-span-3">
                                <label class="block text-xs font-medium text-gray-600 mb-1">Type</label>
                                <select x-model="row.type"
                                        :name="`releases[${index}][type]`"
                                        class="w-full px-3 py-2 border border-gray-300 rounded-lg bg-white text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                                    <option value="premiere">Premiere / Festival</option>
                                    <option value="theatrical">Theatrical</option>
                                    <option value="streaming">Streaming</option>
                                </select>
                            </div>

                            <!-- Country: searchable single select -->
                            <div class="md:col-span-3">
                                <label class="block text-xs font-medium text-gray-600 mb-1">Country</label>
                                <div x-data="moviewSingleSelect({ options: countries.map(c => ({ value: c.code, label: c.name })), selected: row.country_code || '', placeholder: 'Cari negara...', emptyText: 'Negara tidak ditemukan' })"
                                     x-effect="row.country_code = selected">
                                    <input type="hidden" :name="`releases[${index}][country_code]`" :value="selected">
                                    <button type="button"
                                            @click="open = !open; if (open) $nextTick(() => $refs.search.focus())"
                                            class="w-full px-3 py-2 border border-gray-300 rounded-lg bg-white text-sm text-left flex items-center justify-between focus:outline-none focus:ring-2 focus:ring-blue-500">
                                        <span class="truncate" :class="selectedLabel() ? 'text-gray-800' : 'text-gray-400'"
                                              x-text="selectedLabel() || 'Pilih negara...'"></span>
                                        <i class="fas fa-chevron-down text-gray-400 text-xs transition-transform" :class="open ? 'rotate-180' : ''"></i>
                                    </button>
                                    <div x-show="open" x-cloak x-transition @click.outside="open = false"
                                         class="absolute z-30 mt-1 w-full bg-white border border-gray-300 rounded-lg shadow-lg overflow-hidden">
                                        <div class="p-2 border-b border-gray-200 bg-gray-50 relative">
                                            <i class="fas fa-search text-gray-400 absolute left-4 top-1/2 -translate-y-1/2 text-sm"></i>
                                            <input type="text" x-ref="search" x-model="query"
                                                   class="w-full pl-8 pr-2 py-1.5 border border-gray-300 rounded text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
                                                   placeholder="Cari negara...">
                                        </div>
                                        <div class="max-h-56 overflow-y-auto p-1">
                                            <template x-for="option in filtered()" :key="option.value">
                                                <button type="button" @click="select(option.value)"
                                                        class="w-full flex items-center px-3 py-1.5 rounded hover:bg-blue-50 text-sm text-left"
                                                        :class="selected === option.value ? 'bg-blue-50 text-blue-700' : 'text-gray-700'">
                                                    <span x-text="option.label"></span>
                                                </button>
                                            </template>
                                            <p x-show="filtered().length === 0" class="text-sm text-gray-400 text-center py-2">Negara tidak ditemukan</p>
                                        </div>
                                    </div>
                                </div>
                            </div>

                            <!-- Name (festival / platform) — hidden for theatrical -->
                            <div class="md:col-span-3" x-show="row.type !== 'theatrical'">
                                <label class="block text-xs font-medium text-gray-600 mb-1">
                                    <span x-text="row.type === 'premiere' ? 'Festival Name' : 'Platform Name'"></span>
                                    <span class="text-gray-400 font-normal">(optional)</span>
                                </label>
                                <input type="text"
                                       x-model="row.name"
                                       :name="`releases[${index}][name]`"
                                       :placeholder="row.type === 'premiere' ? 'e.g. Cannes Film Festival' : 'e.g. Netflix'"
                                       class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                            </div>
                            <div class="md:col-span-3" x-show="row.type === 'theatrical'">
                                <label class="block text-xs font-medium text-gray-600 mb-1">&nbsp;</label>
                                <p class="px-3 py-2 text-xs text-gray-400 bg-gray-100 rounded-lg">Nama tidak diperlukan untuk rilis theatrical</p>
                            </div>

                            <!-- Date -->
                            <div class="md:col-span-2">
                                <label class="block text-xs font-medium text-gray-600 mb-1">Date</label>
                                <input type="date"
                                       x-model="row.release_date"
                                       :name="`releases[${index}][release_date]`"
                                       class="w-full px-3 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                            </div>

                            <!-- Remove -->
                            <div class="md:col-span-1 flex md:justify-end">
                                <button type="button"
                                        @click="removeRow(index)"
                                        class="mt-6 p-2 text-red-500 hover:text-red-700 hover:bg-red-50 rounded-lg"
                                        title="Remove release">
                                    <i class="fas fa-trash-alt"></i>
                                </button>
                            </div>
                        </div>
                    </div>
                </template>

                <!-- Baris di luar batch: tetap ikut terkirim via hidden input (index asli dipertahankan) -->
                <template x-for="entry in hiddenRows" :key="'hidden-' + entry.i">
                    <div x-cloak>
                        <input type="hidden" :name="`releases[${entry.i}][type]`" :value="entry.row.type">
                        <input type="hidden" :name="`releases[${entry.i}][country_code]`" :value="entry.row.country_code || ''">
                        <input type="hidden" :name="`releases[${entry.i}][name]`" :value="entry.row.name || ''">
                        <input type="hidden" :name="`releases[${entry.i}][release_date]`" :value="entry.row.release_date || ''">
                    </div>
                </template>

                <div x-show="rows.length > 0" x-cloak class="flex items-center justify-between mb-3 text-sm text-gray-600">
                    <span>
                        Menampilkan <span x-text="Math.min(visibleCount, rows.length)"></span> dari <span x-text="rows.length"></span> rilis
                    </span>
                    <button type="button"
                            x-show="rows.length > visibleCount"
                            @click="visibleCount += 20"
                            class="px-3 py-1.5 text-sm font-medium text-blue-600 border border-blue-300 rounded-lg hover:bg-blue-50">
                        Tampilkan 20 lagi
                    </button>
                </div>

                <template x-if="ready && rows.length === 0">
                    <p class="text-sm text-gray-400 text-center py-3">
                        Belum ada release. Tambahkan baris di bawah.
                    </p>
                </template>

                <button type="button"
                        @click="addRow()"
                        class="w-full px-4 py-3 text-sm font-medium text-blue-600 hover:bg-blue-50 rounded-lg border-2 border-dashed border-blue-300 transition-colors duration-200 flex items-center justify-center mb-3">
                    <i class="fas fa-plus mr-2"></i>
                    Add Release Date
                </button>

                <button type="button"
                        @click="importOpen = true; importText = ''; importRows = []; importWarnings = []; importError = ''"
                        class="w-full px-4 py-3 text-sm font-medium text-purple-700 hover:bg-purple-50 rounded-lg border-2 border-dashed border-purple-300 transition-colors duration-200 flex items-center justify-center">
                    <i class="fas fa-paste mr-2"></i>
                    Import dari Teks
                </button>

                <!-- Import dari Teks Modal (inside releaseManager Alpine scope) -->
                <div x-show="importOpen" x-cloak class="fixed inset-0 z-[130] flex items-center justify-center p-4">
                    <div class="absolute inset-0 bg-black bg-opacity-50" @click="importOpen = false"></div>
                    <div class="relative bg-white rounded-lg shadow-xl w-full max-w-4xl max-h-[90vh] flex flex-col">
                        <div class="flex items-center justify-between px-6 py-4 border-b border-gray-200">
                            <div>
                                <h3 class="text-lg font-semibold text-gray-900">
                                    <i class="fas fa-paste mr-2 text-purple-600"></i>Import Release Dates dari Teks
                                </h3>
                                <p class="text-sm text-gray-500 mt-1">
                                    Paste teks mentah (format flat), lalu tekan Parse untuk melihat preview. Belum ada yang disimpan ke database.
                                </p>
                            </div>
                            <button type="button" @click="importOpen = false" class="text-gray-400 hover:text-gray-600">
                                <i class="fas fa-times text-xl"></i>
                            </button>
                        </div>

                        <div class="px-6 py-5 space-y-4 overflow-y-auto">
                            <!-- Paste area -->
                            <div>
                                <label class="block text-sm font-medium text-gray-700 mb-2">Teks mentah</label>
                                <textarea x-model="importText"
                                          rows="5"
                                          class="w-full px-4 py-2 border border-gray-300 rounded-lg font-mono text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
                                          placeholder="Contoh: Farewell My Concubine Premiere 20 May 1993 France, Cannes Film Festival 16 Sep 1993 Canada ..."></textarea>
                                <div class="mt-2 flex items-center justify-between">
                                    <p class="text-xs text-gray-400">
                                        Format: <code>&lt;judul&gt;</code> Premiere / Theatrical / Streaming lalu <code>tanggal negara</code> berulang.
                                        Negara dan Festival Name dipisah koma: <code>France, Cannes</code> → Festival Name "Cannes" (optional).
                                    </p>
                                    <button type="button"
                                            @click="importText = exampleText"
                                            class="text-xs text-purple-600 hover:text-purple-800 font-medium">
                                        <i class="fas fa-arrow-circle-down mr-1"></i>Contoh
                                    </button>
                                </div>
                            </div>

                            <!-- Parse button -->
                            <div class="flex items-center gap-3">
                                <button type="button"
                                        @click="runParse()"
                                        :disabled="importParsing || !importText.trim()"
                                        class="px-5 py-2 bg-purple-600 text-white rounded-lg hover:bg-purple-700 disabled:opacity-50 disabled:cursor-not-allowed">
                                    <i class="fas fa-play mr-2"></i>Parse
                                </button>
                                <span x-show="importParsing" class="text-sm text-gray-500"><i class="fas fa-spinner fa-spin mr-1"></i>Memproses...</span>
                                <span x-show="importError" class="text-sm text-red-600"><i class="fas fa-exclamation-circle mr-1"></i><span x-text="importError"></span></span>
                            </div>

                            <!-- Preview table -->
                            <template x-if="importParsed">
                                <div>
                                    <div class="flex items-center justify-between mb-2">
                                        <h4 class="text-sm font-semibold text-gray-800">
                                            Preview (<span x-text="importRows.length"></span> baris)
                                        </h4>
                                        <span x-show="importWarnings.length" class="text-xs text-amber-600 font-medium">
                                            <i class="fas fa-exclamation-triangle mr-1"></i><span x-text="importWarnings.length"></span> baris gagal parse
                                        </span>
                                    </div>

                                    <div class="overflow-x-auto border border-gray-200 rounded-lg">
                                        <table class="mv-table min-w-full divide-y divide-gray-200">
                                            <thead class="bg-gray-50">
                                                <tr>
                                                    <th class="px-3 py-2 text-left text-xs font-medium text-gray-500 uppercase tracking-wider w-28">Tipe</th>
                                                    <th class="px-3 py-2 text-left text-xs font-medium text-gray-500 uppercase tracking-wider w-48">Negara</th>
                                                    <th class="px-3 py-2 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Festival/Platform</th>
                                                    <th class="px-3 py-2 text-left text-xs font-medium text-gray-500 uppercase tracking-wider w-40">Tanggal</th>
                                                    <th class="px-3 py-2 text-right text-xs font-medium text-gray-500 uppercase tracking-wider w-10"></th>
                                                </tr>
                                            </thead>
                                            <tbody class="bg-white divide-y divide-gray-200">
                                                <template x-for="(row, i) in importRows" :key="i">
                                                    <tr>
                                                        <td class="px-3 py-2">
                                                            <select x-model="row.type" class="w-full px-2 py-1.5 border border-gray-300 rounded text-sm">
                                                                <option value="premiere">Premiere</option>
                                                                <option value="theatrical">Theatrical</option>
                                                                <option value="streaming">Streaming</option>
                                                            </select>
                                                        </td>
                                                        <td class="px-3 py-2">
                                                            <div class="relative">
                                                                <div x-data="moviewSingleSelect({ options: countries.map(c => ({ value: c.code, label: c.name })), selected: row.country_code || '', placeholder: 'Cari negara...', emptyText: 'Negara tidak ditemukan' })"
     x-effect="row.country_code = selected">
    <input type="hidden" :name="`preview_countries[${i}]`" :value="selected">
    <button type="button"
            @click="open = !open; if (open) $nextTick(() => $refs.search.focus())"
            class="w-full px-2 py-1.5 border border-gray-300 rounded bg-white text-sm text-left flex items-center justify-between">
        <span class="truncate" :class="selectedLabel() ? 'text-gray-800' : 'text-gray-400'"
              x-text="selectedLabel() || 'Pilih negara...'"></span>
        <i class="fas fa-chevron-down text-gray-400 text-xs" :class="open ? 'rotate-180' : ''"></i>
    </button>
    <div x-show="open" x-cloak @click.outside="open = false"
         class="absolute z-30 mt-1 w-56 bg-white border border-gray-300 rounded shadow-lg">
        <div class="p-1.5 border-b border-gray-200 bg-gray-50 relative">
            <input type="text" x-ref="search" x-model="query" placeholder="Cari negara..."
                   class="w-full px-2 py-1 border border-gray-300 rounded text-xs">
        </div>
        <div class="max-h-48 overflow-y-auto p-1">
            <template x-for="option in filtered()" :key="option.value">
                <button type="button" @click="select(option.value)"
                        class="w-full text-left px-2 py-1 rounded hover:bg-blue-50 text-xs"
                        :class="selected === option.value ? 'bg-blue-50 text-blue-700' : 'text-gray-700'"
                        x-text="option.label"></button>
            </template>
            <p x-show="filtered().length === 0" class="text-xs text-gray-400 text-center py-1">Negara tidak ditemukan</p>
        </div>
    </div>
</div>
                                                        </td>
                                                        <td class="px-3 py-2">
                                                            <input type="text"
                                                                   x-model="row.name"
                                                                   :placeholder="row.type === 'theatrical' ? '(tidak diperlukan)' : 'Nama festival / platform'"
                                                                   :disabled="row.type === 'theatrical'"
                                                                   class="w-full px-2 py-1.5 border border-gray-300 rounded text-sm disabled:bg-gray-100 disabled:text-gray-400">
                                                        </td>
                                                        <td class="px-3 py-2">
                                                            <input type="date" x-model="row.release_date" class="w-full px-2 py-1.5 border border-gray-300 rounded text-sm">
                                                        </td>
                                                        <td class="px-3 py-2 text-right">
                                                            <button type="button"
                                                                    @click="importRows.splice(i, 1)"
                                                                    class="p-1.5 text-red-500 hover:text-red-700 hover:bg-red-50 rounded"
                                                                    title="Hapus baris">
                                                                <i class="fas fa-trash-alt"></i>
                                                            </button>
                                                        </td>
                                                    </tr>
                                                </template>
                                                <tr x-show="importRows.length === 0">
                                                    <td colspan="5" class="px-3 py-6 text-center text-sm text-gray-400">
                                                        Belum ada baris. Tempel teks lalu tekan Parse.
                                                    </td>
                                                </tr>
                                            </tbody>
                                        </table>
                                    </div>

                                    <!-- Warnings -->
                                    <template x-if="importWarnings.length > 0">
                                        <div class="mt-3 border border-amber-300 bg-amber-50 rounded-lg p-3">
                                            <p class="text-xs font-semibold text-amber-800 mb-2">
                                                <i class="fas fa-exclamation-triangle mr-1"></i>Baris gagal parse — perlu ditambah manual:
                                            </p>
                                            <ul class="space-y-1">
                                                <template x-for="(w, wi) in importWarnings" :key="wi">
                                                    <li class="text-xs text-amber-700 flex items-start">
                                                        <span class="font-medium mr-2 w-20 shrink-0 uppercase" x-text="w.type"></span>
                                                        <span class="italic mr-2 truncate" x-text="w.raw"></span>
                                                        <span x-text="w.reason"></span>
                                                    </li>
                                                </template>
                                            </ul>
                                        </div>
                                    </template>
                                </div>
                            </template>
                        </div>

                        <div class="px-6 py-4 border-t border-gray-200 flex justify-between items-center">
                            <p class="text-xs text-gray-500">
                                Simpan hanya setelah kamu review baris di atas — belum menyentuh database.
                            </p>
                            <div class="flex space-x-3">
                                <button type="button" @click="importOpen = false" class="px-4 py-2 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50">
                                    Batal
                                </button>
                                <button type="button"
                                        @click="saveImport()"
                                        :disabled="importRows.length === 0"
                                        class="px-5 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700 disabled:opacity-50 disabled:cursor-not-allowed">
                                    <i class="fas fa-save mr-2"></i>Simpan Semua ke Daftar
                                </button>
                            </div>
                        </div>
                    </div>
                </div>
            </div>
        </div>

        <!-- Related Films (paling bawah, setelah Release Dates) -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-2 flex items-center">
                <i class="fas fa-link text-blue-600 mr-2"></i>
                Related Films
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Pilih film yang saling terkait (mis. Vengeance Trilogy). Relasi simetris — cukup input dari satu sisi, film tujuan otomatis menampilkan film ini. Urutan drag menentukan urutan tampil (tanpa label Part).
            </p>
            <div
                x-data="symmetricFilmsManager({
                    movies: {{ \Illuminate\Support\Js::from($allMovies->map(fn($m) => ['id' => (int)$m->id, 'name' => $m->title . ' (' . $m->release_year . ')'])->values()->all()) }},
                    selected: {{ \Illuminate\Support\Js::from(array_values((old('related_movies') !== null ? old('related_movies') : $existingRelatedIds ?? []))) }},
                    inputName: 'related_movies[]'
                })"
                class="space-y-3"
            >
                <!-- Search input -->
                <div class="relative">
                    <i class="fas fa-search text-gray-400 absolute left-3 top-1/2 -translate-y-1/2 text-sm"></i>
                    <input type="text" x-model="query" placeholder="Search film to add as related..."
                           class="w-full pl-9 pr-4 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500">
                </div>
                <!-- Search results -->
                <div class="max-h-40 overflow-y-auto border border-gray-200 rounded-lg" x-show="filteredMovies.length > 0" x-cloak>
                    <template x-for="m in filteredMovies" :key="m.id">
                        <button type="button" @click="add(m.id)"
                                class="w-full text-left px-3 py-2 hover:bg-blue-50 text-sm flex items-center justify-between"
                                :class="selected.includes(m.id) ? 'bg-blue-50 text-blue-700' : 'text-gray-700'">
                            <span x-text="m.name"></span>
                            <i class="fas fa-plus text-xs" x-show="!selected.includes(m.id)"></i>
                            <i class="fas fa-check text-xs" x-show="selected.includes(m.id)"></i>
                        </button>
                    </template>
                </div>
                <p x-show="query.trim() && filteredMovies.length === 0" class="text-sm text-gray-400 text-center py-2">No results</p>

                <!-- Selected list with drag -->
                <div class="border border-gray-200 rounded-lg p-3 bg-gray-50/50 min-h-[60px]">
                    <p class="text-xs font-semibold text-gray-600 mb-2">Urutan tampil (<span x-text="selected.length"></span> film) — drag untuk urutkan:</p>
                    <template x-if="selected.length === 0">
                        <p class="text-sm text-gray-400 text-center py-4">Belum ada related film. Cari dan klik film di atas.</p>
                    </template>
                    <div class="space-y-2">
                        <template x-for="(id, idx) in selected" :key="id">
                            <div class="flex items-center gap-2 bg-white border border-gray-200 rounded-lg px-3 py-2"
                                 draggable="true"
                                 @dragstart="dragStart(idx, $event)"
                                 @dragover.prevent
                                 @drop="drop(idx, $event)"
                                 @dragenter.prevent>
                                <i class="fas fa-grip-lines text-gray-400 cursor-move" title="Drag untuk urutkan"></i>
                                <span class="text-sm font-medium text-gray-800 flex-1 truncate" x-text="movieName(id)"></span>
                                <span class="text-xs text-gray-500" x-text="'#' + (idx+1)"></span>
                                <button type="button" @click="remove(id)" class="text-red-400 hover:text-red-600 p-1" title="Hapus" aria-label="Hapus related film"><i class="fas fa-xmark"></i></button>
                            </div>
                        </template>
                    </div>
                    <!-- Hidden inputs in order -->
                    <template x-for="id in selected" :key="'input-'+id">
                        <input type="hidden" :name="inputName" :value="id">
                    </template>
                </div>
            </div>
        </div>

        <!-- Similar Films (paling bawah, setelah Related Films) -->
        <div class="bg-white rounded-lg shadow p-6">
            <h3 class="text-lg font-semibold mb-2 flex items-center">
                <i class="fas fa-clone text-purple-600 mr-2"></i>
                Similar Films
            </h3>
            <p class="text-sm text-gray-500 mb-4">
                <i class="fas fa-info-circle mr-1"></i>
                Pilih film yang mirip (manual). Relasi simetris, urutan drag menentukan urutan tampil. Skip saran genre untuk sekarang.
            </p>
            <div
                x-data="symmetricFilmsManager({
                    movies: {{ \Illuminate\Support\Js::from($allMovies->map(fn($m) => ['id' => (int)$m->id, 'name' => $m->title . ' (' . $m->release_year . ')'])->values()->all()) }},
                    selected: {{ \Illuminate\Support\Js::from(array_values((old('similar_movies') !== null ? old('similar_movies') : $existingSimilarIds ?? []))) }},
                    inputName: 'similar_movies[]'
                })"
                class="space-y-3"
            >
                <!-- Search input -->
                <div class="relative">
                    <i class="fas fa-search text-gray-400 absolute left-3 top-1/2 -translate-y-1/2 text-sm"></i>
                    <input type="text" x-model="query" placeholder="Search film to add as similar..."
                           class="w-full pl-9 pr-4 py-2 border border-gray-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-purple-500">
                </div>
                <!-- Search results -->
                <div class="max-h-40 overflow-y-auto border border-gray-200 rounded-lg" x-show="filteredMovies.length > 0" x-cloak>
                    <template x-for="m in filteredMovies" :key="m.id">
                        <button type="button" @click="add(m.id)"
                                class="w-full text-left px-3 py-2 hover:bg-purple-50 text-sm flex items-center justify-between"
                                :class="selected.includes(m.id) ? 'bg-purple-50 text-purple-700' : 'text-gray-700'">
                            <span x-text="m.name"></span>
                            <i class="fas fa-plus text-xs" x-show="!selected.includes(m.id)"></i>
                            <i class="fas fa-check text-xs" x-show="selected.includes(m.id)"></i>
                        </button>
                    </template>
                </div>
                <p x-show="query.trim() && filteredMovies.length === 0" class="text-sm text-gray-400 text-center py-2">No results</p>

                <!-- Selected list with drag -->
                <div class="border border-gray-200 rounded-lg p-3 bg-gray-50/50 min-h-[60px]">
                    <p class="text-xs font-semibold text-gray-600 mb-2">Urutan tampil (<span x-text="selected.length"></span> film) — drag untuk urutkan:</p>
                    <template x-if="selected.length === 0">
                        <p class="text-sm text-gray-400 text-center py-4">Belum ada similar film. Cari dan klik film di atas.</p>
                    </template>
                    <div class="space-y-2">
                        <template x-for="(id, idx) in selected" :key="id">
                            <div class="flex items-center gap-2 bg-white border border-gray-200 rounded-lg px-3 py-2"
                                 draggable="true"
                                 @dragstart="dragStart(idx, $event)"
                                 @dragover.prevent
                                 @drop="drop(idx, $event)"
                                 @dragenter.prevent>
                                <i class="fas fa-grip-lines text-gray-400 cursor-move" title="Drag untuk urutkan"></i>
                                <span class="text-sm font-medium text-gray-800 flex-1 truncate" x-text="movieName(id)"></span>
                                <span class="text-xs text-gray-500" x-text="'#' + (idx+1)"></span>
                                <button type="button" @click="remove(id)" class="text-red-400 hover:text-red-600 p-1" title="Hapus" aria-label="Hapus similar film"><i class="fas fa-xmark"></i></button>
                            </div>
                        </template>
                    </div>
                    <!-- Hidden inputs in order -->
                    <template x-for="id in selected" :key="'input-'+id">
                        <input type="hidden" :name="inputName" :value="id">
                    </template>
                </div>
            </div>
        </div>

        <!-- Form Actions -->
        <div class="bg-white rounded-lg shadow p-6">
            <div class="flex justify-between items-center">
                <a href="{{ $backUrl }}"
                   data-no-history
                   class="px-6 py-2 border border-gray-300 rounded-lg text-gray-700 hover:bg-gray-50">
                    Cancel
                </a>
                <div class="flex space-x-3">
                    @if(!isset($film))
                        <button type="submit"
                                name="status"
                                value="draft"
                                class="px-6 py-2 bg-gray-500 text-white rounded-lg hover:bg-gray-600">
                            <i class="fas fa-file mr-2"></i>
                            Save as Draft
                        </button>
                        <button type="submit"
                                name="status"
                                value="published"
                                class="px-6 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700">
                            <i class="fas fa-check-circle mr-2"></i>
                            Publish Film
                        </button>
                    @elseif($film->status === 'published')
                        <button type="submit"
                                name="status"
                                value="published"
                                class="px-6 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700">
                            <i class="fas fa-save mr-2"></i>
                            Save Changes
                        </button>
                    @else
                        <button type="submit"
                                name="status"
                                value="draft"
                                class="px-6 py-2 bg-gray-500 text-white rounded-lg hover:bg-gray-600">
                            <i class="fas fa-file mr-2"></i>
                            Save Draft
                        </button>
                        <button type="submit"
                                name="status"
                                value="published"
                                class="px-6 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700">
                            <i class="fas fa-check-circle mr-2"></i>
                            Update &amp; Publish
                        </button>
                    @endif
                </div>
            </div>
        </div>
    </form>
</div>

<script>
// Searchable single-select used for release countries (searchable dropdown).
if (typeof moviewSingleSelect !== 'function') {
    window.moviewSingleSelect = function (cfg) {
        return {
            options: cfg.options || [],
            selected: cfg.selected || '',
            placeholder: cfg.placeholder || '',
            emptyText: cfg.emptyText || 'Tidak ada hasil',
            open: false,
            query: '',
            selectedLabel() {
                const found = this.options.find(o => o.value === this.selected);
                return found ? found.label : '';
            },
            filtered() {
                const q = (this.query || '').trim().toLowerCase();
                if (!q) return this.options;
                return this.options.filter(o => o.label.toLowerCase().includes(q));
            },
            select(value) {
                this.selected = value;
                this.open = false;
                this.query = '';
            },
        };
    };
}
function releaseManager(cfg) {
    return {
        ready: false,
        visibleCount: 20,
        errorIndexes: cfg.errorIndexes || [],
        init() {
            if (this.errorIndexes.length) {
                this.visibleCount = Math.max(20, Math.max.apply(null, this.errorIndexes) + 1);
            }
            // Sembunyikan skeleton SETELAH render baris selesai (nextTick), bukan saat init awal,
            // agar skeleton menutupi periode render berat tanpa berkedip.
            this.$nextTick(() => {
                this.ready = true;
                if (typeof window.__moviewReleaseReady === 'function') window.__moviewReleaseReady();
            });
        },
        get visibleRows() {
            return this.rows.slice(0, this.visibleCount);
        },
        get hiddenRows() {
            const out = [];
            for (let i = this.visibleCount; i < this.rows.length; i++) {
                out.push({ i: i, row: this.rows[i] });
            }
            return out;
        },
        hasError(index) {
            return this.errorIndexes.indexOf(index) !== -1;
        },
        countries: cfg.countries || [],
        rows: cfg.rows && cfg.rows.length ? cfg.rows.map(normalizeRow) : [],
        // Import dari teks state
        importOpen: false,
        importText: '',
        importRows: [],
        importWarnings: [],
        importError: '',
        importParsing: false,
        importParsed: false,
        exampleText: 'Farewell My Concubine Premiere 20 May 1993 France, Cannes Film Festival 16 Sep 1993 Canada 04 Nov 1993 Argentina 02 Dec 1993 Germany Netherlands 10 Dec 1993 Taiwan 31 Dec 1993 Portugal 07 Jan 1994 UK 11 Feb 1994 Japan Theatrical 01 Jan 1993 Hong Kong 26 Jul 1993 China 16 Sep 1993 USA 26 Oct 1993 France 24 Dec 1993 South Korea 03 Feb 1994 Australia',
        async runParse() {
            const text = (this.importText || '').trim();
            if (!text) return;
            this.importParsing = true;
            this.importError = '';
            this.importParsed = false;
            this.importRows = [];
            this.importWarnings = [];
            try {
                const resp = await fetch('{{ route('admin.films.parse-releases') }}', {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/json',
                        'X-CSRF-TOKEN': document.querySelector('meta[name="csrf-token"]')?.content || ''
                    },
                    body: JSON.stringify({ text })
                });
                const data = await resp.json();
                if (!resp.ok) {
                    this.importError = data.message || 'Gagal memparse teks.';
                    return;
                }
                this.importRows = (data.rows || []).map(r => Object.assign(emptyRow(), {
                    type: r.type,
                    country_code: r.country_code || '',
                    name: r.name || '',
                    release_date: r.release_date || ''
                }));
                this.importWarnings = data.warnings || [];
                this.importParsed = true;
            } catch (e) {
                this.importError = 'Terjadi kesalahan saat menghubungi server.';
            } finally {
                this.importParsing = false;
            }
        },
        saveImport() {
            this.importRows.forEach(r => {
                this.rows.push(Object.assign(emptyRow(), {
                    type: r.type,
                    country_code: r.country_code || '',
                    name: r.name || '',
                    release_date: r.release_date || ''
                }));
            });
            this.importOpen = false;
            this.importParsed = false;
            this.importRows = [];
            this.importWarnings = [];
            this.visibleCount = Math.max(this.visibleCount, this.rows.length);
            if (window.showToast) {
                window.showToast('Baris release ditambahkan ke daftar. Simpan film untuk menyimpannya.', 'success');
            }
        },
        addRow() {
            const i = this.rows.length;
            this.rows.push(emptyRow());
            if (i >= this.visibleCount) this.visibleCount = i + 1;
            this.$nextTick(() => {
                const el = document.querySelector('[name="releases[' + i + '][release_date]"]');
                if (el) {
                    el.scrollIntoView({ block: 'center' });
                    el.focus();
                }
            });
        },
        removeRow(index) {
            this.rows.splice(index, 1);
        },
    };
}
function emptyRow() {
    return { type: 'theatrical', country_code: '', name: '', release_date: '', query: '', open: false };
}
function normalizeRow(row) {
    return Object.assign({}, emptyRow(), row || {});
}
function symmetricFilmsManager(cfg) {
    return {
        movies: cfg.movies || [],
        selected: cfg.selected ? cfg.selected.slice() : [],
        inputName: cfg.inputName || 'related_movies[]',
        query: '',
        dragIdx: null,
        get filteredMovies() {
            const q = (this.query || '').trim().toLowerCase();
            let list = this.movies.filter(m => !this.selected.includes(m.id));
            if (q) list = list.filter(m => m.name.toLowerCase().includes(q));
            return list.slice(0, 20);
        },
        movieName(id) {
            const m = this.movies.find(x => x.id === id);
            return m ? m.name : '#' + id;
        },
        add(id) {
            if (!this.selected.includes(id)) this.selected.push(id);
            this.query = '';
        },
        remove(id) {
            this.selected = this.selected.filter(x => x !== id);
        },
        dragStart(idx, e) {
            this.dragIdx = idx;
            e.dataTransfer.effectAllowed = 'move';
        },
        drop(idx, e) {
            if (this.dragIdx === null || this.dragIdx === idx) return;
            const item = this.selected.splice(this.dragIdx, 1)[0];
            this.selected.splice(idx, 0, item);
            this.dragIdx = null;
        }
    };
}
</script>
@endsection

@push('scripts')
<script>
window.tmdbSyncModal = function (cfg) {
    const routes = {
        search: @json(route('admin.films.tmdb.search')),
        preview: @json(url('/admin/films/tmdb/preview')),
        sync: @json(route('admin.films.tmdb.sync', ['id' => '__ID__'])),
    };
    const csrf = () => document.querySelector('meta[name="csrf-token"]')?.content || '';
    const readJson = async (resp) => {
        try { return await resp.json(); } catch (e) { return { success: false, message: 'Respons server tidak valid.' }; }
    };

    return {
        tmdbId: Number(cfg.tmdbId || 0),
        movieId: Number(cfg.movieId || 0),
        filmTitle: String(cfg.filmTitle || ''),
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
        selectedTmdbId: 0,
        includeMedia: true,
        saving: false,
        error: '',

        handleButtonClick() {
            if (this.saving) return;

            // Already linked to TMDB: sync directly, no search step.
            if (this.tmdbId > 0) {
                this.open = false;
                this.selectedTmdbId = this.tmdbId;
                this.sync();
                return;
            }

            this.openModal();
        },
        openModal() {
            this.reset();
            this.open = true;
            if (this.tmdbId > 0) {
                this.selectedTmdbId = this.tmdbId;
                this.loadPreview(this.tmdbId);
                return;
            }

            // Prefill with the film being edited and run the search immediately.
            this.query = this.filmTitle || '';
            if (this.query.trim()) {
                this.search(1);
            }
        },
        closeModal() {
            if (this.saving) return;
            this.open = false;
        },
        reset() {
            this.step = this.tmdbId > 0 ? 'preview' : 'search';
            this.query = '';
            this.results = [];
            this.searched = false;
            this.searching = false;
            this.page = 1;
            this.totalPages = 1;
            this.loadingPreview = false;
            this.preview = null;
            this.selectedTmdbId = this.tmdbId > 0 ? this.tmdbId : 0;
            this.saving = false;
            this.error = '';
        },
        backToSearch() {
            if (this.saving) return;
            this.step = 'search';
            this.preview = null;
            this.selectedTmdbId = 0;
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
            this.selectedTmdbId = item.tmdb_id;
            await this.loadPreview(item.tmdb_id);
        },
        async loadPreview(tmdbId) {
            if (!tmdbId || this.loadingPreview) return;
            this.loadingPreview = true;
            this.step = 'preview';
            this.error = '';
            try {
                const resp = await fetch(routes.preview + '/' + tmdbId, {
                    headers: { 'Accept': 'application/json' }
                });
                const data = await readJson(resp);
                if (!resp.ok || !data.success) {
                    throw new Error(data.message || 'Gagal memuat data film dari TMDB.');
                }
                this.preview = data.movie;
                this.selectedTmdbId = data.movie.tmdb_id || tmdbId;
            } catch (e) {
                this.preview = null;
                this.error = e.message || 'Gagal memuat data film dari TMDB.';
            } finally {
                this.loadingPreview = false;
            }
        },
        async sync() {
            if (this.saving || !this.selectedTmdbId) return;
            this.saving = true;
            this.error = '';
            try {
                const url = routes.sync.replace('__ID__', String(this.movieId));
                const resp = await fetch(url, {
                    method: 'POST',
                    headers: {
                        'Accept': 'application/json',
                        'Content-Type': 'application/json',
                        'X-CSRF-TOKEN': csrf()
                    },
                    body: JSON.stringify({ tmdb_id: this.selectedTmdbId, include_media: this.includeMedia })
                });
                const data = await readJson(resp);
                if (!resp.ok || !data.success) {
                    throw new Error(data.message || 'Sinkron TMDB gagal.');
                }
                if (data.redirect) {
                    window.location.href = data.redirect;
                    return;
                }
                window.location.reload();
            } catch (e) {
                const message = e.message || 'Sinkron TMDB gagal.';
                if (this.open) {
                    this.error = message;
                } else if (window.showToast) {
                    window.showToast(message, 'error');
                }
                this.saving = false;
            }
        },
    };
};
</script>
@endpush

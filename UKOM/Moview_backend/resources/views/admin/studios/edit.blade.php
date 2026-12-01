@extends('layouts.admin')

@section('title', 'Edit Studio')
@section('page-title', 'Edit Studio')
@section('page-subtitle', 'Perbarui data studio bioskop')

@section('content')
@php
    $returnUrl = \App\Support\ReturnUrl::fromRequest(request());
    $backUrl = $returnUrl ?? route($panelPrefix.'.studios.index');
@endphp
<div class="max-w-lg p-0 sm:p-6">

    <div class="mb-4">
        <a href="{{ $backUrl }}" data-no-history
           class="inline-flex items-center text-sm text-gray-500 hover:text-gray-800 transition">
            <i class="fas fa-arrow-left mr-2"></i> Kembali ke Daftar Studio
        </a>
    </div>

    <div class="bg-white rounded-xl shadow p-6">

        @if($errors->any())
            <div class="mb-4 px-4 py-3 bg-red-50 border border-red-300 text-red-700 rounded-lg text-sm">
                <ul class="list-disc list-inside space-y-1">
                    @foreach($errors->all() as $error)<li>{{ $error }}</li>@endforeach
                </ul>
            </div>
        @endif

        <form action="{{ route($panelPrefix.'.studios.update', $studio->id) }}" method="POST">
            @csrf
            @method('PUT')
            <input type="hidden" name="return" value="{{ $returnUrl }}">

            <div class="mb-5 {{ $isManager ? 'hidden' : '' }}">
                <label class="block text-sm font-medium text-gray-700 mb-1">
                    Bioskop <span class="text-red-500">*</span>
                </label>
                <select name="cinema_id" {{ $isManager ? '' : 'required' }}
                        class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    <option value="">-- Pilih Bioskop --</option>
                    @foreach($cinemas as $cinema)
                        <option value="{{ $cinema->id }}" {{ old('cinema_id', $studio->cinema_id) == $cinema->id ? 'selected' : '' }}>
                            {{ $cinema->cinema_name }}{{ $cinema->city ? ' — ' . $cinema->city : '' }}
                        </option>
                    @endforeach
                </select>
            </div>

            <div class="mb-5">
                <label class="block text-sm font-medium text-gray-700 mb-1">
                    Nama Studio <span class="text-red-500">*</span>
                </label>
                <input type="text" name="studio_name" required maxlength="100"
                       value="{{ old('studio_name', $studio->studio_name) }}"
                       class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
            </div>

            <div class="mb-5">
                <label class="block text-sm font-medium text-gray-700 mb-1">
                    Studio Type <span class="text-red-500">*</span>
                </label>
                <select name="studio_type" required
                        class="w-full border border-gray-300 rounded-lg px-3 py-2 text-sm focus:ring-2 focus:ring-blue-500 focus:outline-none">
                    @foreach($studioTypes as $type)
                        <option value="{{ $type }}" {{ old('studio_type', $studio->studio_type ?? 'Regular 2D') === $type ? 'selected' : '' }}>
                            {{ $type }}
                        </option>
                    @endforeach
                </select>
            </div>

            <div class="mb-6">
                <label class="block text-sm font-medium text-gray-700 mb-1">
                    Total Seats <span class="text-red-500">*</span>
                </label>
                {{-- Read-only: the value follows the seat layout, editing it here did nothing useful. --}}
                <input type="number" name="total_seats" required min="0" max="999" readonly
                       value="{{ old('total_seats', $studio->total_seats) }}"
                       class="w-full cursor-not-allowed border border-gray-200 bg-gray-100 px-3 py-2 text-sm text-gray-500 focus:outline-none">
                <p class="mt-1 text-xs text-gray-400">Diisi otomatis dari denah kursi studio.</p>
            </div>

            <div class="flex flex-wrap items-center gap-3">
                <button type="submit"
                        class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-blue-600 px-6 py-2 text-sm font-medium text-white transition hover:bg-blue-700">
                    <i class="fas fa-save mr-2"></i> Update Studio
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
@endsection

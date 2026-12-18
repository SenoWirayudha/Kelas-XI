@extends('layouts.admin')

@section('title', 'Event Festival')
@section('page-title', 'Event Festival')
@section('page-subtitle', 'Kelola event festival film dan sesinya')

@section('content')
@php
    $listReturn = \App\Support\ReturnUrl::current();
    $activeEmpty = $finishedEvents->total() > 0
        ? 'Tidak ada event aktif atau mendatang.'
        : 'Belum ada event festival.';
@endphp

<div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
    <div>
        <h2 class="text-lg font-semibold text-gray-900">Daftar Event</h2>
        <p class="text-sm text-gray-500">Satu sesi festival bisa berisi beberapa film.</p>
    </div>
    <a href="{{ \App\Support\ReturnUrl::add(route($panelPrefix.'.events.create'), $listReturn) }}"
       class="inline-flex min-h-[40px] items-center justify-center rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white transition hover:bg-blue-700">
        <i class="fas fa-plus mr-2"></i> Buat Event
    </a>
</div>

@if(session('success'))
    <div class="mb-4 rounded-lg border border-green-300 bg-green-50 px-4 py-3 text-sm text-green-700">
        {{ session('success') }}
    </div>
@endif
@if(session('error'))
    <div class="mb-4 rounded-lg border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-700">
        {{ session('error') }}
    </div>
@endif

@include('admin.events._table', [
    'events' => $activeEvents,
    'muted' => false,
    'emptyText' => $activeEmpty,
])

<div class="mt-4">{{ $activeEvents->links() }}</div>

@if($finishedEvents->total() > 0)
    <div class="mb-4 mt-10 border-t border-gray-200 pt-6">
        <h2 class="flex items-center gap-2 text-base font-semibold text-gray-700">
            <i class="fas fa-clock-rotate-left text-gray-400"></i>
            Event Selesai
            <span class="inline-flex min-w-[24px] items-center justify-center rounded-full bg-gray-100 px-2 py-0.5 text-xs font-semibold text-gray-600">
                {{ $finishedEvents->total() }}
            </span>
        </h2>
        <p class="mt-1 text-sm text-gray-500">Event yang tanggal akhirnya sudah lewat atau seluruh sesinya sudah berakhir.</p>
    </div>

    @include('admin.events._table', [
        'events' => $finishedEvents,
        'muted' => true,
        'emptyText' => '',
    ])

    <div class="mt-4">{{ $finishedEvents->links() }}</div>
@endif
@endsection

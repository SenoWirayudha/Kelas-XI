@extends('layouts.admin')

@section('title', 'Flagged Content')
@section('page-title', 'Flagged Content')
@section('page-subtitle', 'Semua konten yang dilaporkan: komentar review, komentar list dan review')

@php
    // Badge look per content type (same colours as the bell dropdown).
    $typeBadges = [
        'review_comment' => ['label' => 'Komentar Review', 'icon' => 'fa-comment', 'class' => 'bg-blue-100 text-blue-800'],
        'list_comment' => ['label' => 'Komentar List', 'icon' => 'fa-list', 'class' => 'bg-cyan-100 text-cyan-600'],
        'review' => ['label' => 'Review', 'icon' => 'fa-star', 'class' => 'bg-purple-100 text-purple-800'],
    ];
@endphp

@section('content')
@include('admin.partials.report-columns-warning')

<!-- Filter Section -->
<div class="bg-white rounded-lg shadow mb-6 p-4">
    <form method="GET" action="{{ route('admin.flagged.index') }}" class="flex flex-wrap gap-3">
        <div class="flex-1 min-w-[200px]">
            <input type="text"
                   name="search"
                   value="{{ $search }}"
                   placeholder="Cari isi laporan, penulis atau film/list..."
                   class="w-full px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
        </div>
        <select name="type"
                onchange="this.form.submit()"
                class="px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
            <option value="all" {{ $activeType === 'all' ? 'selected' : '' }}>Semua jenis</option>
            @foreach($types as $key => $label)
            <option value="{{ $key }}" {{ $activeType === $key ? 'selected' : '' }}>{{ $label }}</option>
            @endforeach
        </select>
        <button type="submit" class="px-6 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700">
            <i class="fas fa-search mr-2"></i>
            Search
        </button>
        @if($search !== '' || $activeType !== 'all')
        <a href="{{ route('admin.flagged.index') }}" class="px-6 py-2 border border-gray-300 rounded-lg hover:bg-gray-50">
            <i class="fas fa-times mr-2"></i>
            Clear
        </a>
        @endif
    </form>
</div>

<!-- Active Filters -->
@if($search !== '' || $activeType !== 'all')
<div class="mb-6">
    <div class="bg-blue-50 border border-blue-200 rounded-lg p-4">
        <div class="flex items-center justify-between">
            <div class="flex items-center space-x-2 flex-wrap">
                <span class="text-sm font-medium text-blue-800">Active filters:</span>

                @if($search !== '')
                <span class="inline-flex items-center px-3 py-1 rounded-full text-sm bg-blue-100 text-blue-800">
                    Search: {{ $search }}
                    <a href="{{ request()->fullUrlWithQuery(['search' => null]) }}" class="ml-2 hover:text-blue-600">
                        <i class="fas fa-times"></i>
                    </a>
                </span>
                @endif

                @if($activeType !== 'all')
                <span class="inline-flex items-center px-3 py-1 rounded-full text-sm bg-blue-100 text-blue-800">
                    Jenis: {{ $types[$activeType] ?? $activeType }}
                    <a href="{{ request()->fullUrlWithQuery(['type' => null]) }}" class="ml-2 hover:text-blue-600">
                        <i class="fas fa-times"></i>
                    </a>
                </span>
                @endif
            </div>

            <a href="{{ route('admin.flagged.index') }}" class="text-sm text-blue-600 hover:text-blue-800">
                Clear all
            </a>
        </div>
    </div>
</div>
@endif

<!-- Stats Cards -->
<div class="stat-grid mb-6">
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Total Flagged</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $totalFlagged])
                </div>
            </div>
            <div class="bg-red-100 p-3 rounded-full">
                <i class="fas fa-flag text-red-600 text-2xl"></i>
            </div>
        </div>
    </div>

    <a href="{{ route('admin.flagged.index', ['type' => 'review_comment']) }}"
       class="bg-white rounded-lg shadow p-6 hover:shadow-md transition-shadow">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Komentar Review</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $counts['review_comment']])
                </div>
            </div>
            <div class="bg-blue-100 p-3 rounded-full">
                <i class="fas fa-comments text-blue-600 text-2xl"></i>
            </div>
        </div>
    </a>

    <a href="{{ route('admin.flagged.index', ['type' => 'list_comment']) }}"
       class="bg-white rounded-lg shadow p-6 hover:shadow-md transition-shadow">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Komentar List</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $counts['list_comment']])
                </div>
            </div>
            <div class="bg-cyan-100 p-3 rounded-full">
                <i class="fas fa-list text-cyan-600 text-2xl"></i>
            </div>
        </div>
    </a>

    <a href="{{ route('admin.flagged.index', ['type' => 'review']) }}"
       class="bg-white rounded-lg shadow p-6 hover:shadow-md transition-shadow">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Review</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $counts['review']])
                </div>
            </div>
            <div class="bg-purple-100 p-3 rounded-full">
                <i class="fas fa-star text-purple-600 text-2xl"></i>
            </div>
        </div>
    </a>
</div>

<!-- Flagged Content Table -->
<div class="bg-white rounded-lg shadow overflow-hidden">
    <div class="overflow-x-auto">
        <table class="mv-table min-w-full divide-y divide-gray-200">
            <thead class="bg-gray-50">
                <tr>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Jenis</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Konten &amp; Alasan</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Film / List</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Penulis</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Dilaporkan</th>
                    <th class="px-6 py-3 text-center text-xs font-medium text-gray-500 uppercase tracking-wider">Actions</th>
                </tr>
            </thead>
            <tbody class="bg-white divide-y divide-gray-200">
                @forelse($items as $row)
                @php $badge = $typeBadges[$row['type']] ?? ['label' => $row['type'], 'icon' => 'fa-flag', 'class' => 'bg-gray-100 text-gray-800']; @endphp
                <tr class="hover:bg-gray-50">
                    <td class="px-6 py-4 whitespace-nowrap">
                        <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium {{ $badge['class'] }}">
                            <i class="fas {{ $badge['icon'] }} mr-1"></i>
                            {{ $badge['label'] }}
                        </span>
                        @if($row['context_note'])
                        <span class="ml-1 inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-gray-100 text-gray-800">
                            <i class="fas fa-reply mr-1"></i>{{ $row['context_note'] }}
                        </span>
                        @endif
                    </td>
                    <td class="px-6 py-4">
                        <div class="text-sm text-gray-900 max-w-xs">
                            <p class="line-clamp-2">{!! \App\Support\CommentText::html($row['content']) !!}</p>
                        </div>
                        <div class="mt-2">
                            @include('admin.partials.report-reason', [
                                'reason' => $row['reason'],
                                'detail' => $row['detail'],
                                'count' => $row['report_count'] ?? 0,
                            ])
                        </div>
                    </td>
                    <td class="px-6 py-4">
                        <div class="text-sm text-gray-900">
                            {{ $row['context'] ?? '-' }}
                        </div>
                    </td>
                    <td class="px-6 py-4 whitespace-nowrap">
                        <p class="text-sm text-gray-900">{{ $row['author'] ?? 'Unknown' }}</p>
                        <p class="text-xs text-gray-500">{{ $row['author_email'] ?? '' }}</p>
                    </td>
                    <td class="px-6 py-4 whitespace-nowrap text-sm text-gray-500">
                        {{ optional($row['reported_at'])->format('M d, Y') ?? '-' }}
                        <br>
                        <span class="text-xs text-gray-400">{{ optional($row['reported_at'])->diffForHumans() }}</span>
                    </td>
                    <td class="px-6 py-4 whitespace-nowrap text-center text-sm font-medium">
                        @php $rowType = $row['type']; @endphp
                        <div class="flex items-center justify-center space-x-2">
                            <form action="{{ $row['ban_route'] }}" method="POST" class="inline"
                                  data-confirm="{{ \App\Support\ModerationAction::removeConfirm($rowType) }}"
                                  data-confirm-detail="{{ \App\Support\ModerationAction::removeConfirmDetail($rowType) }}"
                                  data-confirm-text="Ya, Hapus"
                                  data-confirm-toast="{{ \App\Support\ModerationAction::removeToast($rowType) }}">
                                @csrf
                                @if(($row['ban_method'] ?? 'POST') !== 'POST')
                                @method($row['ban_method'])
                                @endif
                                <input type="hidden" name="return" value="{{ \App\Support\ReturnUrl::current() }}">
                                <button type="submit"
                                        class="inline-flex items-center whitespace-nowrap text-xs px-3 py-1 bg-red-600 hover:bg-red-700 text-white rounded transition-colors"
                                        title="{{ \App\Support\ModerationAction::removeTooltip($rowType) }}">
                                    <i class="fas fa-trash-alt mr-1"></i>
                                    {{ \App\Support\ModerationAction::removeLabel($rowType) }}
                                </button>
                            </form>
                            <form action="{{ $row['restore_route'] }}" method="POST" class="inline"
                                  data-confirm="{{ \App\Support\ModerationAction::dismissConfirm() }}"
                                  data-confirm-detail="{{ \App\Support\ModerationAction::dismissConfirmDetail($rowType) }}"
                                  data-confirm-text="Ya, Abaikan"
                                  data-confirm-danger="false"
                                  data-confirm-toast="{{ \App\Support\ModerationAction::dismissToast($rowType) }}">
                                @csrf
                                <input type="hidden" name="return" value="{{ \App\Support\ReturnUrl::current() }}">
                                <button type="submit"
                                        class="inline-flex items-center whitespace-nowrap text-xs px-3 py-1 border border-gray-300 bg-white text-gray-700 hover:bg-gray-50 rounded transition-colors"
                                        title="{{ \App\Support\ModerationAction::dismissTooltip($rowType) }}">
                                    <i class="fas fa-check mr-1"></i>
                                    {{ \App\Support\ModerationAction::dismissLabel() }}
                                </button>
                            </form>
                        </div>
                    </td>
                </tr>
                @empty
                <tr>
                    <td colspan="6" class="px-6 py-12 text-center">
                        <div class="flex flex-col items-center justify-center text-gray-400">
                            <i class="fas fa-flag text-6xl mb-4"></i>
                            <p class="text-lg font-medium text-gray-500">No flagged content</p>
                            <p class="text-sm text-gray-400 mt-2">Konten yang dilaporkan user akan muncul di sini</p>
                        </div>
                    </td>
                </tr>
                @endforelse
            </tbody>
        </table>
    </div>

    <!-- Pagination -->
    @if($items->hasPages())
    <div class="bg-gray-50 px-6 py-4 border-t border-gray-200">
        <div class="flex items-center justify-between">
            <div class="text-sm text-gray-700">
                Showing <span class="font-medium">{{ $items->firstItem() }}</span>
                to <span class="font-medium">{{ $items->lastItem() }}</span>
                of <span class="font-medium">{{ $items->total() }}</span> flagged items
            </div>
            <div>
                {{ $items->links() }}
            </div>
        </div>
    </div>
    @endif
</div>
@endsection

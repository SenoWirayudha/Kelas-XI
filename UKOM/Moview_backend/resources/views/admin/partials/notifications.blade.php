@if($flaggedComments->isEmpty() && $flaggedReviews->isEmpty() && $flaggedListComments->isEmpty())
<div class="p-8 text-center text-gray-500">
    <i class="fas fa-check-circle text-4xl mb-2 text-green-500"></i>
    <p class="font-medium">All clear!</p>
    <p class="text-sm">No flagged content</p>
</div>
@else
<div class="divide-y divide-gray-100">
    {{-- Flagged Reviews --}}
    @foreach($flaggedReviews as $review)
    <div class="p-4 hover:bg-gray-50 transition-colors">
        <div class="flex items-start justify-between">
            <div class="flex-1">
                <div class="flex items-center space-x-2 mb-1">
                    <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-purple-100 text-purple-800">
                        <i class="fas fa-star mr-1"></i>
                        Review
                    </span>
                    <span class="font-semibold text-gray-800">{{ $review->display_name ?? $review->username }}</span>
                    <span class="text-xs text-gray-500">•</span>
                    <span class="text-xs text-gray-500">{{ \Carbon\Carbon::parse($review->updated_at)->diffForHumans() }}</span>
                </div>
                <p class="text-sm text-gray-600 line-clamp-2 mb-2">{!! \App\Support\CommentText::html($review->content) !!}</p>
                @include('admin.partials.report-reason', [
                    'reason' => $review->report_reason ?? null,
                    'detail' => $review->report_detail ?? null,
                    'compact' => true,
                ])
                <div class="mt-2 flex items-center text-xs text-gray-500">
                    <i class="fas fa-film mr-1"></i>
                    <span>{{ $review->movie_title }}</span>
                </div>
            </div>
            <div class="ml-4">
                <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-orange-100 text-orange-800">
                    <i class="fas fa-flag mr-1"></i>
                    Flagged
                </span>
            </div>
        </div>
        <div class="mt-3 flex items-center space-x-2">
            @php $rowType = 'review'; @endphp
            <form action="{{ route('admin.reviews.delete', $review->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::removeConfirm($rowType) }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::removeConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Hapus"
                  data-confirm-toast="{{ \App\Support\ModerationAction::removeToast($rowType) }}">
                @csrf
                @method('DELETE')
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::removeTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 bg-red-600 hover:bg-red-700 text-white rounded transition-colors">
                    <i class="fas fa-trash-alt mr-1"></i>
                    {{ \App\Support\ModerationAction::removeLabel($rowType) }}
                </button>
            </form>
            <form action="{{ route('admin.reviews.restore', $review->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::dismissConfirm() }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::dismissConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Abaikan"
                  data-confirm-danger="false"
                  data-confirm-toast="{{ \App\Support\ModerationAction::dismissToast($rowType) }}">
                @csrf
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::dismissTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 border border-gray-300 bg-white text-gray-700 hover:bg-gray-50 rounded transition-colors">
                    <i class="fas fa-check mr-1"></i>
                    {{ \App\Support\ModerationAction::dismissLabel() }}
                </button>
            </form>
        </div>
    </div>
    @endforeach
    
    {{-- Flagged Comments --}}
    @foreach($flaggedComments as $comment)
    <div class="p-4 hover:bg-gray-50 transition-colors">
        <div class="flex items-start justify-between">
            <div class="flex-1">
                <div class="flex items-center space-x-2 mb-1">
                    <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-blue-100 text-blue-800">
                        <i class="fas fa-comment mr-1"></i>
                        Comment
                    </span>
                    <span class="font-semibold text-gray-800">{{ $comment->user->username ?? 'Unknown User' }}</span>
                    <span class="text-xs text-gray-500">•</span>
                    <span class="text-xs text-gray-500">{{ $comment->updated_at->diffForHumans() }}</span>
                </div>
                <p class="text-sm text-gray-600 line-clamp-2 mb-2">{!! \App\Support\CommentText::html($comment->content) !!}</p>
                @include('admin.partials.report-reason', [
                    'reason' => $comment->report_reason ?? null,
                    'detail' => $comment->report_detail ?? null,
                    'compact' => true,
                ])
                @if($comment->review && $comment->review->movie)
                <div class="mt-2 flex items-center text-xs text-gray-500">
                    <i class="fas fa-film mr-1"></i>
                    <span>{{ $comment->review->movie->title ?? 'Unknown Movie' }}</span>
                </div>
                @endif
            </div>
            <div class="ml-4">
                <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-orange-100 text-orange-800">
                    <i class="fas fa-flag mr-1"></i>
                    Flagged
                </span>
            </div>
        </div>
        <div class="mt-3 flex items-center space-x-2">
            @php $rowType = 'review_comment'; @endphp
            <form action="{{ route('admin.comments.delete', $comment->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::removeConfirm($rowType) }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::removeConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Hapus"
                  data-confirm-toast="{{ \App\Support\ModerationAction::removeToast($rowType) }}">
                @csrf
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::removeTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 bg-red-600 hover:bg-red-700 text-white rounded transition-colors">
                    <i class="fas fa-trash-alt mr-1"></i>
                    {{ \App\Support\ModerationAction::removeLabel($rowType) }}
                </button>
            </form>
            <form action="{{ route('admin.comments.restore', $comment->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::dismissConfirm() }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::dismissConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Abaikan"
                  data-confirm-danger="false"
                  data-confirm-toast="{{ \App\Support\ModerationAction::dismissToast($rowType) }}">
                @csrf
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::dismissTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 border border-gray-300 bg-white text-gray-700 hover:bg-gray-50 rounded transition-colors">
                    <i class="fas fa-check mr-1"></i>
                    {{ \App\Support\ModerationAction::dismissLabel() }}
                </button>
            </form>
        </div>
    </div>
    @endforeach

    {{-- Flagged List Comments --}}
    @foreach($flaggedListComments as $listComment)
    <div class="p-4 hover:bg-gray-50 transition-colors">
        <div class="flex items-start justify-between">
            <div class="flex-1">
                <div class="flex items-center space-x-2 mb-1">
                    <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-cyan-100 text-cyan-600">
                        <i class="fas fa-list mr-1"></i>
                        Komentar List
                    </span>
                    <span class="font-semibold text-gray-800">{{ $listComment->user->username ?? 'Unknown User' }}</span>
                    <span class="text-xs text-gray-500">•</span>
                    <span class="text-xs text-gray-500">{{ $listComment->updated_at->diffForHumans() }}</span>
                </div>
                <p class="text-sm text-gray-600 line-clamp-2 mb-2">{!! \App\Support\CommentText::html($listComment->content) !!}</p>
                @include('admin.partials.report-reason', [
                    'reason' => $listComment->report_reason ?? null,
                    'detail' => $listComment->report_detail ?? null,
                    'compact' => true,
                ])
                @if($listComment->list)
                <div class="mt-2 flex items-center text-xs text-gray-500">
                    <i class="fas fa-list mr-1"></i>
                    <span>{{ $listComment->list->title }}</span>
                </div>
                @endif
            </div>
            <div class="ml-4">
                <span class="inline-flex items-center px-2 py-1 rounded-full text-xs font-medium bg-orange-100 text-orange-800">
                    <i class="fas fa-flag mr-1"></i>
                    Flagged
                </span>
            </div>
        </div>
        <div class="mt-3 flex items-center space-x-2">
            @php $rowType = 'list_comment'; @endphp
            <form action="{{ route('admin.list-comments.ban', $listComment->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::removeConfirm($rowType) }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::removeConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Hapus"
                  data-confirm-toast="{{ \App\Support\ModerationAction::removeToast($rowType) }}">
                @csrf
                <input type="hidden" name="return" value="{{ \App\Support\ReturnUrl::current() }}">
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::removeTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 bg-red-600 hover:bg-red-700 text-white rounded transition-colors">
                    <i class="fas fa-trash-alt mr-1"></i>
                    {{ \App\Support\ModerationAction::removeLabel($rowType) }}
                </button>
            </form>
            <form action="{{ route('admin.list-comments.restore', $listComment->id) }}" method="POST" class="inline"
                  data-confirm="{{ \App\Support\ModerationAction::dismissConfirm() }}"
                  data-confirm-detail="{{ \App\Support\ModerationAction::dismissConfirmDetail($rowType) }}"
                  data-confirm-text="Ya, Abaikan"
                  data-confirm-danger="false"
                  data-confirm-toast="{{ \App\Support\ModerationAction::dismissToast($rowType) }}">
                @csrf
                <input type="hidden" name="return" value="{{ \App\Support\ReturnUrl::current() }}">
                <button type="submit"
                        title="{{ \App\Support\ModerationAction::dismissTooltip($rowType) }}"
                        class="inline-flex items-center text-xs px-3 py-1 border border-gray-300 bg-white text-gray-700 hover:bg-gray-50 rounded transition-colors">
                    <i class="fas fa-check mr-1"></i>
                    {{ \App\Support\ModerationAction::dismissLabel() }}
                </button>
            </form>
        </div>
    </div>
    @endforeach
</div>
<div class="p-4 border-t border-gray-200 bg-gray-50">
    <a href="{{ route('admin.flagged.index') }}" 
       class="block text-center text-sm font-medium text-blue-600 hover:text-blue-800">
        View all flagged content
        <i class="fas fa-arrow-right ml-1"></i>
    </a>
</div>
@endif

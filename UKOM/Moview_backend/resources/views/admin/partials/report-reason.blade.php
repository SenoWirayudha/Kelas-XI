{{--
    One flagged item's report reason, shared by the bell dropdown and the
    "View all flagged content" page so both read identically.

    Props:
      $reason  report_reason code (may be null on older reports)
      $detail  optional report_detail text
      $count   optional number of reports (only shown when > 1)
      $compact tighter type scale for the bell dropdown
--}}
@php
    $mvReasonLabel = \App\Support\ReportReason::label($reason ?? null);
    $mvReasonDetail = \App\Support\ReportReason::detail($detail ?? null);
    $mvReportCount = (int) ($count ?? 0);
    $mvCompact = (bool) ($compact ?? false);
@endphp
<div class="leading-snug {{ $mvCompact ? 'text-[11px]' : 'text-xs' }}">
    <div class="flex flex-wrap items-center gap-1">
        <i class="fas fa-flag text-red-600 {{ $mvCompact ? 'text-[10px]' : 'text-xs' }}"></i>
        <span class="text-gray-500">Alasan:</span>
        <span class="font-semibold text-red-600">{{ $mvReasonLabel ?? 'Tidak ada alasan' }}</span>
        @if($mvReportCount > 1)
        <span class="text-gray-500">• {{ $mvReportCount }} laporan</span>
        @endif
    </div>
    @if($mvReasonDetail)
    <p class="mt-1 line-clamp-2 text-gray-500 italic" title="{{ $mvReasonDetail }}">“{{ $mvReasonDetail }}”</p>
    @endif
</div>

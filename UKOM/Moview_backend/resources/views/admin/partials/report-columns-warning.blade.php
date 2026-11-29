{{--
    Shown on the moderation pages when the report_reason / report_detail
    columns are still missing (migration not run yet). Without this banner a
    report would silently be stored without its reason and the admin would only
    see "Tidak ada alasan".
--}}
@php
    $mvMissingReportColumns = collect([
        'reviews' => 'Review',
        'review_comments' => 'Komentar review',
        'film_list_comments' => 'Komentar list',
    ])->filter(fn ($label, $table) => !\App\Support\ReportColumns::exist($table))->values();
@endphp

@if($mvMissingReportColumns->isNotEmpty())
<div class="bg-yellow-50 border border-yellow-200 rounded-lg p-4 mb-6">
    <p class="text-sm font-medium text-yellow-800">
        <i class="fas fa-exclamation-triangle mr-2"></i>
        Kolom alasan laporan belum ada untuk: {{ $mvMissingReportColumns->implode(', ') }}.
    </p>
    <p class="mt-1 text-xs text-yellow-700">
        Jalankan <code>php artisan migrate</code>. Sebelum itu laporan tetap masuk, tetapi alasan/detail belum tersimpan
        sehingga ditampilkan sebagai "Tidak ada alasan".
    </p>
</div>
@endif

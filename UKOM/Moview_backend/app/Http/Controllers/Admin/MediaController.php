<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Movie;
use App\Models\MovieMedia;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Storage;

class MediaController extends Controller
{
    public function upload(Request $request, $movieId)
    {
        $request->validate([
            'media_type' => 'required|in:poster,backdrop',
        ]);

        $movie = Movie::findOrFail($movieId);
        $mediaType = $request->input('media_type');

        // One or many files in a single request. `media_files[]` is the bulk
        // input; `media_file` keeps the old single-file form working.
        $files = $request->file('media_files', []);
        if (!is_array($files)) {
            $files = [$files];
        }
        if ($single = $request->file('media_file')) {
            array_unshift($files, $single);
        }
        $files = array_values(array_filter($files));

        if (empty($files)) {
            return response()->json([
                'success' => false,
                'message' => 'Tidak ada file yang dikirim.',
            ], 422);
        }

        // Same rules as the single-file upload: image only, 10 MB max.
        $maxBytes = 10240 * 1024;
        $allowedExtensions = ['jpg', 'jpeg', 'png', 'webp'];

        $uploaded = [];
        $failed = [];

        // Validated per file, so one bad file never cancels the others.
        foreach ($files as $index => $file) {
            $originalName = $file->getClientOriginalName();

            if (!$file->isValid()) {
                $failed[] = [
                    'index' => $index,
                    'name' => $originalName,
                    'error' => 'File gagal diunggah atau rusak.',
                ];
                continue;
            }

            $extension = strtolower($file->getClientOriginalExtension() ?: (string) $file->extension());
            $mime = (string) $file->getMimeType();

            if (!in_array($extension, $allowedExtensions, true) || !str_starts_with($mime, 'image/')) {
                $failed[] = [
                    'index' => $index,
                    'name' => $originalName,
                    'error' => 'Format harus JPG, PNG, atau WEBP.',
                ];
                continue;
            }

            if ($file->getSize() > $maxBytes) {
                $failed[] = [
                    'index' => $index,
                    'name' => $originalName,
                    'error' => 'Ukuran maksimal 10 MB.',
                ];
                continue;
            }

            try {
                $path = $file->store('movies/' . $movieId . '/' . $mediaType, 'public');

                $media = $movie->movieMedia()->create([
                    'media_type' => $mediaType,
                    'media_path' => $path,
                    'is_default' => false,
                ]);

                $uploaded[] = [
                    'index' => $index,
                    'id' => $media->id,
                    'name' => $originalName,
                    'path' => $path,
                    'url' => \App\Support\MediaPath::url($path),
                ];
            } catch (\Throwable $e) {
                $failed[] = [
                    'index' => $index,
                    'name' => $originalName,
                    'error' => 'Gagal menyimpan: ' . $e->getMessage(),
                ];
            }
        }

        $message = count($uploaded) . ' ' . ($mediaType === 'poster' ? 'poster' : 'backdrop') . ' berhasil diunggah';
        if (!empty($failed)) {
            $message .= ', ' . count($failed) . ' gagal';
        }
        $message .= '.';

        return response()->json([
            'success' => !empty($uploaded),
            'message' => $message,
            'uploaded' => $uploaded,
            'failed' => $failed,
        ]);
    }

    public function setDefault(Request $request, $movieId, $mediaId)
    {
        $movie = Movie::findOrFail($movieId);
        $media = MovieMedia::findOrFail($mediaId);

        // Ensure media belongs to this movie
        if ($media->movie_id != $movieId) {
            return response()->json(['success' => false, 'message' => 'Media tidak ditemukan'], 404);
        }

        // Remove default from all media of same type
        $movie->movieMedia()
            ->where('media_type', $media->media_type)
            ->update(['is_default' => false]);

        // Set this as default
        $media->update(['is_default' => true]);

        // Update movie's default_poster_path or default_backdrop_path
        if ($media->media_type === 'poster') {
            $movie->update(['default_poster_path' => $media->media_path]);
        } elseif ($media->media_type === 'backdrop') {
            $movie->update(['default_backdrop_path' => $media->media_path]);
        }

        return response()->json([
            'success' => true,
            'message' => 'Media berhasil diset sebagai default!'
        ]);
    }

    public function delete($movieId, $mediaId)
    {
        $media = MovieMedia::findOrFail($mediaId);

        // Ensure media belongs to this movie
        if ($media->movie_id != $movieId) {
            return response()->json(['success' => false, 'message' => 'Media tidak ditemukan'], 404);
        }

        // Delete file from storage (TMDB media rows hold a remote URL)
        if (!\App\Support\MediaPath::isRemote($media->media_path)
            && Storage::disk('public')->exists($media->media_path)) {
            Storage::disk('public')->delete($media->media_path);
        }

        // Delete record
        $media->delete();

        return response()->json([
            'success' => true,
            'message' => 'Media berhasil dihapus!'
        ]);
    }
}

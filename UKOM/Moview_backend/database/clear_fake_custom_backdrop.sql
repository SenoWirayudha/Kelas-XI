-- ============================================================================
-- Bersihkan backdrop kustom PALSU di user_profiles.backdrop_path
-- ============================================================================
-- Sebelum perbaikan, backdrop turunan dari film favorit #1 ikut ditulis ke
-- kolom backdrop_path saat Save / reorder favorit. Akibatnya kolom itu tidak
-- pernah NULL dan aturan "kustom menang" selalu aktif.
--
-- Setelah perbaikan: backdrop_path HANYA berisi backdrop yang dipilih user
-- lewat fitur ganti backdrop. NULL = ikut film favorit #1.
--
-- Catatan penting: nilai lama TIDAK bisa dibedakan otomatis 100% dari kustom
-- asli. Kueri 2 hanya mengosongkan baris yang nilainya PERSIS sama dengan
-- default backdrop film favorit #1 (pasti hasil turunan). Kustom asli yang
-- kebetulan memakai gambar default film favorit #1 akan ikut terhapus.
-- Kueri 1 mengosongkan satu akun secara sengaja (untuk pengujian).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- Cari user_id akun Anda dulu (ganti 'username_saya'):
-- ---------------------------------------------------------------------------
-- SELECT id, username, email FROM users WHERE username = 'username_saya';

-- ---------------------------------------------------------------------------
-- 1. Untuk AKUN SAYA saja (ganti 3 dengan user_id Anda):
-- ---------------------------------------------------------------------------
UPDATE user_profiles
SET backdrop_path = NULL,
    updated_at    = NOW()
WHERE user_id = 3;

-- ---------------------------------------------------------------------------
-- 2. (Opsional) Semua akun: hapus baris yang terbukti turunan dari top 1.
--    Jalankan blok ini saja bila ingin bersih-bersih global.
-- ---------------------------------------------------------------------------
-- UPDATE user_profiles up
-- SET backdrop_path = NULL,
--     updated_at    = NOW()
-- FROM user_favorite_films f
-- JOIN movie_media m
--       ON m.movie_id   = f.film_id
--      AND m.media_type = 'backdrop'
--      AND m.is_default = 1
-- WHERE f.user_id     = up.user_id
--   AND f.position    = 1
--   AND up.backdrop_path = m.media_path;

-- ---------------------------------------------------------------------------
-- Cek hasilnya (harus kembali ke NULL untuk akun yang dibersihkan):
-- ---------------------------------------------------------------------------
-- SELECT user_id, backdrop_path, backdrop_enabled
-- FROM user_profiles
-- WHERE user_id = 3;

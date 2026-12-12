# Panduan deploy MyDay (Render + Neon)

Hasil akhirnya: MyDay bisa dibuka siapa saja di alamat seperti `https://myday-xxxx.onrender.com`,
setiap orang daftar akun sendiri, dan datanya tersimpan aman di database PostgreSQL.

- **Neon** → tempat database PostgreSQL (paket gratis).
- **Render** → tempat server Java MyDay berjalan (paket gratis).
- Netlify / Vercel **tidak perlu**: server Java sudah sekaligus menampilkan halaman web.

Yang perlu disiapkan: akun GitHub, dan kode MyDay sudah di-push ke GitHub.

> Ketentuan paket gratis bisa berubah. Cek halaman harga Neon dan Render saat mendaftar.

---

## Langkah 1 — Push kode ke GitHub

Di VS Code: isi pesan commit (misalnya `Add accounts and database for deploy`) → **Commit** → **Sync Changes**.
Pastikan file `Dockerfile` dan `render.yaml` ikut ter-push.

## Langkah 2 — Buat database di Neon

1. Buka **neon.tech** → **Sign up** (paling mudah: *Continue with GitHub*).
2. Buat project baru:
   - Nama: `myday`
   - Region: pilih yang paling dekat, misalnya **Singapore** (AWS ap-southeast-1).
3. Di dashboard project, klik **Connect**. Kalau ada pilihan **Connection pooling**, **matikan**.
   Akan muncul *connection string* seperti ini:

   ```
   postgresql://neondb_owner:AbC123xyz@ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require
   ```

4. Pecah menjadi 3 nilai (simpan di catatan, **jangan** ditaruh di kode atau GitHub):

   | Nama              | Isi (dari contoh di atas)                                                                 |
   |-------------------|-------------------------------------------------------------------------------------------|
   | `JDBC_DATABASE_URL` | `jdbc:postgresql://ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` |
   | `DB_USERNAME`       | `neondb_owner`                                                                          |
   | `DB_PASSWORD`       | `AbC123xyz`                                                                             |

   Caranya: ganti awalan `postgresql://` menjadi `jdbc:postgresql://`, lalu **hapus** bagian
   `neondb_owner:AbC123xyz@` dari alamat (username dan password diisi terpisah).

Tabel-tabel (akun, aktivitas, sesi login) **dibuat otomatis** oleh MyDay saat pertama kali jalan.

## Langkah 3 — Jalankan MyDay di Render

1. Buka **render.com** → **Get Started** → daftar dengan GitHub, lalu izinkan Render membaca repository MyDay.
2. Klik **New +** → **Blueprint** → pilih repository MyDay.
   Render membaca file `render.yaml` dan menyiapkan web service bernama `myday` (Docker, paket Free).
3. Render meminta 3 nilai → isi dengan nilai dari Langkah 2:
   `JDBC_DATABASE_URL`, `DB_USERNAME`, `DB_PASSWORD`.
   (`COOKIE_SECURE=true` sudah diisi otomatis.)
4. Klik **Apply** / **Deploy**. Build pertama butuh sekitar 5–10 menit.
   Progresnya bisa dilihat di tab **Logs**. Selesai kalau muncul tulisan `Started MyDayApplication`.
5. Alamat MyDay ada di bagian atas halaman service, misalnya `https://myday-xxxx.onrender.com`.

<details>
<summary>Alternatif tanpa Blueprint (manual)</summary>

**New +** → **Web Service** → pilih repository → *Language/Runtime*: **Docker** → *Instance type*: **Free** →
di **Environment Variables** tambahkan 4 baris: `JDBC_DATABASE_URL`, `DB_USERNAME`, `DB_PASSWORD`,
dan `COOKIE_SECURE` = `true` → **Create Web Service**.
</details>

## Langkah 4 — Coba

1. Buka alamat Render-mu → **Sign up** → isi nama, email, password (minimal 8 karakter).
2. Tambah aktivitas, reload halaman: datanya tetap ada.
3. Coba daftar dengan email lain di browser lain / mode incognito: jadwalnya terpisah.
4. Bagikan alamatnya ke teman-temanmu. 🎉

## Setelah online

- **Update aplikasi:** cukup commit + push ke GitHub. Render otomatis build dan deploy ulang.
- **Server "tidur":** paket gratis Render mematikan server kalau tidak dipakai ±15 menit.
  Pengunjung berikutnya menunggu kira-kira 1 menit sampai server menyala lagi. Login dan data tetap aman
  (tersimpan di Neon).
- **Data di laptop vs online terpisah:** di laptop MyDay memakai database kecil di folder `data`,
  online memakai Neon.
- **Rahasia:** password database hanya disimpan di Render (Environment Variables). Jangan pernah
  menaruhnya di kode atau di GitHub.

## Kalau ada masalah

| Gejala | Kemungkinan penyebab |
|--------|----------------------|
| Build gagal di Render | Lihat tab **Logs**. Pastikan `Dockerfile` ada di folder paling atas repository. |
| Log berisi `Connection refused` / `password authentication failed` | Nilai `JDBC_DATABASE_URL`, `DB_USERNAME` atau `DB_PASSWORD` salah. Alamat harus diawali `jdbc:postgresql://` dan **tanpa** username/password di dalamnya. |
| Bisa daftar tapi langsung keluar lagi | `COOKIE_SECURE` harus `true` dan alamat dibuka dengan `https://`. |
| Halaman lama sekali terbuka | Server sedang bangun dari "tidur" (paket gratis). Tunggu ±1 menit. |

Ubah nilai di Render: buka service → **Environment** → edit → **Save Changes** (Render deploy ulang otomatis).

## Belum ada (ide berikutnya)

- Lupa password / reset lewat email.
- Verifikasi email saat daftar.
- Hapus akun.

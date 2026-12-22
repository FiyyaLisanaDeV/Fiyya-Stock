# Stock Engine — Dividend & Thesis Monitor (v4.3)

**Calm Dividend Cockpit & Midori-Grade Research Terminal** untuk memantau saham dividen dan melakukan riset fundamental pada seluruh **~950 emiten Bursa Efek Indonesia (BEI)** dengan arsitektur **Rust Backend di VPS** + **Aplikasi Android Native (Client-Only, Kotlin & Jetpack Compose)**.

Seluruh perhitungan skor, evaluasi tesis, teknikal **Full EMA & MA (`5, 10, 20, 50, 100, 200`)**, *Event-Sourced Portfolio Ledger*, *Pre-Trade Decision Gate*, *Screener*, dan *Universal Research Lenses* (`brief`, `fundamental`, `valuation`, `growth`, `risk`, `insights`, `news`, `sentiment`) berjalan sepenuhnya di backend Rust. Aplikasi Android bertindak sebagai klien tipis (*thin client*) dengan cache baca offline (Room) dan autentikasi **Username + Password** (Session JWT 30 hari di Android Keystore).

---

## Arsitektur Monorepo

```text
Fiyya-Stock/
├── Cargo.toml                         # Rust Cargo workspace
├── crates/
│   ├── engine-core/                   # Pure Rust: scoring, thesis, EMA/MA, continuity, ledger, guardrails
│   ├── engine-data/                   # SQLite WAL (17 tabel), migrasi, seed, IdxSidecarClient, CSV TC parser
│   └── engine-server/                 # Axum REST API (/api/v1/*), JWT auth, research TTL cache, scheduler (WIB)
├── apps/
│   └── android/                       # Kotlin, Jetpack Compose, Material 3, Retrofit, Room, Keystore
├── deploy/                            # systemd unit, skrip backup SQLite harian, .env.example
└── tests/fixtures/idx/                # Sampel JSON fzn0x/idx v0.8.6 & FIELD_GAP_MATRIX.md
```

---

## Fitur Utama v4.3

1. **Midori-Grade Research Terminal & Universal IDX Search (~950 Emiten)**
   - Cari kode ticker 4 huruf mana pun (`BMRI`, `BBCA`, `ITMG`, `PTBA`, dll.) langsung dari ikon pencarian di aplikasi Android.
   - 5 tab riset bersih (*Brief*, *Fundamental*, *Lenses* (`Valuation`/`Growth`/`Risk`/`Insights`), *Berita & Sentimen*, serta *Tesis & Teknikal*) didukung on-demand oleh sidecar lokal `fzn0x/idx v0.8.6` dengan cache server TTL 15 menit.
   - Menampilkan **Verdict Riset**, **Konsensus Target Analis (Low–Mean–High + % Upside)**, perbandingan **Peer Insights (Good vs Bad)**, serta sentimen berita Kontan/CNBC Indonesia.
2. **Two-Layer Truth (`idx_auto` vs `idx_verified`) & Anti-Halusinasi**
   - Data otomatis dari sidecar `fzn0x/idx` (`idx_auto`) tidak pernah menimpa data terverifikasi laporan resmi BEI (`idx_verified`).
   - Nilai `null` dipertahankan sebagai `None`/`null` (`n/a` di UI, tidak pernah diubah menjadi `0` atau menghasilkan `NaN`).
3. **Screener Multi-Sektor (2 Preset Resmi)**
   - **`BLUECHIP_FORTRESS` (Bluechip Fundamental Solid):** kas solid (`FCF > 0`, `OCF/NI >= 0.8`), rutin dividen (`streak >= 3` tahun, `Div Yield >= 5%`), utang minimal (Non-Bank `DER <= 0.5x`; Bank `NPL < 1.5%` & `CAR >= 18%`), valuasi & profitabilitas superior (`PER <= 12`, `PBV <= 2.5`, `ROE >= 15%`), multi-sektor + toggle *Isi Celah Sektor*.
   - **`2027_DIVIDEND_AFFORDABLE`:** `PER < 10`, `Div Yield >= 6%`, `ROE >= 15%`, harga `<= Rp5.000/lembar`.
4. **Monitoring Kalender Dividen (`GET /api/v1/calendar`)**
   - Menampilkan *countdown* `H-X` ke `Cum Date` / `Ex Date`, `DPS (Rp/saham)`, serta **estimasi dividen diterima (Rp)** otomatis berdasarkan jumlah lot aktif di *Event-Sourced Ledger*.
5. **Full EMA & MA Technical Timing Engine (`5, 10, 20, 50, 100, 200`)**
   - *Sample Guard* ketat: jika histori harga `< N` bar, mengembalikan `null` (*Insufficient Bars*).
   - Indikator teknikal hanya untuk *entry timing* dan tidak pernah mengubah status fundamental tesis (`ON_THESIS / WATCH / BROKEN`).
6. **Event-Sourced Ledger & Pre-Trade Decision Gate**
   - Posisi lot, *weighted average price* (termasuk fee), bobot, *cash buffer*, dan *Yield on Cost (YoC)* dihitung ulang dari `trade_journal` + `cash_ledger`.
   - Dukungan **Atur Portofolio Awal** (`POST /api/v1/portfolio/reset-initial`), catat kas RDN (`DEPOSIT`/`WITHDRAW`/`DIVIDEND`), dan transaksi Beli/Jual idempoten via `client_request_id` (UUID).

---

## Endpoint REST API (`/api/v1/*`)

Seluruh endpoint terlindungi mewajibkan header `Authorization: Bearer <JWT_OR_API_TOKEN>` (tanpa token dibalas `401 Unauthorized`).

| Endpoint | Fungsi |
| :--- | :--- |
| `GET /api/v1/ping` | Cek konektivitas server publik sebelum login (tanpa token) |
| `POST /api/v1/auth/login` | Login **Username + Password** → terbitkan Session JWT 30 hari |
| `GET /api/v1/auth/me` | Info identitas sesi aktif (`password_jwt` atau `static_bearer`) |
| `GET /api/v1/health` | Status SQLite WAL (17 tabel), biner `idx`, mode `LIVE/STALE/MOCK`, log sync terakhir |
| `GET /api/v1/overview` | KPI portofolio, Strip Makro 10Y, jadwal dividen terdekat, kartu tesis, dan *Action Queue* |
| `GET /api/v1/research/:ticker/:lens` | **Universal IDX Research** (`brief`, `fundamental`, `valuation`, `growth`, `risk`, `insights`, `news`, `sentiment`) + cache TTL 15 menit |
| `GET /api/v1/emitens` | Daftar & pencarian emiten lokal |
| `GET /api/v1/emitens/:ticker` | Detail lokal lengkap (Tesis, Keuangan, Kontinuitas, Seasonality, Full EMA/MA) |
| `PUT /api/v1/emitens/:ticker/rules` | Ubah aturan tesis & rentang bobot (`0 < target <= max <= 100`) |
| `POST /api/v1/verified` | Simpan/timpa data terverifikasi resmi IDX (`idx_verified`) |
| `GET /api/v1/screener` | Filter multi-sektor (`BLUECHIP_FORTRESS` / `2027_DIVIDEND_AFFORDABLE` / `sector_gap_only`) |
| `POST /api/v1/watchlist` | Tambah emiten ke Watchlist |
| `POST /api/v1/allocation/simulate` | Simulator setoran baru (*Inflow Rebalancer*) & rekomendasi lot bulat |
| `POST /api/v1/ledger/trades/evaluate` | Evaluasi *Pre-Trade Decision Gate* tanpa menyimpan |
| `POST /api/v1/ledger/trades` | Catat transaksi idempoten ke ledger |
| `POST /api/v1/ledger/cash` | Catat setoran, penarikan, atau penerimaan dividen kas RDN |
| `POST /api/v1/ledger/reconcile` | Catat `ADJUSTMENT` rekonsiliasi saldo RDN |
| `POST /api/v1/portfolio/reset-initial` | Atur saldo RDN & posisi saham awal portofolio Anda |
| `POST /api/v1/ledger/import/preview` & `/confirm` | Pratinjau & konfirmasi impor CSV Trade Confirmation |
| `POST /api/v1/macro/update` | *Quick Macro Update* (`ID10Y`, `UST 10Y`, `CDS 5Y/10Y`, `BI-Rate`, `USD/IDR`) |
| `GET /api/v1/calendar` & `PATCH /api/v1/events/:id` | Monitoring Kalender Dividen & jadwal korporasi |
| `GET /api/v1/audit/scores` | Audit skor perilaku Beli vs Jual (baseline 2026: `78` vs `51`) |
| `POST /api/v1/drawdown-tags` | Label Indigo *Non-Fundamental Drawdown* |
| `POST /api/v1/sync/run` & `GET /api/v1/sync/jobs/:id` | Sinkronisasi manual bertahap (`202 Accepted`) & progres job |
| `GET /api/v1/export` | Ekspor backup lengkap JSON |

---

## Pengembangan & Pengujian Lokal

### Backend Rust
```bash
cargo test --workspace
cargo clippy --workspace --all-targets -- -D warnings
cargo build --release -p engine-server
```

### Deploy di VPS Linux
1. Salin `target/release/engine-server`, `deploy/stock-engine.service`, `deploy/backup-sqlite.sh`, dan `tests/fixtures/idx` ke `/opt/stock-engine`.
2. Buat `/opt/stock-engine/.env` dari [`deploy/.env.example`](deploy/.env.example) dengan `AUTH_USERNAME`, `AUTH_PASSWORD`, `JWT_SECRET`, dan `API_TOKEN`.
3. Aktifkan layanan `systemd`:
   ```bash
   sudo systemctl daemon-reload
   sudo systemctl enable --now stock-engine
   ```

### Aplikasi Android (`apps/android`)
```bash
cd apps/android
gradle --no-daemon testDebugUnitTest assembleDebug
```
APK hasil build tersedia otomatis di halaman **GitHub Releases** (melalui GitHub Actions workflow `.github/workflows/build-android-apk.yml`).
Setelah terpasang di HP Android, masuk menggunakan **Username & Password** VPS Anda (URL server default sudah diarahkan ke VPS aktif dan dapat diubah di pengaturan login).

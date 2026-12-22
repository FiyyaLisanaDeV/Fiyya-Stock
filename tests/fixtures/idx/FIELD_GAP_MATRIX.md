# Field Gap Matrix — `fzn0x/idx v0.8.6` vs ERD v4.0

**Tanggal Probe:** 22 Desember 2026  
**Target VPS:** `43.173.32.238` (`Ubuntu 24.04.4 LTS x86_64`)  
**Biner:** `/usr/local/bin/idx` (`v0.8.6`)

## 1. Hasil Probe Subcommand dari VPS

| Perintah | Exit Code | Provider Aktif | Catatan |
| :--- | :---: | :--- | :--- |
| `idx -q -o json stocks quote BMRI` | `0` | `msn` | Sukses (`schema: idx.quotes.v1`, 1009 bytes) |
| `idx -q -o json stocks fundamental BMRI` | `0` | `msn` | Sukses (`schema: idx.fundamentals.v1`, 2407 bytes) |
| `idx -q -o json stocks quote ADRO` | `0` | `msn` | Sukses (`schema: idx.quotes.v1`, 1015 bytes) |
| `idx -q -o json stocks fundamental ADRO` | `0` | `msn` | Sukses (`schema: idx.fundamentals.v1`, 2438 bytes) |
| `idx -q -o json stocks history BMRI` | `3` | `yahoo` | HTTP 429 dari IP VPS → pakai backoff, fallback cache + flag `stale` |
| `idx -q -o json stocks financials BMRI` | `3` | `yahoo` | HTTP 429 dari IP VPS (`--provider msn` exit `6` unsupported) → pakai `idx_verified` / cache |
| `idx -q -o json stocks dividends BMRI` | `3` | `yahoo` | HTTP 429 dari IP VPS → `ex_dividend_date` & `yield_pct` tetap tersedia di `stocks fundamental` |
| `idx -q -o json stocks actions BMRI` | `3` | `ipot` | HTTP 502 sementara → fallback cache + input/seed kalender |

## 2. Pemetaan Field ERD (`financial_history` & `daily_ohlcv`)

| Field ERD | Tersedia di `idx_auto`? | Sumber Path (`idx.fundamentals.v1` / `idx.quotes.v1`) | Aturan Null Safety & Two-Layer Truth |
| :--- | :---: | :--- | :--- |
| `price` / `close` | Ya | `quote.data[0].price` / `fundamental.data.price` | Diperbarui otomatis (`idx_auto`) |
| `open`, `high`, `low`, `volume` | Ya | `quote.data[0].{open, day_high, day_low, volume}` | Disimpan ke `daily_ohlcv` (upsert harian) |
| `per` | Ya | `fundamental.data.valuation.pe_trailing` | `Option<f64>`, tidak pernah `null -> 0` |
| `pbv` | Ya | `fundamental.data.valuation.price_to_book` | `Option<f64>` |
| `roe` | Ya | `fundamental.data.profitability.roe_pct` | `Option<f64>` (%) |
| `der` | Ya | `fundamental.data.health.debt_to_equity` | `Option<f64>` (rasio) |
| `div_yield` | Ya | `fundamental.data.dividend.yield_pct` | `Option<f64>` (%) |
| `payout_ratio` | Ya | `fundamental.data.dividend.payout_ratio_pct` | `Option<f64>` (%) |
| `net_income_yoy_pct` | Ya | `fundamental.data.growth.earnings_growth_pct` | `Option<f64>` (%) |
| `ex_dividend_date` | Ya | `fundamental.data.dividend.ex_dividend_date` | Dipakai memperkaya `review_events` (`DIVIDEND`) |
| `npl` | **Tidak (`null`)** | — | **Wajib `None` di `idx_auto`**, isi via `POST /api/v1/verified` (`idx_verified`) |
| `car` | **Tidak (`null`)** | — | **Wajib `None` di `idx_auto`**, isi via `idx_verified` |
| `nim` | **Tidak (`null`)** | — | **Wajib `None` di `idx_auto`**, isi via `idx_verified` |
| `core_net_income` | **Tidak (`null`)** | — | **Wajib `None` di `idx_auto`**, isi via `idx_verified` |
| `ocf`, `fcf` | **Tidak (`null`)** | — (hanya saat Yahoo `financials` lolos) | **Wajib `None` di `idx_auto`**, isi via `idx_verified` |
| `dps` (Rp/saham) | Parsial | Estimasi hanya jika diverifikasi atau dari `stocks dividends` | Prioritaskan `idx_verified` / `review_events` resmi |

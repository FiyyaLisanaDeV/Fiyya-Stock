PRAGMA foreign_keys = ON;
PRAGMA journal_mode = WAL;
PRAGMA busy_timeout = 5000;

-- 1. emitens
CREATE TABLE IF NOT EXISTS emitens (
    ticker TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    sector TEXT NOT NULL,
    macro_cluster_2027 TEXT NOT NULL,
    is_bank INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'SCREENER',
    created_at TEXT NOT NULL
);

-- 2. thesis_rules
CREATE TABLE IF NOT EXISTS thesis_rules (
    ticker TEXT PRIMARY KEY REFERENCES emitens(ticker) ON DELETE CASCADE,
    thesis_summary TEXT NOT NULL,
    buy_rules_json TEXT NOT NULL,
    review_rules_json TEXT NOT NULL,
    target_weight_pct REAL NOT NULL,
    max_weight_pct REAL NOT NULL,
    updated_at TEXT NOT NULL
);

-- 3. financial_history (Two-Layer Truth: idx_auto vs idx_verified)
CREATE TABLE IF NOT EXISTS financial_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    period TEXT NOT NULL,
    period_type TEXT NOT NULL,
    period_end_date TEXT NOT NULL,
    source TEXT NOT NULL CHECK (source IN ('idx_auto', 'idx_verified')),
    revenue REAL,
    net_income REAL,
    core_net_income REAL,
    net_income_yoy_pct REAL,
    roe REAL,
    ocf REAL,
    fcf REAL,
    dps REAL,
    payout_ratio REAL,
    per REAL,
    pbv REAL,
    div_yield REAL,
    npl REAL,
    car REAL,
    nim REAL,
    der REAL,
    buy_score INTEGER,
    thesis_status TEXT,
    captured_at TEXT NOT NULL,
    UNIQUE(ticker, period, source)
);

-- 4. continuity_metrics
CREATE TABLE IF NOT EXISTS continuity_metrics (
    ticker TEXT PRIMARY KEY REFERENCES emitens(ticker) ON DELETE CASCADE,
    profit_streak_years INTEGER NOT NULL DEFAULT 0,
    div_streak_years INTEGER NOT NULL DEFAULT 0,
    eps_cagr_5y REAL,
    roe_std_5y REAL,
    ocf_to_ni_avg_3y REAL,
    continuity_score INTEGER NOT NULL DEFAULT 0,
    computed_at TEXT NOT NULL
);

-- 5. seasonality_stats
CREATE TABLE IF NOT EXISTS seasonality_stats (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    dimension TEXT NOT NULL,
    period_index INTEGER NOT NULL,
    avg_value REAL NOT NULL,
    win_rate REAL NOT NULL,
    sample_years INTEGER NOT NULL,
    computed_at TEXT NOT NULL,
    UNIQUE(ticker, dimension, period_index)
);

-- 6. daily_ohlcv
CREATE TABLE IF NOT EXISTS daily_ohlcv (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    trade_date TEXT NOT NULL,
    open REAL NOT NULL,
    high REAL NOT NULL,
    low REAL NOT NULL,
    close REAL NOT NULL,
    volume INTEGER NOT NULL,
    UNIQUE(ticker, trade_date)
);

-- 7. technical_indicators (Full EMA & MA 5-200)
CREATE TABLE IF NOT EXISTS technical_indicators (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    calc_date TEXT NOT NULL,
    close_price REAL NOT NULL,
    ma5 REAL,
    ma10 REAL,
    ma20 REAL,
    ma50 REAL,
    ma100 REAL,
    ma200 REAL,
    ema5 REAL,
    ema10 REAL,
    ema20 REAL,
    ema50 REAL,
    ema100 REAL,
    ema200 REAL,
    trend_regime TEXT NOT NULL,
    cross_signal TEXT NOT NULL,
    dist_ma200_pct REAL,
    dist_ema50_pct REAL,
    computed_at TEXT NOT NULL,
    UNIQUE(ticker, calc_date)
);

-- 8. emiten_commodity_map
CREATE TABLE IF NOT EXISTS emiten_commodity_map (
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    commodity_symbol TEXT NOT NULL,
    impact_type TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    PRIMARY KEY(ticker, commodity_symbol)
);

-- 9. commodity_prices
CREATE TABLE IF NOT EXISTS commodity_prices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    symbol TEXT NOT NULL,
    price_date TEXT NOT NULL,
    price REAL NOT NULL,
    unit TEXT NOT NULL,
    source TEXT NOT NULL,
    UNIQUE(symbol, price_date)
);

-- 10. trade_journal (Event-Sourced Portfolio Ledger)
CREATE TABLE IF NOT EXISTS trade_journal (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    action TEXT NOT NULL CHECK (action IN ('BUY', 'SELL')),
    trade_date TEXT NOT NULL,
    price REAL NOT NULL,
    lots INTEGER NOT NULL,
    fee_idr REAL NOT NULL,
    thesis_status_at_trade TEXT NOT NULL,
    decision_score INTEGER NOT NULL,
    reason_category TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    override_warning INTEGER NOT NULL DEFAULT 0,
    client_request_id TEXT UNIQUE,
    created_at TEXT NOT NULL
);

-- 11. cash_ledger
CREATE TABLE IF NOT EXISTS cash_ledger (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    entry_date TEXT NOT NULL,
    entry_type TEXT NOT NULL,
    amount_idr REAL NOT NULL,
    ticker TEXT REFERENCES emitens(ticker) ON DELETE SET NULL,
    notes TEXT NOT NULL DEFAULT '',
    created_at TEXT NOT NULL
);

-- 12. review_events (Dividend Calendar, Earnings, RUPS, Macro/MSCI)
CREATE TABLE IF NOT EXISTS review_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT REFERENCES emitens(ticker) ON DELETE SET NULL,
    event_type TEXT NOT NULL,
    event_date TEXT NOT NULL,
    title TEXT NOT NULL,
    is_completed INTEGER NOT NULL DEFAULT 0
);

-- 13. macro_benchmarks
CREATE TABLE IF NOT EXISTS macro_benchmarks (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    record_date TEXT NOT NULL UNIQUE,
    ust_10y REAL,
    ust_2y REAL,
    cds_5y REAL,
    cds_10y REAL,
    id_10y REAL,
    bi_rate REAL,
    fed_rate REAL,
    usdidr REAL,
    source TEXT NOT NULL,
    is_stale INTEGER NOT NULL DEFAULT 0,
    captured_at TEXT NOT NULL
);

-- 14. macro_issues
CREATE TABLE IF NOT EXISTS macro_issues (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    title TEXT NOT NULL,
    category TEXT NOT NULL,
    severity TEXT NOT NULL,
    affected_sectors_json TEXT NOT NULL,
    impact_direction TEXT NOT NULL,
    status TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    updated_at TEXT NOT NULL
);

-- 15. portfolio_settings (Singleton)
CREATE TABLE IF NOT EXISTS portfolio_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    cash_buffer_target_pct REAL NOT NULL,
    max_price_affordable REAL NOT NULL,
    max_single_stock_pct REAL NOT NULL,
    max_sector_pct REAL NOT NULL,
    usdidr_apbn_2027 REAL NOT NULL,
    msci_deadline TEXT NOT NULL
);

-- 16. sync_log
CREATE TABLE IF NOT EXISTS sync_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    job_id TEXT NOT NULL,
    tier TEXT NOT NULL,
    ticker TEXT,
    status TEXT NOT NULL,
    exit_code INTEGER,
    message TEXT NOT NULL DEFAULT '',
    started_at TEXT NOT NULL,
    finished_at TEXT
);

-- 17. drawdown_tags
CREATE TABLE IF NOT EXISTS drawdown_tags (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ticker TEXT NOT NULL REFERENCES emitens(ticker) ON DELETE CASCADE,
    tagged_date TEXT NOT NULL,
    drop_pct REAL NOT NULL,
    note TEXT NOT NULL DEFAULT '',
    is_active INTEGER NOT NULL DEFAULT 1
);

-- Performance indexes (ERD v4.0 Section 3)
CREATE INDEX IF NOT EXISTS idx_fin_ticker_period ON financial_history(ticker, period_end_date DESC);
CREATE INDEX IF NOT EXISTS idx_ohlcv_ticker_date ON daily_ohlcv(ticker, trade_date DESC);
CREATE INDEX IF NOT EXISTS idx_tech_ticker_date ON technical_indicators(ticker, calc_date DESC);
CREATE INDEX IF NOT EXISTS idx_trade_ticker_date ON trade_journal(ticker, trade_date DESC);
CREATE INDEX IF NOT EXISTS idx_cash_date ON cash_ledger(entry_date DESC);
CREATE INDEX IF NOT EXISTS idx_commodity_sym_date ON commodity_prices(symbol, price_date DESC);
CREATE INDEX IF NOT EXISTS idx_sync_job ON sync_log(job_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_drawdown_ticker ON drawdown_tags(ticker, tagged_date DESC);
CREATE INDEX IF NOT EXISTS idx_events_date ON review_events(event_date ASC);

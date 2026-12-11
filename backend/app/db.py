"""Lightweight SQLite persistence for Pause.

Stores ONLY privacy-safe records:
  1. `phone_reports`: community-reported scam numbers (normalized, e.g. +77085551234).
  2. `feedback`: PII-redacted user mistake reports for retraining KazScam.
  3. `analysis_logs`: anonymized aggregate telemetry (NEVER raw text/audio/images)
     so /v1/stats can display live cascade efficiency and latency.
"""
import sqlite3
from datetime import datetime, timezone
from pathlib import Path

from app.config import settings


def _conn() -> sqlite3.Connection:
    path = Path(settings.db_path)
    path.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(path)
    con.row_factory = sqlite3.Row
    return con


def init_db() -> None:
    with _conn() as con:
        con.executescript(
            """
            CREATE TABLE IF NOT EXISTS phone_reports (
                phone TEXT PRIMARY KEY,
                scam_type TEXT NOT NULL,
                reports INTEGER NOT NULL DEFAULT 1,
                last_note TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS feedback (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp TEXT NOT NULL,
                redacted_input TEXT NOT NULL,
                predicted_risk TEXT NOT NULL,
                user_says_is_scam INTEGER NOT NULL,
                note TEXT NOT NULL DEFAULT ''
            );

            CREATE TABLE IF NOT EXISTS analysis_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp TEXT NOT NULL,
                kind TEXT NOT NULL,
                risk TEXT NOT NULL,
                tier_used INTEGER NOT NULL,
                scam_type TEXT NOT NULL,
                latency_ms REAL NOT NULL
            );

            CREATE TABLE IF NOT EXISTS verdict_cache (
                cache_key TEXT PRIMARY KEY,
                verdict_json TEXT NOT NULL,
                hits INTEGER NOT NULL DEFAULT 0,
                updated_ts REAL NOT NULL
            );
            """
        )
        # Seed a few clearly labeled synthetic demo numbers used in our dataset/tests
        now = datetime.now(timezone.utc).isoformat(timespec="seconds")
        demo_seeds = [
            ("+77085551234", "fake_bank_security", 5, "Demo seed: reported fake Kaspi security line"),
            ("+77470001122", "operator_sim", 3, "Demo seed: reported fake SIM renewal line"),
        ]
        for phone, stype, count, note in demo_seeds:
            con.execute(
                """
                INSERT OR IGNORE INTO phone_reports (phone, scam_type, reports, last_note, updated_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                (phone, stype, count, note, now),
            )


def get_phone_report(normalized_phone: str) -> dict | None:
    with _conn() as con:
        row = con.execute(
            "SELECT phone, scam_type, reports, last_note, updated_at FROM phone_reports WHERE phone = ?",
            (normalized_phone,),
        ).fetchone()
        return dict(row) if row else None


def upsert_phone_report(normalized_phone: str, scam_type: str, note: str) -> dict:
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    with _conn() as con:
        con.execute(
            """
            INSERT INTO phone_reports (phone, scam_type, reports, last_note, updated_at)
            VALUES (?, ?, 1, ?, ?)
            ON CONFLICT(phone) DO UPDATE SET
                reports = reports + 1,
                scam_type = excluded.scam_type,
                last_note = CASE WHEN excluded.last_note != '' THEN excluded.last_note ELSE last_note END,
                updated_at = excluded.updated_at
            """,
            (normalized_phone, scam_type, note, now),
        )
        row = con.execute(
            "SELECT phone, scam_type, reports, last_note, updated_at FROM phone_reports WHERE phone = ?",
            (normalized_phone,),
        ).fetchone()
        return dict(row)


def save_feedback(redacted_input: str, predicted_risk: str, user_says_is_scam: bool, note: str) -> int:
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    with _conn() as con:
        cur = con.execute(
            """
            INSERT INTO feedback (timestamp, redacted_input, predicted_risk, user_says_is_scam, note)
            VALUES (?, ?, ?, ?, ?)
            """,
            (now, redacted_input, predicted_risk, 1 if user_says_is_scam else 0, note),
        )
        return int(cur.lastrowid)


def log_analysis(kind: str, risk: str, tier_used: int, scam_type: str, latency_ms: float) -> None:
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    try:
        with _conn() as con:
            con.execute(
                """
                INSERT INTO analysis_logs (timestamp, kind, risk, tier_used, scam_type, latency_ms)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (now, kind, risk, tier_used, scam_type, round(latency_ms, 2)),
            )
    except Exception:
        # Telemetry must never break an actual user protection request
        pass


def get_cached_verdict(cache_key: str, max_age_seconds: int = 86400) -> dict | None:
    import time

    try:
        with _conn() as con:
            row = con.execute(
                "SELECT cache_key, verdict_json, hits, updated_ts FROM verdict_cache WHERE cache_key = ?",
                (cache_key,),
            ).fetchone()
            if not row:
                return None
            if time.time() - float(row["updated_ts"]) > max_age_seconds:
                con.execute("DELETE FROM verdict_cache WHERE cache_key = ?", (cache_key,))
                return None
            con.execute("UPDATE verdict_cache SET hits = hits + 1 WHERE cache_key = ?", (cache_key,))
            return dict(row)
    except Exception:
        return None


def put_cached_verdict(cache_key: str, verdict_json: str) -> None:
    import time

    try:
        with _conn() as con:
            con.execute(
                """
                INSERT INTO verdict_cache (cache_key, verdict_json, hits, updated_ts)
                VALUES (?, ?, 0, ?)
                ON CONFLICT(cache_key) DO UPDATE SET
                    verdict_json = excluded.verdict_json,
                    updated_ts = excluded.updated_ts
                """,
                (cache_key, verdict_json, time.time()),
            )
    except Exception:
        pass


def count_cached_verdicts() -> int:
    try:
        with _conn() as con:
            return int(con.execute("SELECT COUNT(*) FROM verdict_cache").fetchone()[0])
    except Exception:
        return 0


def get_stats() -> dict:
    with _conn() as con:
        total = con.execute("SELECT COUNT(*) FROM analysis_logs").fetchone()[0]
        by_risk = dict(con.execute("SELECT risk, COUNT(*) FROM analysis_logs GROUP BY risk").fetchall())
        by_tier = {
            f"tier_{t}": c
            for t, c in con.execute("SELECT tier_used, COUNT(*) FROM analysis_logs GROUP BY tier_used").fetchall()
        }
        by_kind = dict(con.execute("SELECT kind, COUNT(*) FROM analysis_logs GROUP BY kind").fetchall())
        avg_ms = con.execute("SELECT AVG(latency_ms) FROM analysis_logs").fetchone()[0]
        local_count = con.execute("SELECT COUNT(*) FROM analysis_logs WHERE tier_used < 3").fetchone()[0]
        phone_count = con.execute("SELECT COUNT(*) FROM phone_reports").fetchone()[0]
        feedback_count = con.execute("SELECT COUNT(*) FROM feedback").fetchone()[0]

    return {
        "total_checks": total,
        "resolved_locally_pct": round((local_count / total) * 100, 1) if total else 0.0,
        "avg_latency_ms": round(float(avg_ms), 1) if avg_ms is not None else 0.0,
        "by_risk": by_risk,
        "by_tier": by_tier,
        "by_kind": by_kind,
        "reported_phone_numbers": phone_count,
        "feedback_entries": feedback_count,
    }

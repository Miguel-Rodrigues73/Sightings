import logging
import time
from collections.abc import Iterator
from datetime import datetime, timezone

from sqlalchemy import Engine, inspect, text
from sqlalchemy.exc import OperationalError
from sqlmodel import Session, SQLModel, create_engine

from common.config import DATABASE_URL

log = logging.getLogger(__name__)

_connect_args = {"check_same_thread": False} if DATABASE_URL.startswith("sqlite") else {}
engine = create_engine(DATABASE_URL, connect_args=_connect_args, pool_pre_ping=True)


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def as_utc(value: datetime) -> datetime:
    """Databases hand back naive timestamps; everything we store is UTC, so say so in the API."""
    return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)


def init_db(retries: int = 30) -> None:
    """Create tables, waiting for the database container if it is still starting."""
    for attempt in range(1, retries + 1):
        try:
            SQLModel.metadata.create_all(engine)
            add_missing_optional_columns(engine)
            return
        except OperationalError:
            log.warning("Database not ready (attempt %s/%s), retrying in 1s", attempt, retries)
            time.sleep(1)
    raise RuntimeError("Database unavailable")


def add_missing_optional_columns(target: Engine) -> list[str]:
    """Lightweight schema migration. create_all() makes missing tables but never changes existing
    ones, so a new optional (nullable) field would be missing from a database created before it.
    This adds such columns; existing rows get NULL. Anything else (renames, new required
    fields) still needs a real migration. Returns what it added, e.g. ["sightings.audio_path"]."""
    inspector = inspect(target)
    quote = target.dialect.identifier_preparer.quote
    added = []
    with target.begin() as conn:
        for table in SQLModel.metadata.sorted_tables:
            if not inspector.has_table(table.name):
                continue
            existing = {c["name"] for c in inspector.get_columns(table.name)}
            for column in table.columns:
                if column.name in existing or not column.nullable or column.primary_key:
                    continue
                column_type = column.type.compile(dialect=target.dialect)
                conn.execute(text(f"ALTER TABLE {quote(table.name)} ADD COLUMN {quote(column.name)} {column_type}"))
                added.append(f"{table.name}.{column.name}")
    for name in added:
        log.info("Added column %s", name)
    return added


def get_session() -> Iterator[Session]:
    with Session(engine) as session:
        yield session


def database_is_up() -> bool:
    try:
        with engine.connect() as conn:
            conn.execute(text("SELECT 1"))
        return True
    except Exception:  # noqa: BLE001 - health check must never raise
        return False

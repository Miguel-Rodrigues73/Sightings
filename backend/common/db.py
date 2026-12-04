import logging
import time
from collections.abc import Iterator
from datetime import datetime, timezone

from sqlalchemy import text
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
            return
        except OperationalError:
            log.warning("Database not ready (attempt %s/%s), retrying in 1s", attempt, retries)
            time.sleep(1)
    raise RuntimeError("Database unavailable")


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

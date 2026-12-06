from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class Sighting(SQLModel, table=True):
    __tablename__ = "sightings"

    id: int | None = Field(default=None, primary_key=True)
    author_id: int = Field(index=True)
    # Copied from the JWT at creation so listing never needs a call to users-service.
    author_username: str = Field(max_length=30)
    title: str = Field(max_length=80)
    description: str = Field(default="", max_length=1000)
    category: str = Field(index=True, max_length=20)
    source: str = Field(max_length=10)  # LIVE | IMPORTED
    photo_path: str
    thumb_path: str
    # Optional sound recorded with the phone's microphone (e.g. a bird song), stored as-is.
    audio_path: str | None = None

    # Sensor metadata captured on the device (null for imports or missing hardware).
    latitude: float | None = None
    longitude: float | None = None
    heading_deg: float | None = None
    light_lux: float | None = None
    pressure_hpa: float | None = None

    taken_at: datetime = Field(default_factory=utcnow)
    created_at: datetime = Field(default_factory=utcnow, index=True)

    # Metrics. view_count is owned here; the others are copies pushed by engagement-service.
    view_count: int = 0
    comment_count: int = 0
    like_count: int = 0
    rating_count: int = 0
    rating_sum: int = 0

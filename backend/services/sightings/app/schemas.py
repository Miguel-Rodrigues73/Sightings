from datetime import datetime
from enum import Enum

from pydantic import BaseModel, Field


class Source(str, Enum):
    LIVE = "LIVE"
    IMPORTED = "IMPORTED"


class SortOrder(str, Enum):
    RECENT = "recent"
    POPULAR = "popular"
    RATING = "rating"
    VIEWS = "views"
    INTERACTIONS = "interactions"
    NEARBY = "nearby"  # needs lat & lng; only sightings with a location


class CategoryOut(BaseModel):
    code: str
    label: str


class SightingOut(BaseModel):
    id: int
    author_id: int
    author_username: str
    title: str
    description: str
    category: str
    source: Source
    photo_url: str  # relative to the gateway, e.g. /media/abc.jpg
    thumb_url: str
    audio_url: str | None = None  # a recorded sound, if any
    latitude: float | None
    longitude: float | None
    heading_deg: float | None
    light_lux: float | None
    pressure_hpa: float | None
    taken_at: datetime
    created_at: datetime
    view_count: int
    comment_count: int
    like_count: int
    rating_count: int
    rating_avg: float
    popularity: int


class SightingPage(BaseModel):
    items: list[SightingOut]
    page: int
    has_more: bool


class SightingArea(BaseModel):
    """The sightings inside a map area, most popular first."""

    items: list[SightingOut]
    truncated: bool  # there are more here than were sent: zooming in shows the rest


class FeedOut(SightingPage):
    personalized: bool  # False when we fell back to the popular feed


class CountersIn(BaseModel):
    comment_count: int = Field(ge=0)
    like_count: int = Field(ge=0)
    rating_count: int = Field(ge=0)
    rating_sum: int = Field(ge=0)


class SightingRef(BaseModel):
    id: int
    author_id: int
    title: str

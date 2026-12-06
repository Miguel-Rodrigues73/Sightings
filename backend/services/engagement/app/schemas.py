from datetime import datetime

from pydantic import BaseModel, Field


class CommentIn(BaseModel):
    text: str = Field(min_length=1, max_length=500)


class CommentOut(BaseModel):
    id: int
    sighting_id: int
    author_id: int
    author_username: str
    text: str
    created_at: datetime


class RatingIn(BaseModel):
    stars: int = Field(ge=0, le=5, description="0 to 5 stars")


class EngagementOut(BaseModel):
    sighting_id: int
    comment_count: int
    like_count: int
    rating_count: int
    rating_avg: float
    my_rating: int | None = None    # None for visitors or if you haven't rated
    liked_by_me: bool | None = None  # None for visitors


class HistogramOut(BaseModel):
    histogram: list[int]  # index = number of stars (0..5)
    total: int


class GivenOut(BaseModel):
    """What one user gave others: their engagement history for the dashboard."""

    likes: int
    ratings: int
    comments: int

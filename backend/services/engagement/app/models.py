from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class Comment(SQLModel, table=True):
    __tablename__ = "comments"

    id: int | None = Field(default=None, primary_key=True)
    sighting_id: int = Field(index=True)
    author_id: int = Field(index=True)
    author_username: str = Field(max_length=30)
    text: str = Field(max_length=500)
    created_at: datetime = Field(default_factory=utcnow)


class Rating(SQLModel, table=True):
    """One rating per user per sighting; rating again replaces the old value."""

    __tablename__ = "ratings"

    sighting_id: int = Field(primary_key=True)
    user_id: int = Field(primary_key=True)
    stars: int = Field(ge=0, le=5)
    updated_at: datetime = Field(default_factory=utcnow)


class Like(SQLModel, table=True):
    __tablename__ = "likes"

    sighting_id: int = Field(primary_key=True)
    user_id: int = Field(primary_key=True)
    created_at: datetime = Field(default_factory=utcnow)


class Report(SQLModel, table=True):
    """One report per user per sighting (reporting again changes the reason). Reports are
    anonymous: the author is told what was reported, never by whom."""

    __tablename__ = "reports"

    sighting_id: int = Field(primary_key=True)
    user_id: int = Field(primary_key=True)
    reason: str = Field(max_length=20)  # INAPPROPRIATE, WRONG_LOCATION, WRONG_CATEGORY, SPAM
    created_at: datetime = Field(default_factory=utcnow)


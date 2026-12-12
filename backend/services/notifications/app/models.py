from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class Notification(SQLModel, table=True):
    """One line in a user's inbox. Created by other services through /internal/events."""

    __tablename__ = "notifications"

    id: int | None = Field(default=None, primary_key=True)
    user_id: int = Field(index=True)  # who receives it
    type: str = Field(max_length=20)  # FOLLOW, LIKE, COMMENT, RATING, NEW_SIGHTING, MESSAGE, REPORT
    actor_id: int | None = None  # who did it (opens their profile or the chat)
    actor_username: str = Field(max_length=40)
    text: str = Field(max_length=300)
    sighting_id: int | None = None  # opens the sighting
    created_at: datetime = Field(default_factory=utcnow)
    read: bool = False

from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class Message(SQLModel, table=True):
    """A direct message between two users. A conversation is every message between one pair.

    Usernames and the shared sighting's title are copied in when the message is sent, so the
    inbox still reads well when users- or sightings-service is down (graceful degradation)."""

    __tablename__ = "messages"

    id: int | None = Field(default=None, primary_key=True)
    sender_id: int = Field(index=True)
    sender_username: str = Field(max_length=40)
    recipient_id: int = Field(index=True)
    recipient_username: str = Field(max_length=40)
    body: str = Field(default="", max_length=1000)
    sighting_id: int | None = None  # set when the message shares a sighting
    sighting_title: str | None = Field(default=None, max_length=120)
    created_at: datetime = Field(default_factory=utcnow)
    read_at: datetime | None = None

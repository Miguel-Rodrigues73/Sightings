from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class FavoriteList(SQLModel, table=True):
    __tablename__ = "lists"

    id: int | None = Field(default=None, primary_key=True)
    owner_id: int = Field(index=True)
    name: str = Field(max_length=40)
    created_at: datetime = Field(default_factory=utcnow)


class ListItem(SQLModel, table=True):
    __tablename__ = "list_items"

    list_id: int = Field(foreign_key="lists.id", primary_key=True)
    sighting_id: int = Field(primary_key=True, index=True)
    added_at: datetime = Field(default_factory=utcnow)

from datetime import datetime

from sqlmodel import Field, SQLModel

from common.db import utcnow


class User(SQLModel, table=True):
    __tablename__ = "users"

    id: int | None = Field(default=None, primary_key=True)
    username: str = Field(index=True, unique=True, max_length=30)
    password_hash: str
    bio: str = Field(default="", max_length=280)
    created_at: datetime = Field(default_factory=utcnow)


class UserInterest(SQLModel, table=True):
    __tablename__ = "user_interests"

    user_id: int = Field(foreign_key="users.id", primary_key=True)
    category: str = Field(primary_key=True, max_length=20)


class Follow(SQLModel, table=True):
    __tablename__ = "follows"

    follower_id: int = Field(foreign_key="users.id", primary_key=True)
    followee_id: int = Field(foreign_key="users.id", primary_key=True, index=True)
    created_at: datetime = Field(default_factory=utcnow)

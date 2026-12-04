from datetime import datetime

from pydantic import BaseModel, Field, field_validator

from common.config import CATEGORIES


def _check_categories(values: list[str]) -> list[str]:
    unknown = [v for v in values if v not in CATEGORIES]
    if unknown:
        raise ValueError(f"Unknown categories: {unknown}")
    return sorted(set(values))


class RegisterIn(BaseModel):
    username: str = Field(min_length=3, max_length=30, pattern=r"^[A-Za-z0-9_.]+$")
    password: str = Field(min_length=6, max_length=72)
    bio: str = Field(default="", max_length=280)
    interests: list[str] = Field(default_factory=list)

    _interests = field_validator("interests")(_check_categories)

    @field_validator("password")
    @classmethod
    def password_fits_bcrypt(cls, value: str) -> str:
        # bcrypt only uses the first 72 *bytes*; accented characters take 2 bytes each.
        if len(value.encode()) > 72:
            raise ValueError("Password too long")
        return value


class LoginIn(BaseModel):
    username: str
    password: str


class UpdateMeIn(BaseModel):
    bio: str | None = Field(default=None, max_length=280)
    interests: list[str] | None = None

    @field_validator("interests")
    @classmethod
    def check_interests(cls, values: list[str] | None) -> list[str] | None:
        return None if values is None else _check_categories(values)


class UserSummary(BaseModel):
    id: int
    username: str
    bio: str


class UserOut(UserSummary):
    interests: list[str]
    created_at: datetime
    followers_count: int
    following_count: int
    is_following: bool | None = None  # None for visitors and for your own profile


class AuthOut(BaseModel):
    token: str
    user: UserOut


class FeedContext(BaseModel):
    interests: list[str]
    following_ids: list[int]

import bcrypt
from fastapi import BackgroundTasks, Depends, File, HTTPException, Query, UploadFile, status
from fastapi.responses import FileResponse
from sqlalchemy import func
from sqlmodel import Session, col, delete, select

from common.app_factory import create_app
from common.auth import CurrentUser, create_token, optional_user, require_internal, require_user
from common.clients import notify
from common.db import as_utc, get_session

from .avatars import avatar_path, delete_avatar, save_avatar
from .models import Follow, User, UserInterest
from .schemas import (
    AuthOut,
    FeedContext,
    LoginIn,
    RegisterIn,
    UpdateMeIn,
    UserOut,
    UserSummary,
)

app = create_app(
    title="Sightings · users-service",
    description="Registration, login (JWT), profiles, interests and the follow graph.",
)


# --- helpers -------------------------------------------------------------------------------


def _hash(password: str) -> str:
    return bcrypt.hashpw(password.encode(), bcrypt.gensalt()).decode()


def _verify(password: str, password_hash: str) -> bool:
    encoded = password.encode()
    if len(encoded) > 72:  # can never match (registration refuses these) and bcrypt would raise
        return False
    return bcrypt.checkpw(encoded, password_hash.encode())


def _get_user_or_404(session: Session, user_id: int) -> User:
    user = session.get(User, user_id)
    if user is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "User not found")
    return user


def _interests(session: Session, user_id: int) -> list[str]:
    rows = session.exec(select(UserInterest.category).where(UserInterest.user_id == user_id))
    return sorted(rows.all())


def _count(session: Session, condition) -> int:  # noqa: ANN001
    return session.exec(select(func.count()).select_from(Follow).where(condition)).one()


def _to_out(session: Session, user: User, viewer: CurrentUser | None = None) -> UserOut:
    is_following = None
    if viewer is not None and viewer.id != user.id:
        is_following = session.get(Follow, (viewer.id, user.id)) is not None
    return UserOut(
        id=user.id,
        username=user.username,
        bio=user.bio,
        interests=_interests(session, user.id),
        created_at=as_utc(user.created_at),
        followers_count=_count(session, Follow.followee_id == user.id),
        following_count=_count(session, Follow.follower_id == user.id),
        is_following=is_following,
    )


def _set_interests(session: Session, user_id: int, categories: list[str]) -> None:
    session.exec(delete(UserInterest).where(UserInterest.user_id == user_id))
    for category in categories:
        session.add(UserInterest(user_id=user_id, category=category))


# --- auth ----------------------------------------------------------------------------------


@app.post("/auth/register", response_model=AuthOut, status_code=201, tags=["auth"])
def register(body: RegisterIn, session: Session = Depends(get_session)) -> AuthOut:
    taken = session.exec(select(User).where(func.lower(User.username) == body.username.lower()))
    if taken.first() is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "Username already taken")
    user = User(username=body.username, password_hash=_hash(body.password), bio=body.bio)
    session.add(user)
    session.flush()  # assigns user.id
    _set_interests(session, user.id, body.interests)
    session.commit()
    session.refresh(user)
    return AuthOut(token=create_token(user.id, user.username), user=_to_out(session, user))


@app.post("/auth/login", response_model=AuthOut, tags=["auth"])
def login(body: LoginIn, session: Session = Depends(get_session)) -> AuthOut:
    user = session.exec(
        select(User).where(func.lower(User.username) == body.username.lower())
    ).first()
    if user is None or not _verify(body.password, user.password_hash):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Wrong username or password")
    return AuthOut(token=create_token(user.id, user.username), user=_to_out(session, user))


# --- profiles ------------------------------------------------------------------------------


@app.get("/users/me", response_model=UserOut, tags=["users"])
def get_me(me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)):
    return _to_out(session, _get_user_or_404(session, me.id))


@app.patch("/users/me", response_model=UserOut, tags=["users"])
def update_me(
    body: UpdateMeIn,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
):
    user = _get_user_or_404(session, me.id)
    if body.bio is not None:
        user.bio = body.bio
        session.add(user)
    if body.interests is not None:
        _set_interests(session, user.id, body.interests)
    session.commit()
    session.refresh(user)
    return _to_out(session, user)


@app.get("/users", response_model=list[UserSummary], tags=["users"])
def search_users(
    q: str = Query(default="", max_length=30),
    limit: int = Query(default=20, ge=1, le=50),
    session: Session = Depends(get_session),
):
    statement = select(User).order_by(User.username).limit(limit)
    if q:
        statement = statement.where(col(User.username).ilike(f"%{q}%"))
    return [UserSummary(id=u.id, username=u.username, bio=u.bio) for u in session.exec(statement)]


@app.put("/users/me/avatar", status_code=204, tags=["users"])
async def upload_avatar(photo: UploadFile = File(...), me: CurrentUser = Depends(require_user)) -> None:
    """Sets your profile photo (cropped to a square)."""
    await save_avatar(me.id, photo)


@app.delete("/users/me/avatar", status_code=204, tags=["users"])
def remove_avatar(me: CurrentUser = Depends(require_user)) -> None:
    delete_avatar(me.id)


@app.get("/users/{user_id}/avatar", tags=["users"], responses={404: {"description": "No photo: show initials"}})
def get_avatar(user_id: int) -> FileResponse:
    """A user's profile photo. Cached by the app for a minute, so a new photo shows up quickly."""
    path = avatar_path(user_id)
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No profile photo")
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": "public, max-age=60"})


@app.get("/users/{user_id}", response_model=UserOut, tags=["users"])
def get_user(
    user_id: int,
    viewer: CurrentUser | None = Depends(optional_user),
    session: Session = Depends(get_session),
):
    return _to_out(session, _get_user_or_404(session, user_id), viewer)


# --- follow graph --------------------------------------------------------------------------


@app.post("/users/{user_id}/follow", status_code=204, tags=["follows"])
def follow(
    user_id: int,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> None:
    if user_id == me.id:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "You cannot follow yourself")
    _get_user_or_404(session, user_id)
    if session.get(Follow, (me.id, user_id)) is None:
        session.add(Follow(follower_id=me.id, followee_id=user_id))
        session.commit()
        background.add_task(
            notify, [user_id], "FOLLOW", me.username, f"{me.username} started following you", actor_id=me.id
        )


@app.delete("/users/{user_id}/follow", status_code=204, tags=["follows"])
def unfollow(
    user_id: int,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> None:
    existing = session.get(Follow, (me.id, user_id))
    if existing is not None:
        session.delete(existing)
        session.commit()


def _related_users(session: Session, user_ids) -> list[UserSummary]:  # noqa: ANN001
    users = session.exec(select(User).where(col(User.id).in_(user_ids)).order_by(User.username))
    return [UserSummary(id=u.id, username=u.username, bio=u.bio) for u in users]


@app.get("/users/{user_id}/followers", response_model=list[UserSummary], tags=["follows"])
def followers(user_id: int, session: Session = Depends(get_session)):
    _get_user_or_404(session, user_id)
    ids = select(Follow.follower_id).where(Follow.followee_id == user_id)
    return _related_users(session, ids)


@app.get("/users/{user_id}/following", response_model=list[UserSummary], tags=["follows"])
def following(user_id: int, session: Session = Depends(get_session)):
    _get_user_or_404(session, user_id)
    ids = select(Follow.followee_id).where(Follow.follower_id == user_id)
    return _related_users(session, ids)


# --- internal (not exposed by the gateway) -------------------------------------------------


@app.get(
    "/internal/users/{user_id}/feed-context",
    response_model=FeedContext,
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def feed_context(user_id: int, session: Session = Depends(get_session)) -> FeedContext:
    ids = session.exec(select(Follow.followee_id).where(Follow.follower_id == user_id)).all()
    return FeedContext(interests=_interests(session, user_id), following_ids=list(ids))


@app.get(
    "/internal/users/{user_id}/follower-ids",
    response_model=list[int],
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def follower_ids(user_id: int, session: Session = Depends(get_session)) -> list[int]:
    return list(session.exec(select(Follow.follower_id).where(Follow.followee_id == user_id)).all())

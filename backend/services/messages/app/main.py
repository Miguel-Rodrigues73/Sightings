from datetime import datetime

from fastapi import BackgroundTasks, Depends, HTTPException, Query, status
from pydantic import BaseModel, Field
from sqlalchemy import func, or_, update
from sqlmodel import Session, col, select

from common.app_factory import create_app
from common.auth import CurrentUser, require_user
from common.clients import internal_lookup, notify
from common.config import SIGHTINGS_URL, USERS_URL
from common.db import as_utc, get_session, utcnow

from .models import Message

app = create_app(
    title="Sightings · messages-service",
    description="Direct messages between users, including sharing a sighting with someone.",
)

PAGE = 100  # a chat loads the latest 100 messages, then polls for newer ones


class MessageIn(BaseModel):
    body: str = Field(default="", max_length=1000)
    sighting_id: int | None = None
    # Shown as the recipient's name only if users-service can't be reached to look it up.
    recipient_username: str | None = Field(default=None, max_length=40)


class MessageOut(BaseModel):
    id: int
    sender_id: int
    sender_username: str
    recipient_id: int
    body: str
    sighting_id: int | None
    sighting_title: str | None
    created_at: datetime
    read: bool


class ConversationOut(BaseModel):
    user_id: int
    username: str
    last_body: str  # the latest message, or "Shared: <title>" for a shared sighting
    last_from_me: bool
    last_at: datetime
    unread: int


class UnreadOut(BaseModel):
    count: int


def _out(m: Message) -> MessageOut:
    return MessageOut(
        id=m.id,
        sender_id=m.sender_id,
        sender_username=m.sender_username,
        recipient_id=m.recipient_id,
        body=m.body,
        sighting_id=m.sighting_id,
        sighting_title=m.sighting_title,
        created_at=as_utc(m.created_at),
        read=m.read_at is not None,
    )


def _preview(m: Message) -> str:
    if m.sighting_id is not None:
        shared = f"Shared: {m.sighting_title or 'a sighting'}"
        return f"{shared} · {m.body}" if m.body else shared
    return m.body


def _between(me: int, other: int):  # noqa: ANN202
    return or_(
        (col(Message.sender_id) == me) & (col(Message.recipient_id) == other),
        (col(Message.sender_id) == other) & (col(Message.recipient_id) == me),
    )


def _known_username(session: Session, user_id: int) -> str | None:
    """The name this service last saw for a user, from any message they sent or received."""
    sent = session.exec(
        select(Message.sender_username).where(Message.sender_id == user_id).order_by(col(Message.id).desc())
    ).first()
    if sent:
        return sent
    return session.exec(
        select(Message.recipient_username)
        .where(Message.recipient_id == user_id, ~col(Message.recipient_username).startswith("user "))
        .order_by(col(Message.id).desc())
    ).first()


@app.get("/messages/conversations", response_model=list[ConversationOut], tags=["messages"])
def conversations(me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)):
    """One row per person you have talked to, most recent first."""
    rows = session.exec(
        select(Message)
        .where(or_(Message.sender_id == me.id, Message.recipient_id == me.id))
        .order_by(col(Message.id).desc())
    )
    result: dict[int, ConversationOut] = {}
    for m in rows:
        mine = m.sender_id == me.id
        other_id = m.recipient_id if mine else m.sender_id
        conversation = result.get(other_id)
        if conversation is None:
            conversation = ConversationOut(
                user_id=other_id,
                username=m.recipient_username if mine else m.sender_username,
                last_body=_preview(m),
                last_from_me=mine,
                last_at=as_utc(m.created_at),
                unread=0,
            )
            result[other_id] = conversation
        if not mine and m.read_at is None:
            conversation.unread += 1
    return list(result.values())


@app.get("/messages/unread-count", response_model=UnreadOut, tags=["messages"])
def unread_count(me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)) -> UnreadOut:
    count = session.exec(
        select(func.count()).select_from(Message).where(Message.recipient_id == me.id, col(Message.read_at).is_(None))
    ).one()
    return UnreadOut(count=count)


@app.get("/messages/with/{user_id}", response_model=list[MessageOut], tags=["messages"])
def chat(
    user_id: int,
    after_id: int | None = Query(default=None, ge=0, description="Only newer messages (polling)"),
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> list[MessageOut]:
    """Messages with one person, oldest first. Opening the chat marks theirs as read."""
    query = select(Message).where(_between(me.id, user_id))
    if after_id is not None:
        query = query.where(col(Message.id) > after_id)
    newest_first = list(session.exec(query.order_by(col(Message.id).desc()).limit(PAGE)))
    session.exec(
        update(Message)
        .where(Message.sender_id == user_id, Message.recipient_id == me.id, col(Message.read_at).is_(None))
        .values(read_at=utcnow())
    )
    session.commit()
    for m in newest_first:
        session.refresh(m)
    return [_out(m) for m in reversed(newest_first)]


@app.post("/messages/with/{user_id}", response_model=MessageOut, status_code=201, tags=["messages"])
def send(
    user_id: int,
    body: MessageIn,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> MessageOut:
    text = body.body.strip()
    if user_id == me.id:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "You cannot message yourself")
    if not text and body.sighting_id is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Message is empty")

    # The recipient must exist. If users-service is down we still deliver (graceful
    # degradation) and use the name the app already knows.
    state, user = internal_lookup(USERS_URL, f"/users/{user_id}")
    if state == "missing":
        raise HTTPException(status.HTTP_404_NOT_FOUND, "User not found")
    recipient_username = user["username"] if user else (
        body.recipient_username or _known_username(session, user_id) or f"user {user_id}"
    )

    sighting_title = None
    if body.sighting_id is not None:
        state, ref = internal_lookup(SIGHTINGS_URL, f"/internal/sightings/{body.sighting_id}")
        if state == "missing":
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Sighting not found")
        sighting_title = ref["title"][:120] if ref else None

    message = Message(
        sender_id=me.id,
        sender_username=me.username,
        recipient_id=user_id,
        recipient_username=recipient_username,
        body=text,
        sighting_id=body.sighting_id,
        sighting_title=sighting_title,
    )
    session.add(message)
    session.commit()
    session.refresh(message)

    preview = f"{me.username} shared a sighting with you" if body.sighting_id is not None and not text else (
        f"{me.username}: {text[:80]}"
    )
    background.add_task(notify, [user_id], "MESSAGE", me.username, preview, body.sighting_id, me.id)
    return _out(message)

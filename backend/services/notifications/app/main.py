from datetime import datetime, timedelta

from fastapi import Depends, HTTPException, Query, status
from pydantic import BaseModel, Field
from sqlalchemy import func, update
from sqlmodel import Session, col, select

from common.app_factory import create_app
from common.auth import CurrentUser, require_internal, require_user
from common.db import as_utc, get_session, utcnow

from .models import Notification

app = create_app(
    title="Sightings · notifications-service",
    description="Each user's inbox of events (follows, likes, comments, ratings, new sightings, messages). "
    "Other services push events to /internal/events; the app polls /notifications.",
)

KEEP_PER_USER = 200  # older ones are pruned so an inbox never grows without bound

# Reactions that can be undone and redone (like/unlike, changing a rating, follow/unfollow) must
# not flood someone's inbox: a repeat from the same person, about the same thing, within this
# window updates the existing notification instead of adding a new one (and so no new phone
# notification). Comments, messages and new sightings are always new content, never merged.
COLLAPSIBLE = {"LIKE", "RATING", "FOLLOW", "REPORT"}
# Reports come without an actor (they are anonymous), so they merge per sighting instead.
ANONYMOUS = {"REPORT"}
COLLAPSE_WINDOW = timedelta(hours=24)


class EventIn(BaseModel):
    user_ids: list[int] = Field(min_length=1, max_length=5000)
    type: str = Field(min_length=1, max_length=20)
    actor_username: str = Field(min_length=1, max_length=40)
    actor_id: int | None = None
    text: str = Field(min_length=1, max_length=1000)
    sighting_id: int | None = None


class NotificationOut(BaseModel):
    id: int
    type: str
    actor_id: int | None
    actor_username: str
    text: str
    sighting_id: int | None
    created_at: datetime
    read: bool


class UnreadOut(BaseModel):
    count: int
    latest_id: int  # 0 when the inbox is empty; the app's poller compares it with the last id it showed


def _out(n: Notification) -> NotificationOut:
    return NotificationOut(
        id=n.id,
        type=n.type,
        actor_id=n.actor_id,
        actor_username=n.actor_username,
        text=n.text,
        sighting_id=n.sighting_id,
        created_at=as_utc(n.created_at),
        read=n.read,
    )


# --- for the app ---------------------------------------------------------------------------


@app.get("/notifications", response_model=list[NotificationOut], tags=["notifications"])
def my_notifications(
    after_id: int | None = Query(default=None, ge=0, description="Only newer than this id (polling)"),
    limit: int = Query(default=50, ge=1, le=100),
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> list[NotificationOut]:
    query = select(Notification).where(Notification.user_id == me.id)
    if after_id is not None:
        query = query.where(col(Notification.id) > after_id)
    rows = session.exec(query.order_by(col(Notification.id).desc()).limit(limit))
    return [_out(n) for n in rows]


@app.get("/notifications/unread-count", response_model=UnreadOut, tags=["notifications"])
def unread_count(me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)) -> UnreadOut:
    count = session.exec(
        select(func.count()).select_from(Notification).where(Notification.user_id == me.id, Notification.read == False)  # noqa: E712
    ).one()
    latest = session.exec(select(func.max(Notification.id)).where(Notification.user_id == me.id)).one()
    return UnreadOut(count=count, latest_id=latest or 0)


@app.post("/notifications/read", status_code=204, tags=["notifications"])
def mark_all_read(me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)) -> None:
    session.exec(
        update(Notification).where(Notification.user_id == me.id, Notification.read == False).values(read=True)  # noqa: E712
    )
    session.commit()


@app.post("/notifications/{notification_id}/read", status_code=204, tags=["notifications"])
def mark_read(
    notification_id: int, me: CurrentUser = Depends(require_user), session: Session = Depends(get_session)
) -> None:
    n = session.get(Notification, notification_id)
    if n is None or n.user_id != me.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Notification not found")
    if not n.read:
        n.read = True
        session.add(n)
        session.commit()


# --- internal (not exposed by the gateway) -------------------------------------------------


@app.post("/internal/events", status_code=202, dependencies=[Depends(require_internal)], tags=["internal"])
def receive_event(event: EventIn, session: Session = Depends(get_session)) -> dict[str, int]:
    recipients = sorted(set(event.user_ids))
    created = merged = 0
    for user_id in recipients:
        earlier = _recent_duplicate(session, user_id, event)
        if earlier is not None:
            earlier.text = event.text[:300]  # e.g. the latest number of stars
            session.add(earlier)
            merged += 1
            continue
        session.add(
            Notification(
                user_id=user_id,
                type=event.type,
                actor_id=event.actor_id,
                actor_username=event.actor_username,
                text=event.text[:300],
                sighting_id=event.sighting_id,
            )
        )
        created += 1
    session.commit()
    for user_id in recipients:
        _prune(session, user_id)
    return {"created": created, "merged": merged}


def _recent_duplicate(session: Session, user_id: int, event: EventIn) -> Notification | None:
    """The same reaction from the same person on the same thing, recently, if there is one.
    Anonymous reactions (reports) only need the same thing."""
    if event.type not in COLLAPSIBLE or (event.actor_id is None and event.type not in ANONYMOUS):
        return None
    same_actor = (
        col(Notification.actor_id).is_(None) if event.actor_id is None else Notification.actor_id == event.actor_id
    )
    same_target = (
        col(Notification.sighting_id).is_(None)
        if event.sighting_id is None
        else Notification.sighting_id == event.sighting_id
    )
    latest = session.exec(
        select(Notification)
        .where(
            Notification.user_id == user_id,
            Notification.type == event.type,
            same_actor,
            same_target,
        )
        .order_by(col(Notification.id).desc())
        .limit(1)
    ).first()
    if latest is None or as_utc(latest.created_at) < utcnow() - COLLAPSE_WINDOW:
        return None
    return latest


def _prune(session: Session, user_id: int) -> None:
    cutoff = session.exec(
        select(Notification.id)
        .where(Notification.user_id == user_id)
        .order_by(col(Notification.id).desc())
        .offset(KEEP_PER_USER)
        .limit(1)
    ).first()
    if cutoff is not None:
        old = session.exec(select(Notification).where(Notification.user_id == user_id, col(Notification.id) <= cutoff))
        for n in old:
            session.delete(n)
        session.commit()

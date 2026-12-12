import logging

import httpx
from fastapi import BackgroundTasks, Depends, HTTPException, Query, status
from sqlalchemy import func
from sqlmodel import Session, col, select

from common.app_factory import create_app
from common.auth import CurrentUser, optional_user, require_internal, require_user
from common.clients import internal_send, notify
from common.config import INTERNAL_TIMEOUT_SECONDS, INTERNAL_TOKEN, SIGHTINGS_URL
from common.db import as_utc, engine, get_session

from .models import Comment, Like, Rating, Report
from .schemas import CommentIn, CommentOut, EngagementOut, GivenOut, HistogramOut, RatingIn, ReportIn

log = logging.getLogger(__name__)

app = create_app(
    title="Sightings · engagement-service",
    description="Comments, 0-5 star ratings, likes and reports. Pushes the resulting counters to "
    "sightings-service so feeds can be sorted by rating and interactions.",
)


# --- talking to sightings-service ----------------------------------------------------------


def lookup_sighting(sighting_id: int) -> tuple[str, dict | None]:
    """('ok', ref) if it exists, ('missing', None) if not, ('down', None) if we can't tell."""
    if not SIGHTINGS_URL:
        return "down", None
    try:
        response = httpx.get(
            f"{SIGHTINGS_URL}/internal/sightings/{sighting_id}",
            headers={"X-Internal-Token": INTERNAL_TOKEN},
            timeout=INTERNAL_TIMEOUT_SECONDS,
        )
        if response.status_code == 404:
            return "missing", None
        response.raise_for_status()
        return "ok", response.json()
    except httpx.HTTPError as exc:
        log.warning("sightings-service unreachable: %s", exc)
        return "down", None


def require_sighting(sighting_id: int) -> dict | None:
    """404 for sightings that don't exist. If sightings-service is down we still accept the
    interaction (graceful degradation) and simply skip the notification."""
    state, ref = lookup_sighting(sighting_id)
    if state == "missing":
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Sighting not found")
    return ref


def _counts(session: Session, sighting_id: int) -> tuple[int, int, int, int]:
    comments = session.exec(select(func.count()).select_from(Comment).where(Comment.sighting_id == sighting_id)).one()
    likes = session.exec(select(func.count()).select_from(Like).where(Like.sighting_id == sighting_id)).one()
    rating_count, rating_sum = session.exec(
        select(func.count(), func.coalesce(func.sum(Rating.stars), 0)).where(Rating.sighting_id == sighting_id)
    ).one()
    return comments, likes, rating_count, int(rating_sum)


def sync_counters(sighting_id: int) -> None:
    """Background task: push fresh totals to sightings-service (best effort; the next
    successful update re-syncs if this one fails)."""
    with Session(engine) as session:
        comments, likes, rating_count, rating_sum = _counts(session, sighting_id)
    internal_send(
        "PUT",
        SIGHTINGS_URL,
        f"/internal/sightings/{sighting_id}/counters",
        {"comment_count": comments, "like_count": likes, "rating_count": rating_count, "rating_sum": rating_sum},
    )


def after_change(
    background: BackgroundTasks,
    sighting_id: int,
    ref: dict | None,
    actor: CurrentUser,
    type_: str,
    text: str,
) -> None:
    background.add_task(sync_counters, sighting_id)
    if ref is not None and ref["author_id"] != actor.id:
        background.add_task(notify, [ref["author_id"]], type_, actor.username, text, sighting_id, actor.id)


# --- summary -------------------------------------------------------------------------------


@app.get("/engagement/sightings/{sighting_id}", response_model=EngagementOut, tags=["engagement"])
def summary(
    sighting_id: int,
    viewer: CurrentUser | None = Depends(optional_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    comments, likes, rating_count, rating_sum = _counts(session, sighting_id)
    my_rating = liked_by_me = my_report = None
    if viewer is not None:
        rating = session.get(Rating, (sighting_id, viewer.id))
        my_rating = rating.stars if rating else None
        liked_by_me = session.get(Like, (sighting_id, viewer.id)) is not None
        report = session.get(Report, (sighting_id, viewer.id))
        my_report = report.reason if report else None
    report_counts = dict(
        session.exec(
            select(Report.reason, func.count()).where(Report.sighting_id == sighting_id).group_by(Report.reason)
        ).all()
    )
    return EngagementOut(
        sighting_id=sighting_id,
        comment_count=comments,
        like_count=likes,
        rating_count=rating_count,
        rating_avg=round(rating_sum / rating_count, 2) if rating_count else 0.0,
        my_rating=my_rating,
        liked_by_me=liked_by_me,
        report_counts=report_counts,
        my_report=my_report,
    )


# --- comments ------------------------------------------------------------------------------


def _comment_out(c: Comment) -> CommentOut:
    return CommentOut(
        id=c.id,
        sighting_id=c.sighting_id,
        author_id=c.author_id,
        author_username=c.author_username,
        text=c.text,
        created_at=as_utc(c.created_at),
    )


@app.get("/engagement/sightings/{sighting_id}/comments", response_model=list[CommentOut], tags=["comments"])
def list_comments(
    sighting_id: int,
    limit: int = Query(default=100, ge=1, le=200),
    session: Session = Depends(get_session),
) -> list[CommentOut]:
    rows = session.exec(
        select(Comment)
        .where(Comment.sighting_id == sighting_id)
        .order_by(col(Comment.created_at), col(Comment.id))
        .limit(limit)
    )
    return [_comment_out(c) for c in rows]


@app.post(
    "/engagement/sightings/{sighting_id}/comments",
    response_model=CommentOut,
    status_code=201,
    tags=["comments"],
)
def add_comment(
    sighting_id: int,
    body: CommentIn,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> CommentOut:
    text = body.text.strip()
    if not text:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Comment is empty")
    ref = require_sighting(sighting_id)
    comment = Comment(sighting_id=sighting_id, author_id=me.id, author_username=me.username, text=text)
    session.add(comment)
    session.commit()
    session.refresh(comment)
    title = ref["title"] if ref else "your sighting"
    after_change(background, sighting_id, ref, me, "COMMENT", f"{me.username} commented on {title}: {text[:80]}")
    return _comment_out(comment)


@app.delete("/engagement/comments/{comment_id}", status_code=204, tags=["comments"])
def delete_comment(
    comment_id: int,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> None:
    comment = session.get(Comment, comment_id)
    if comment is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Comment not found")
    if comment.author_id != me.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Only the author can delete a comment")
    sighting_id = comment.sighting_id
    session.delete(comment)
    session.commit()
    background.add_task(sync_counters, sighting_id)


# --- ratings -------------------------------------------------------------------------------


@app.put("/engagement/sightings/{sighting_id}/rating", response_model=EngagementOut, tags=["ratings"])
def rate(
    sighting_id: int,
    body: RatingIn,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    ref = require_sighting(sighting_id)
    if ref is not None and ref["author_id"] == me.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "You can't rate your own sighting")
    rating = session.get(Rating, (sighting_id, me.id))
    if rating is None:
        rating = Rating(sighting_id=sighting_id, user_id=me.id, stars=body.stars)
    else:
        rating.stars = body.stars
    session.add(rating)
    session.commit()
    title = ref["title"] if ref else "your sighting"
    after_change(background, sighting_id, ref, me, "RATING", f"{me.username} rated {title} {body.stars}★")
    return summary(sighting_id, me, session)


@app.delete("/engagement/sightings/{sighting_id}/rating", response_model=EngagementOut, tags=["ratings"])
def unrate(
    sighting_id: int,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    rating = session.get(Rating, (sighting_id, me.id))
    if rating is not None:
        session.delete(rating)
        session.commit()
        background.add_task(sync_counters, sighting_id)
    return summary(sighting_id, me, session)


# --- likes ---------------------------------------------------------------------------------


@app.put("/engagement/sightings/{sighting_id}/like", response_model=EngagementOut, tags=["likes"])
def like(
    sighting_id: int,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    ref = require_sighting(sighting_id)
    if session.get(Like, (sighting_id, me.id)) is None:
        session.add(Like(sighting_id=sighting_id, user_id=me.id))
        session.commit()
        title = ref["title"] if ref else "your sighting"
        after_change(background, sighting_id, ref, me, "LIKE", f"{me.username} liked {title}")
    return summary(sighting_id, me, session)


@app.delete("/engagement/sightings/{sighting_id}/like", response_model=EngagementOut, tags=["likes"])
def unlike(
    sighting_id: int,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    existing = session.get(Like, (sighting_id, me.id))
    if existing is not None:
        session.delete(existing)
        session.commit()
        background.add_task(sync_counters, sighting_id)
    return summary(sighting_id, me, session)


# --- reports -------------------------------------------------------------------------------

REPORT_TEXT = {
    "INAPPROPRIATE": "inappropriate content",
    "WRONG_LOCATION": "wrong location",
    "WRONG_CATEGORY": "wrong category",
    "SPAM": "spam or not a real sighting",
}


@app.put("/engagement/sightings/{sighting_id}/report", response_model=EngagementOut, tags=["reports"])
def report(
    sighting_id: int,
    body: ReportIn,
    background: BackgroundTasks,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    """Flag a sighting. One report per person: reporting again only changes the reason."""
    ref = require_sighting(sighting_id)
    if ref is not None and ref["author_id"] == me.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "You can't report your own sighting")
    existing = session.get(Report, (sighting_id, me.id))
    if existing is not None and existing.reason == body.reason:
        return summary(sighting_id, me, session)  # nothing changed, nothing to tell
    if existing is None:
        session.add(Report(sighting_id=sighting_id, user_id=me.id, reason=body.reason))
    else:
        existing.reason = body.reason
        session.add(existing)
    session.commit()
    out = summary(sighting_id, me, session)
    if ref is not None:
        # Anonymous: no actor id, so the author can't open the reporter's profile. The inbox merges
        # reports on the same sighting into one notification, so its text sums up all of them.
        background.add_task(
            notify, [ref["author_id"]], "REPORT", "Sightings", report_text(ref["title"], out.report_counts),
            sighting_id, None,
        )
    return out


def report_text(title: str, counts: dict[str, int]) -> str:
    """'Your sighting X was reported by 3 people: wrong location (2), spam or not a real sighting'."""
    total = sum(counts.values())
    reasons = ", ".join(
        REPORT_TEXT[reason] + (f" ({counts[reason]})" if counts[reason] > 1 else "")
        for reason in REPORT_TEXT  # a fixed order
        if counts.get(reason)
    )
    who = "" if total == 1 else f" by {total} people"
    return f"Your sighting {title} was reported{who}: {reasons}"


@app.delete("/engagement/sightings/{sighting_id}/report", response_model=EngagementOut, tags=["reports"])
def withdraw_report(
    sighting_id: int,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> EngagementOut:
    existing = session.get(Report, (sighting_id, me.id))
    if existing is not None:
        session.delete(existing)
        session.commit()
    return summary(sighting_id, me, session)


# --- internal (not exposed by the gateway) -------------------------------------------------


@app.get(
    "/internal/engagement/histogram",
    response_model=HistogramOut,
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def histogram(
    sighting_ids: str = Query(default="", description="Comma-separated sighting ids"),
    session: Session = Depends(get_session),
) -> HistogramOut:
    """Ratings histogram over a set of sightings (stats-service: one author's dashboard)."""
    ids = [int(x) for x in sighting_ids.split(",") if x.strip().isdigit()]
    bins = [0] * 6
    if ids:
        rows = session.exec(
            select(Rating.stars, func.count()).where(col(Rating.sighting_id).in_(ids)).group_by(Rating.stars)
        )
        for stars, count in rows:
            bins[stars] = count
    return HistogramOut(histogram=bins, total=sum(bins))


@app.get(
    "/internal/engagement/users/{user_id}/given",
    response_model=GivenOut,
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def given_by_user(user_id: int, session: Session = Depends(get_session)) -> GivenOut:
    """How many likes, ratings and comments one user has given (stats-service)."""

    def count(model, column) -> int:  # noqa: ANN001
        return session.exec(select(func.count()).select_from(model).where(column == user_id)).one()

    return GivenOut(
        likes=count(Like, Like.user_id),
        ratings=count(Rating, Rating.user_id),
        comments=count(Comment, Comment.author_id),
    )

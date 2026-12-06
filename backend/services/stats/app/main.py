from collections import Counter
from datetime import datetime

from fastapi import Depends
from pydantic import BaseModel

from common.app_factory import create_app
from common.auth import CurrentUser, require_user
from common.clients import internal_get
from common.config import ENGAGEMENT_URL, SIGHTINGS_URL, USERS_URL
from common.db import utcnow

from .badges import BadgeOut, Inputs, compute_badges, earned_first

app = create_app(
    title="Sightings · stats-service",
    description="The personal history and statistics dashboard. Has no database: it aggregates "
    "sightings-service and engagement-service on each request, and says which parts are missing "
    "when one of them is down (partial result instead of an error).",
    uses_database=False,
)

MONTHS = 6  # posting history shown on the dashboard
TOP = 3


class Totals(BaseModel):
    sightings: int
    live: int  # captured in the app with the device's sensors
    imported: int
    views: int
    likes: int
    comments: int
    ratings: int
    avg_rating: float  # over every rating your sightings received


class CategoryCount(BaseModel):
    category: str
    count: int


class MonthCount(BaseModel):
    month: str  # "2026-12"
    count: int


class TopSighting(BaseModel):
    id: int
    title: str
    category: str
    thumb_url: str
    popularity: int
    view_count: int
    like_count: int
    rating_avg: float


class Given(BaseModel):
    likes: int
    ratings: int
    comments: int


class StatsOut(BaseModel):
    totals: Totals | None  # None when sightings-service is down
    per_category: list[CategoryCount]
    per_month: list[MonthCount]
    top_sightings: list[TopSighting]
    rating_histogram: list[int] | None  # index = stars 0..5; None when engagement-service is down
    given: Given | None  # what you gave others; None when engagement-service is down
    badges: list[BadgeOut]  # earned first, then the closest to being earned
    partial: bool
    unavailable: list[str]  # e.g. ["engagement"]
    generated_at: datetime


def last_months(now: datetime, count: int) -> list[str]:
    """The last `count` months as "YYYY-MM", oldest first, ending with the current month."""
    year, month = now.year, now.month
    result = []
    for _ in range(count):
        result.append(f"{year:04d}-{month:02d}")
        month -= 1
        if month == 0:
            year, month = year - 1, 12
    return list(reversed(result))


@app.get("/stats/me", response_model=StatsOut, tags=["stats"])
def my_stats(me: CurrentUser = Depends(require_user)) -> StatsOut:
    unavailable: list[str] = []
    now = utcnow()
    months = last_months(now, MONTHS)

    sightings = internal_get(SIGHTINGS_URL, "/internal/sightings", params={"author_id": me.id})
    if sightings is None:
        unavailable.append("sightings")
        sightings = []
        totals = None
    else:
        rating_count = sum(s["rating_count"] for s in sightings)
        rating_sum = sum(s["rating_avg"] * s["rating_count"] for s in sightings)
        totals = Totals(
            sightings=len(sightings),
            live=sum(1 for s in sightings if s["source"] == "LIVE"),
            imported=sum(1 for s in sightings if s["source"] != "LIVE"),
            views=sum(s["view_count"] for s in sightings),
            likes=sum(s["like_count"] for s in sightings),
            comments=sum(s["comment_count"] for s in sightings),
            ratings=rating_count,
            avg_rating=round(rating_sum / rating_count, 2) if rating_count else 0.0,
        )

    per_category = Counter(s["category"] for s in sightings)
    per_month = Counter(s["created_at"][:7] for s in sightings)  # ISO dates start with YYYY-MM
    top = sorted(sightings, key=lambda s: (s["popularity"], s["id"]), reverse=True)[:TOP]

    histogram = given = None
    ids = ",".join(str(s["id"]) for s in sightings)
    histogram_body = (
        internal_get(ENGAGEMENT_URL, "/internal/engagement/histogram", params={"sighting_ids": ids})
        if ids else {"histogram": [0] * 6}
    )
    given_body = internal_get(ENGAGEMENT_URL, f"/internal/engagement/users/{me.id}/given")
    if histogram_body is None or given_body is None:
        unavailable.append("engagement")
    if histogram_body is not None and "sightings" not in unavailable:
        histogram = histogram_body["histogram"]
    if given_body is not None:
        given = Given(**given_body)

    return StatsOut(
        totals=totals,
        per_category=[CategoryCount(category=c, count=n) for c, n in per_category.most_common()],
        per_month=[MonthCount(month=m, count=per_month.get(m, 0)) for m in months],
        top_sightings=[
            TopSighting(
                id=s["id"],
                title=s["title"],
                category=s["category"],
                thumb_url=s["thumb_url"],
                popularity=s["popularity"],
                view_count=s["view_count"],
                like_count=s["like_count"],
                rating_avg=s["rating_avg"],
            )
            for s in top
        ],
        rating_histogram=histogram,
        given=given,
        badges=earned_first(
            compute_badges(
                Inputs(
                    sightings=None if "sightings" in unavailable else sightings,
                    given=given_body,
                    followers=_followers(me.id),
                ),
            ),
        ),
        partial=bool(unavailable),
        unavailable=unavailable,
        generated_at=now,
    )


def _followers(user_id: int) -> int | None:
    user = internal_get(USERS_URL, f"/users/{user_id}")
    return user["followers_count"] if user else None


class BadgesOut(BaseModel):
    badges: list[BadgeOut]
    partial: bool  # some badges couldn't be checked (current = null)


@app.get("/stats/users/{user_id}/badges", response_model=BadgesOut, tags=["stats"])
def user_badges(user_id: int) -> BadgesOut:
    """Anyone's badges (shown on profiles, visitors included)."""
    sightings = internal_get(SIGHTINGS_URL, "/internal/sightings", params={"author_id": user_id})
    given = internal_get(ENGAGEMENT_URL, f"/internal/engagement/users/{user_id}/given")
    badges = compute_badges(Inputs(sightings=sightings, given=given, followers=_followers(user_id)))
    return BadgesOut(badges=earned_first(badges), partial=any(b.current is None for b in badges))

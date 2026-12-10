import math
from datetime import datetime

from fastapi import BackgroundTasks, Depends, File, Form, HTTPException, Query, UploadFile, status
from fastapi.staticfiles import StaticFiles
from sqlalchemy import Float, and_, case, cast, or_
from sqlmodel import Session, col, select

from common.app_factory import create_app
from common.auth import CurrentUser, optional_user, require_internal, require_user
from common.clients import internal_get, notify
from common.config import CATEGORIES, USERS_URL
from common.db import as_utc, get_session, utcnow

from .media import MEDIA_DIR, delete_files, ensure_media_dir, save_audio, save_photo
from .models import Sighting
from .schemas import (
    CategoryOut,
    CountersIn,
    FeedOut,
    SightingOut,
    SightingArea,
    SightingPage,
    SightingRef,
    SortOrder,
    Source,
)

app = create_app(
    title="Sightings · sightings-service",
    description="Sightings (content), photo storage, search, sorting and the personalised feed.",
)
ensure_media_dir()
app.mount("/media", StaticFiles(directory=MEDIA_DIR), name="media")

MAX_PAGE_SIZE = 50
MAX_MAP_PINS = 300  # per map area; beyond that the most popular are sent
FEED_CANDIDATES = 300

# --- ranking -------------------------------------------------------------------------------

POPULARITY = (
    col(Sighting.view_count)
    + 3 * col(Sighting.comment_count)
    + 2 * col(Sighting.like_count)
    + 2 * col(Sighting.rating_sum)
)
RATING_AVG = case(
    (col(Sighting.rating_count) > 0, cast(col(Sighting.rating_sum), Float) / col(Sighting.rating_count)),
    else_=0.0,
)
INTERACTIONS = col(Sighting.comment_count) + col(Sighting.like_count) + col(Sighting.rating_count)

ORDERING = {
    SortOrder.RECENT: [col(Sighting.created_at).desc()],
    SortOrder.POPULAR: [POPULARITY.desc(), col(Sighting.created_at).desc()],
    SortOrder.RATING: [RATING_AVG.desc(), col(Sighting.rating_count).desc()],
    SortOrder.VIEWS: [col(Sighting.view_count).desc(), col(Sighting.created_at).desc()],
    SortOrder.INTERACTIONS: [INTERACTIONS.desc(), col(Sighting.created_at).desc()],
}


def nearest_first(lat: float, lng: float) -> list:
    """Closest first. Squared equirectangular distance: plain arithmetic (no PostGIS needed) and,
    at the scale of a city or a country, the same order as the true great-circle distance."""
    k = math.cos(math.radians(lat))  # a degree of longitude shrinks away from the equator
    dy = col(Sighting.latitude) - lat
    dx = (col(Sighting.longitude) - lng) * k
    return [(dy * dy + dx * dx).asc(), col(Sighting.created_at).desc()]


def popularity_of(s: Sighting) -> int:
    return s.view_count + 3 * s.comment_count + 2 * s.like_count + 2 * s.rating_sum


def to_out(s: Sighting) -> SightingOut:
    return SightingOut(
        id=s.id,
        author_id=s.author_id,
        author_username=s.author_username,
        title=s.title,
        description=s.description,
        category=s.category,
        source=Source(s.source),
        photo_url=f"/media/{s.photo_path}",
        thumb_url=f"/media/{s.thumb_path}",
        audio_url=f"/media/{s.audio_path}" if s.audio_path else None,
        latitude=s.latitude,
        longitude=s.longitude,
        heading_deg=s.heading_deg,
        light_lux=s.light_lux,
        pressure_hpa=s.pressure_hpa,
        taken_at=as_utc(s.taken_at),
        created_at=as_utc(s.created_at),
        view_count=s.view_count,
        comment_count=s.comment_count,
        like_count=s.like_count,
        rating_count=s.rating_count,
        rating_avg=round(s.rating_sum / s.rating_count, 2) if s.rating_count else 0.0,
        popularity=popularity_of(s),
    )


def _page(items: list[Sighting], page: int, size: int) -> tuple[list[SightingOut], bool]:
    """items holds up to size + 1 rows; the extra row only tells us whether there is more."""
    return [to_out(s) for s in items[:size]], len(items) > size


def _get_or_404(session: Session, sighting_id: int) -> Sighting:
    sighting = session.get(Sighting, sighting_id)
    if sighting is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Sighting not found")
    return sighting


# --- catalogue -----------------------------------------------------------------------------


@app.get("/categories", response_model=list[CategoryOut], tags=["sightings"])
def categories() -> list[CategoryOut]:
    return [CategoryOut(code=code, label=label) for code, label in CATEGORIES.items()]


@app.get("/sightings", response_model=SightingPage, tags=["sightings"])
def list_sightings(
    q: str = Query(default="", max_length=80, description="Search title, description, author"),
    category: str | None = Query(default=None),
    author_id: int | None = Query(default=None),
    sort: SortOrder = Query(default=SortOrder.RECENT),
    lat: float | None = Query(default=None, ge=-90, le=90, description="Your position, for sort=nearby"),
    lng: float | None = Query(default=None, ge=-180, le=180),
    page: int = Query(default=0, ge=0),
    size: int = Query(default=20, ge=1, le=MAX_PAGE_SIZE),
    session: Session = Depends(get_session),
) -> SightingPage:
    statement = select(Sighting)
    if sort == SortOrder.NEARBY:
        if lat is None or lng is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "sort=nearby needs lat and lng")
        statement = statement.where(col(Sighting.latitude).is_not(None), col(Sighting.longitude).is_not(None))
    if q:
        pattern = f"%{q}%"
        statement = statement.where(
            or_(
                col(Sighting.title).ilike(pattern),
                col(Sighting.description).ilike(pattern),
                col(Sighting.author_username).ilike(pattern),
            )
        )
    if category:
        statement = statement.where(Sighting.category == category)
    if author_id is not None:
        statement = statement.where(Sighting.author_id == author_id)
    ordering = nearest_first(lat, lng) if sort == SortOrder.NEARBY else ORDERING[sort]
    statement = statement.order_by(*ordering).offset(page * size).limit(size + 1)
    items, has_more = _page(list(session.exec(statement)), page, size)
    return SightingPage(items=items, page=page, has_more=has_more)


# Declared before /sightings/{sighting_id} so "area" isn't read as an id.
@app.get("/sightings/area", response_model=SightingArea, tags=["sightings"])
def sightings_in_area(
    south: float = Query(ge=-90, le=90, description="The visible map area: southern edge (latitude)"),
    west: float = Query(ge=-180, le=180, description="western edge (longitude)"),
    north: float = Query(ge=-90, le=90),
    east: float = Query(ge=-180, le=180),
    category: str | None = Query(default=None),
    limit: int = Query(default=MAX_MAP_PINS, ge=1, le=MAX_MAP_PINS),
    session: Session = Depends(get_session),
) -> SightingArea:
    """For the map: sightings with a location inside the box, most popular first. A box whose
    west edge is east of its east edge crosses the 180° meridian (e.g. around Fiji)."""
    if south > north:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "south must not be above north")
    lat, lng = col(Sighting.latitude), col(Sighting.longitude)
    inside_lng = and_(lng >= west, lng <= east) if west <= east else or_(lng >= west, lng <= east)
    statement = select(Sighting).where(lat.is_not(None), lng.is_not(None), lat >= south, lat <= north, inside_lng)
    if category:
        statement = statement.where(Sighting.category == category)
    rows = list(session.exec(statement.order_by(*ORDERING[SortOrder.POPULAR]).limit(limit + 1)))
    return SightingArea(items=[to_out(s) for s in rows[:limit]], truncated=len(rows) > limit)


@app.post("/sightings", response_model=SightingOut, status_code=201, tags=["sightings"])
async def create_sighting(
    background: BackgroundTasks,
    photo: UploadFile = File(...),
    audio: UploadFile | None = File(default=None, description="Optional sound recorded with the microphone"),
    title: str = Form(..., min_length=1, max_length=80),
    description: str = Form(default="", max_length=1000),
    category: str = Form(...),
    source: Source = Form(...),
    latitude: float | None = Form(default=None, ge=-90, le=90),
    longitude: float | None = Form(default=None, ge=-180, le=180),
    heading_deg: float | None = Form(default=None, ge=0, lt=360),
    light_lux: float | None = Form(default=None, ge=0),
    pressure_hpa: float | None = Form(default=None, ge=0),
    taken_at: datetime | None = Form(default=None),
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> SightingOut:
    if category not in CATEGORIES:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"Unknown category {category}")
    if not title.strip():
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Title is empty")
    photo_name, thumb_name = await save_photo(photo)
    try:
        audio_name = await save_audio(audio) if audio is not None else None
    except HTTPException:
        delete_files(photo_name, thumb_name)  # don't leave an orphan photo behind
        raise
    sighting = Sighting(
        author_id=me.id,
        author_username=me.username,
        title=title.strip(),
        description=description.strip(),
        category=category,
        source=source.value,
        photo_path=photo_name,
        thumb_path=thumb_name,
        audio_path=audio_name,
        latitude=latitude,
        longitude=longitude,
        heading_deg=heading_deg,
        light_lux=light_lux,
        pressure_hpa=pressure_hpa,
        taken_at=taken_at or utcnow(),
    )
    session.add(sighting)
    session.commit()
    session.refresh(sighting)
    background.add_task(_notify_followers, me, sighting.id, sighting.title)
    return to_out(sighting)


def _notify_followers(author: CurrentUser, sighting_id: int, title: str) -> None:
    follower_ids = internal_get(USERS_URL, f"/internal/users/{author.id}/follower-ids") or []
    notify(follower_ids, "NEW_SIGHTING", author.username, f"{author.username} posted: {title}", sighting_id, author.id)


@app.get("/sightings/{sighting_id}", response_model=SightingOut, tags=["sightings"])
def get_sighting(sighting_id: int, session: Session = Depends(get_session)) -> SightingOut:
    return to_out(_get_or_404(session, sighting_id))


@app.delete("/sightings/{sighting_id}", status_code=204, tags=["sightings"])
def delete_sighting(
    sighting_id: int,
    me: CurrentUser = Depends(require_user),
    session: Session = Depends(get_session),
) -> None:
    sighting = _get_or_404(session, sighting_id)
    if sighting.author_id != me.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Only the author can delete a sighting")
    session.delete(sighting)
    session.commit()
    delete_files(sighting.photo_path, sighting.thumb_path, sighting.audio_path)


@app.post("/sightings/{sighting_id}/views", status_code=204, tags=["sightings"])
def register_view(sighting_id: int, session: Session = Depends(get_session)) -> None:
    sighting = _get_or_404(session, sighting_id)
    sighting.view_count += 1
    session.add(sighting)
    session.commit()


# --- feed ----------------------------------------------------------------------------------


def _popular_feed(session: Session, page: int, size: int) -> FeedOut:
    statement = select(Sighting).order_by(*ORDERING[SortOrder.POPULAR]).offset(page * size).limit(size + 1)
    items, has_more = _page(list(session.exec(statement)), page, size)
    return FeedOut(items=items, page=page, has_more=has_more, personalized=False)


@app.get("/feed", response_model=FeedOut, tags=["feed"])
def feed(
    page: int = Query(default=0, ge=0),
    size: int = Query(default=20, ge=1, le=MAX_PAGE_SIZE),
    viewer: CurrentUser | None = Depends(optional_user),
    session: Session = Depends(get_session),
) -> FeedOut:
    """Visitors: popular sightings. Registered users: followed authors and interest categories,
    ranked by popularity + recency bonus + follow bonus + interest bonus.
    Falls back to popular if users-service is down."""
    if viewer is None:
        return _popular_feed(session, page, size)

    context = internal_get(USERS_URL, f"/internal/users/{viewer.id}/feed-context")
    if context is None:  # users-service unreachable: degrade, don't fail
        return _popular_feed(session, page, size)

    following = set(context.get("following_ids", []))
    interests = set(context.get("interests", []))
    if not following and not interests:
        return _popular_feed(session, page, size)

    conditions = []
    if following:
        conditions.append(col(Sighting.author_id).in_(following))
    if interests:
        conditions.append(col(Sighting.category).in_(interests))
    candidates = session.exec(
        select(Sighting)
        .where(or_(*conditions), Sighting.author_id != viewer.id)
        .order_by(col(Sighting.created_at).desc())
        .limit(FEED_CANDIDATES)
    ).all()
    if not candidates:
        return _popular_feed(session, page, size)

    now = utcnow()

    def score(s: Sighting) -> float:
        hours_old = (now - as_utc(s.created_at)).total_seconds() / 3600
        recency_bonus = max(0.0, 100 - 2 * hours_old)  # fades out after ~2 days
        follow_bonus = 50 if s.author_id in following else 0
        interest_bonus = 30 if s.category in interests else 0
        # A post from someone you follow *in* a category you like gets both bonuses.
        return popularity_of(s) + recency_bonus + follow_bonus + interest_bonus

    ranked = sorted(candidates, key=score, reverse=True)
    window = ranked[page * size : page * size + size + 1]
    items, has_more = _page(window, page, size)
    return FeedOut(items=items, page=page, has_more=has_more, personalized=True)


# --- internal (not exposed by the gateway) -------------------------------------------------


@app.get(
    "/internal/sightings/{sighting_id}",
    response_model=SightingRef,
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def sighting_ref(sighting_id: int, session: Session = Depends(get_session)) -> SightingRef:
    s = _get_or_404(session, sighting_id)
    return SightingRef(id=s.id, author_id=s.author_id, title=s.title)


@app.get(
    "/internal/sightings",
    response_model=list[SightingOut],
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def sightings_by_author(author_id: int, session: Session = Depends(get_session)) -> list[SightingOut]:
    """All sightings of one author (used by stats-service for the dashboard)."""
    rows = session.exec(
        select(Sighting).where(Sighting.author_id == author_id).order_by(col(Sighting.created_at).desc())
    )
    return [to_out(s) for s in rows]


@app.put(
    "/internal/sightings/{sighting_id}/counters",
    status_code=204,
    dependencies=[Depends(require_internal)],
    tags=["internal"],
)
def set_counters(sighting_id: int, body: CountersIn, session: Session = Depends(get_session)) -> None:
    s = _get_or_404(session, sighting_id)
    s.comment_count = body.comment_count
    s.like_count = body.like_count
    s.rating_count = body.rating_count
    s.rating_sum = body.rating_sum
    session.add(s)
    session.commit()

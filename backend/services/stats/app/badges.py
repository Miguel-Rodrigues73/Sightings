"""Achievement badges, computed from data the other services already have (nothing stored here).

Each badge has a target and the user's current progress. When a source service is down, the
badges that depend on it report current=None ("can't check right now") instead of failing.
"""
import math
from collections.abc import Callable
from dataclasses import dataclass

from pydantic import BaseModel


class BadgeOut(BaseModel):
    id: str
    title: str
    description: str
    target: int
    current: int | None  # None when the service it depends on is unavailable
    earned: bool


@dataclass(frozen=True)
class Inputs:
    sightings: list[dict] | None  # the user's sightings (sightings-service), None if down
    given: dict | None  # likes/ratings/comments the user gave (engagement-service), None if down
    followers: int | None  # followers count (users-service), None if down


def _count(predicate: Callable[[dict], bool]) -> Callable[[Inputs], int | None]:
    return lambda i: None if i.sightings is None else sum(1 for s in i.sightings if predicate(s))


def _categories(i: Inputs) -> int | None:
    return None if i.sightings is None else len({s["category"] for s in i.sightings})


def _most_liked(i: Inputs) -> int | None:
    return None if i.sightings is None else max((s["like_count"] for s in i.sightings), default=0)


def _km_between(a: dict, b: dict) -> float:
    """Great-circle (haversine) distance in km."""
    lat1, lng1, lat2, lng2 = map(math.radians, (a["latitude"], a["longitude"], b["latitude"], b["longitude"]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lng2 - lng1) / 2) ** 2
    return 2 * 6371 * math.asin(math.sqrt(min(1.0, h)))


def _spread_km(i: Inputs) -> int | None:
    """Furthest distance between two of the user's live sightings (newest 200 with a GPS fix).

    Only LIVE sightings count: an imported photo's location is set by hand on a map, so it
    would make the badge free to earn."""
    if i.sightings is None:
        return None
    placed = [
        s for s in i.sightings
        if s.get("source") == "LIVE" and s.get("latitude") is not None and s.get("longitude") is not None
    ][:200]
    return int(max((_km_between(a, b) for n, a in enumerate(placed) for b in placed[n + 1:]), default=0))


def _given(key: str) -> Callable[[Inputs], int | None]:
    return lambda i: None if i.given is None else i.given[key]


def _category(code: str) -> Callable[[Inputs], int | None]:
    return _count(lambda s: s["category"] == code)


# (id, title, description, target, how to measure progress)
BADGES: list[tuple[str, str, str, int, Callable[[Inputs], int | None]]] = [
    ("FIRST_SIGHTING", "First sighting", "Publish your first sighting", 1, _count(lambda s: True)),
    ("REGULAR", "Field regular", "Publish 10 sightings", 10, _count(lambda s: True)),
    ("FIELD_RECORDER", "Field recorder", "Publish 5 live sightings, captured with the phone's sensors", 5,
     _count(lambda s: s["source"] == "LIVE")),
    ("SOUND_HUNTER", "Sound hunter", "Publish 3 sightings with a recorded sound", 3,
     _count(lambda s: s.get("audio_url") is not None)),
    ("BIRDER", "Birder", "Publish 5 bird sightings", 5, _category("BIRD")),
    ("BOTANIST", "Botanist", "Publish 5 plant sightings", 5, _category("PLANT")),
    ("ALL_ROUNDER", "All-rounder", "Publish sightings in 5 different categories", 5, _categories),
    ("EXPLORER", "Explorer", "Record live sightings at least 10 km apart", 10, _spread_km),
    ("CROWD_FAVOURITE", "Crowd favourite", "Get 10 likes on one sighting", 10, _most_liked),
    ("CRITIC", "Critic", "Rate 10 sightings", 10, _given("ratings")),
    ("COMMENTATOR", "Commentator", "Write 10 comments", 10, _given("comments")),
    ("WELL_FOLLOWED", "Well followed", "Have 5 followers", 5, lambda i: i.followers),
]


def compute_badges(inputs: Inputs) -> list[BadgeOut]:
    result = []
    for badge_id, title, description, target, measure in BADGES:
        current = measure(inputs)
        result.append(
            BadgeOut(
                id=badge_id,
                title=title,
                description=description,
                target=target,
                current=current,
                earned=current is not None and current >= target,
            )
        )
    return result


def earned_first(badges: list[BadgeOut]) -> list[BadgeOut]:
    """Earned badges first, then the closest to being earned."""
    return sorted(badges, key=lambda b: (not b.earned, -((b.current or 0) / b.target)))

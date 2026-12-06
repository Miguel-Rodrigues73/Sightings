import os
from datetime import datetime, timezone

os.environ["INTERNAL_TOKEN"] = "test-internal"

from fastapi.testclient import TestClient  # noqa: E402

from app import main  # noqa: E402
from app.main import app, last_months  # noqa: E402
from common.auth import create_token  # noqa: E402

ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}


def sighting(id_, category, source, created, views=0, likes=0, comments=0, ratings=0, avg=0.0, popularity=0):
    return {
        "id": id_, "title": f"S{id_}", "category": category, "source": source, "created_at": created,
        "thumb_url": f"/media/{id_}.jpg", "view_count": views, "like_count": likes, "comment_count": comments,
        "rating_count": ratings, "rating_avg": avg, "popularity": popularity,
    }


SIGHTINGS = [
    sighting(1, "BIRD", "LIVE", "2026-12-01T10:00:00Z", views=10, likes=2, comments=1, ratings=2, avg=4.5, popularity=30),
    sighting(2, "BIRD", "IMPORTED", "2026-11-20T10:00:00Z", views=4, ratings=1, avg=3.0, popularity=9),
    sighting(3, "FUNGI", "LIVE", "2026-10-02T10:00:00Z", views=1, popularity=50),
]


def fake_services(sightings_up=True, engagement_up=True):
    def fake_get(base_url, path, params=None):
        if path == "/internal/sightings":
            assert params == {"author_id": 1}
            return SIGHTINGS if sightings_up else None
        if not engagement_up:
            return None
        if path == "/internal/engagement/histogram":
            assert params == {"sighting_ids": "1,2,3"}
            return {"histogram": [0, 0, 0, 1, 1, 1], "total": 3}
        if path == "/internal/engagement/users/1/given":
            return {"likes": 5, "ratings": 4, "comments": 3}
        raise AssertionError(path)

    return fake_get


def test_last_months_wraps_the_year():
    assert last_months(datetime(2026, 2, 10, tzinfo=timezone.utc), 4) == ["2025-11", "2025-12", "2026-01", "2026-02"]


def test_full_dashboard(monkeypatch):
    monkeypatch.setattr(main, "internal_get", fake_services())
    monkeypatch.setattr(main, "utcnow", lambda: datetime(2026, 12, 6, tzinfo=timezone.utc))
    with TestClient(app) as client:
        assert client.get("/stats/me").status_code == 401
        stats = client.get("/stats/me", headers=ANA).json()

    assert stats["partial"] is False and stats["unavailable"] == []
    assert stats["totals"] == {"sightings": 3, "live": 2, "imported": 1, "views": 15, "likes": 2, "comments": 1,
                               "ratings": 3, "avg_rating": 4.0}
    assert stats["per_category"] == [{"category": "BIRD", "count": 2}, {"category": "FUNGI", "count": 1}]
    assert [m["month"] for m in stats["per_month"]] == ["2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12"]
    assert [m["count"] for m in stats["per_month"]] == [0, 0, 0, 1, 1, 1]
    assert [s["id"] for s in stats["top_sightings"]] == [3, 1, 2]
    assert stats["rating_histogram"] == [0, 0, 0, 1, 1, 1]
    assert stats["given"] == {"likes": 5, "ratings": 4, "comments": 3}


def test_engagement_down_gives_a_partial_dashboard(monkeypatch):
    monkeypatch.setattr(main, "internal_get", fake_services(engagement_up=False))
    with TestClient(app) as client:
        stats = client.get("/stats/me", headers=ANA).json()
    assert stats["partial"] is True and stats["unavailable"] == ["engagement"]
    assert stats["totals"]["likes"] == 2  # counters kept by sightings-service still work
    assert stats["rating_histogram"] is None and stats["given"] is None


def test_sightings_down_still_answers(monkeypatch):
    monkeypatch.setattr(main, "internal_get", fake_services(sightings_up=False))
    with TestClient(app) as client:
        stats = client.get("/stats/me", headers=ANA).json()
    assert stats["unavailable"] == ["sightings"]
    assert stats["totals"] is None and stats["rating_histogram"] is None and stats["top_sightings"] == []
    assert stats["given"] == {"likes": 5, "ratings": 4, "comments": 3}

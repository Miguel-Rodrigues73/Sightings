import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/engagement-test.db"
os.environ["INTERNAL_TOKEN"] = "test-internal"
os.environ["SIGHTINGS_URL"] = ""  # sightings-service "down": interactions must still work

from fastapi.testclient import TestClient  # noqa: E402

from app.main import app  # noqa: E402
from common.auth import create_token  # noqa: E402

ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}
RUI = {"Authorization": f"Bearer {create_token(2, 'rui')}"}
INTERNAL = {"X-Internal-Token": "test-internal"}


def test_comments_ratings_likes_and_histogram():
    with TestClient(app) as client:
        # visitors can read, not write
        assert client.get("/engagement/sightings/5").json()["liked_by_me"] is None
        assert client.post("/engagement/sightings/5/comments", json={"text": "hi"}).status_code == 401

        # comments, oldest first
        first = client.post("/engagement/sightings/5/comments", json={"text": "Beautiful!"}, headers=RUI)
        assert first.status_code == 201 and first.json()["author_username"] == "rui"
        client.post("/engagement/sightings/5/comments", json={"text": "Where was this?"}, headers=ANA)
        assert [c["text"] for c in client.get("/engagement/sightings/5/comments").json()] == ["Beautiful!", "Where was this?"]
        assert client.post("/engagement/sightings/5/comments", json={"text": "   "}, headers=ANA).status_code == 422

        # only the author deletes a comment
        comment_id = first.json()["id"]
        assert client.delete(f"/engagement/comments/{comment_id}", headers=ANA).status_code == 403
        assert client.delete(f"/engagement/comments/{comment_id}", headers=RUI).status_code == 204

        # ratings 0..5, re-rating replaces
        assert client.put("/engagement/sightings/5/rating", json={"stars": 6}, headers=ANA).status_code == 422
        client.put("/engagement/sightings/5/rating", json={"stars": 3}, headers=ANA)
        summary = client.put("/engagement/sightings/5/rating", json={"stars": 5}, headers=ANA).json()
        assert summary["my_rating"] == 5 and summary["rating_count"] == 1
        summary = client.put("/engagement/sightings/5/rating", json={"stars": 0}, headers=RUI).json()
        assert summary["rating_count"] == 2 and summary["rating_avg"] == 2.5 and summary["my_rating"] == 0

        # likes are idempotent
        client.put("/engagement/sightings/5/like", headers=ANA)
        summary = client.put("/engagement/sightings/5/like", headers=ANA).json()
        assert summary["like_count"] == 1 and summary["liked_by_me"] is True
        assert client.delete("/engagement/sightings/5/like", headers=ANA).json()["like_count"] == 0

        summary = client.get("/engagement/sightings/5", headers=ANA).json()
        assert summary == {"sighting_id": 5, "comment_count": 1, "like_count": 0, "rating_count": 2,
                           "rating_avg": 2.5, "my_rating": 5, "liked_by_me": False,
                           "report_counts": {}, "my_report": None}

        # histogram for the dashboard (internal only)
        assert client.get("/internal/engagement/histogram", params={"sighting_ids": "5"}).status_code == 403
        histogram = client.get("/internal/engagement/histogram", params={"sighting_ids": "5,9"}, headers=INTERNAL).json()
        assert histogram == {"histogram": [1, 0, 0, 0, 0, 1], "total": 2}

        # what each user gave (internal only): Ana kept a comment and a rating, her like was undone
        assert client.get("/internal/engagement/users/1/given").status_code == 403
        given = client.get("/internal/engagement/users/1/given", headers=INTERNAL).json()
        assert given == {"likes": 0, "ratings": 1, "comments": 1}
        assert client.get("/internal/engagement/users/2/given", headers=INTERNAL).json()["comments"] == 0

        # removing a rating really deletes it (not a 0): counts, average and "given" go back down
        summary = client.delete("/engagement/sightings/5/rating", headers=ANA).json()
        assert summary["my_rating"] is None and summary["rating_count"] == 1 and summary["rating_avg"] == 0
        assert client.delete("/engagement/sightings/5/rating", headers=ANA).status_code == 200  # idempotent
        assert client.get("/internal/engagement/users/1/given", headers=INTERNAL).json()["ratings"] == 0


def test_reports_are_anonymous_one_per_person_and_counted_publicly(monkeypatch):
    from app import main

    sent = []
    monkeypatch.setattr(main, "lookup_sighting", lambda sighting_id: ("ok", {"author_id": 3, "title": "Egret"}))
    monkeypatch.setattr(main, "notify", lambda *args: sent.append(args))
    eva = {"Authorization": f"Bearer {create_token(3, 'eva')}"}
    with TestClient(app) as client:
        url = "/engagement/sightings/40/report"
        # not your own sighting, not as a visitor, only known reasons
        assert client.put(url, json={"reason": "SPAM"}, headers=eva).status_code == 403
        assert client.put(url, json={"reason": "SPAM"}).status_code == 401
        assert client.put(url, json={"reason": "UGLY"}, headers=ANA).status_code == 422

        out = client.put(url, json={"reason": "WRONG_LOCATION"}, headers=ANA).json()
        assert out["my_report"] == "WRONG_LOCATION" and out["report_counts"] == {"WRONG_LOCATION": 1}
        # reporting again changes the reason (still one report); the same reason changes nothing
        out = client.put(url, json={"reason": "WRONG_CATEGORY"}, headers=ANA).json()
        assert out["report_counts"] == {"WRONG_CATEGORY": 1}
        client.put(url, json={"reason": "WRONG_CATEGORY"}, headers=ANA)
        client.put(url, json={"reason": "WRONG_LOCATION"}, headers=RUI)

        # everyone sees the counts; only you see your own report
        visitor = client.get("/engagement/sightings/40").json()
        assert visitor["report_counts"] == {"WRONG_CATEGORY": 1, "WRONG_LOCATION": 1}
        assert visitor["my_report"] is None

        # the author is told on every change, never by whom; each text sums up all reports so far
        # (the inbox merges them into one notification)
        assert [args[3] for args in sent] == [
            "Your sighting Egret was reported: wrong location",
            "Your sighting Egret was reported: wrong category",
            "Your sighting Egret was reported by 2 people: wrong location, wrong category",
        ]
        for user_ids, type_, actor_username, text, sighting_id, actor_id in sent:
            assert (user_ids, type_, actor_username, sighting_id, actor_id) == ([3], "REPORT", "Sightings", 40, None)

        # taking it back
        out = client.delete(url, headers=ANA).json()
        assert out["my_report"] is None and out["report_counts"] == {"WRONG_LOCATION": 1}
        assert client.delete(url, headers=ANA).status_code == 200  # idempotent



def test_report_text_sums_up_every_reason():
    from app.main import report_text

    assert report_text("Egret", {"SPAM": 1, "WRONG_LOCATION": 2}) == (
        "Your sighting Egret was reported by 3 people: wrong location (2), spam or not a real sighting"
    )

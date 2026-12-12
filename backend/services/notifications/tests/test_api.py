import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/notifications-test.db"
os.environ["INTERNAL_TOKEN"] = "test-internal"

from fastapi.testclient import TestClient  # noqa: E402

from app.main import app  # noqa: E402
from common.auth import create_token  # noqa: E402

ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}
RUI = {"Authorization": f"Bearer {create_token(2, 'rui')}"}
INTERNAL = {"X-Internal-Token": "test-internal"}


def event(user_ids, type_="LIKE", text="rui liked Robin", sighting_id=7, actor_id=2):
    return {"user_ids": user_ids, "type": type_, "actor_username": "rui", "actor_id": actor_id,
            "text": text, "sighting_id": sighting_id}


def test_events_become_a_private_inbox():
    with TestClient(app) as client:
        assert client.get("/notifications").status_code == 401
        # only other services may create events
        assert client.post("/internal/events", json=event([1])).status_code == 403

        assert client.post("/internal/events", json=event([1, 1]), headers=INTERNAL).json() == {"created": 1, "merged": 0}
        client.post("/internal/events", json=event([1], "FOLLOW", "rui started following you", None), headers=INTERNAL)

        inbox = client.get("/notifications", headers=ANA).json()
        assert [n["type"] for n in inbox] == ["FOLLOW", "LIKE"]  # newest first
        assert inbox[0]["actor_id"] == 2 and inbox[0]["sighting_id"] is None and inbox[0]["read"] is False
        assert client.get("/notifications", headers=RUI).json() == []

        unread = client.get("/notifications/unread-count", headers=ANA).json()
        assert unread == {"count": 2, "latest_id": inbox[0]["id"]}

        # polling: only what is newer than the last id the app has seen
        newer = client.get("/notifications", params={"after_id": inbox[1]["id"]}, headers=ANA).json()
        assert [n["id"] for n in newer] == [inbox[0]["id"]]

        # mark one, then all, as read; other people's are 404
        assert client.post(f"/notifications/{inbox[1]['id']}/read", headers=RUI).status_code == 404
        assert client.post(f"/notifications/{inbox[1]['id']}/read", headers=ANA).status_code == 204
        assert client.get("/notifications/unread-count", headers=ANA).json()["count"] == 1
        assert client.post("/notifications/read", headers=ANA).status_code == 204
        assert client.get("/notifications/unread-count", headers=ANA).json()["count"] == 0


def test_inbox_is_pruned():
    from app import main

    with TestClient(app) as client:
        main.KEEP_PER_USER = 3
        for i in range(5):
            client.post("/internal/events", json=event([9], text=f"event {i}", sighting_id=i), headers=INTERNAL)
        me = {"Authorization": f"Bearer {create_token(9, 'nine')}"}
        texts = [n["text"] for n in client.get("/notifications", headers=me).json()]
        assert texts == ["event 4", "event 3", "event 2"]
        main.KEEP_PER_USER = 200


def test_repeated_reactions_do_not_flood_the_inbox():
    with TestClient(app) as client:
        me = {"Authorization": f"Bearer {create_token(20, 'twenty')}"}
        rate = lambda stars: event([20], "RATING", f"rui rated Robin {stars}★", sighting_id=40)  # noqa: E731
        # rating, re-rating, removing and rating again: one notification, with the latest stars
        assert client.post("/internal/events", json=rate(5), headers=INTERNAL).json() == {"created": 1, "merged": 0}
        for stars in (1, 3, 4):
            assert client.post("/internal/events", json=rate(stars), headers=INTERNAL).json() == {"created": 0, "merged": 1}
        # like/unlike/like and follow/unfollow/follow: one each
        for _ in range(3):
            client.post("/internal/events", json=event([20], "LIKE", sighting_id=40), headers=INTERNAL)
            client.post("/internal/events", json=event([20], "FOLLOW", "rui started following you", None), headers=INTERNAL)
        # someone else, another sighting, or a comment is still a new notification
        client.post("/internal/events", json=event([20], "LIKE", sighting_id=40, actor_id=3), headers=INTERNAL)
        client.post("/internal/events", json=event([20], "LIKE", sighting_id=41), headers=INTERNAL)
        client.post("/internal/events", json=event([20], "COMMENT", "rui: nice", sighting_id=40), headers=INTERNAL)
        client.post("/internal/events", json=event([20], "COMMENT", "rui: really nice", sighting_id=40), headers=INTERNAL)

        inbox = client.get("/notifications", headers=me).json()
        assert [n["type"] for n in inbox].count("RATING") == 1
        assert next(n for n in inbox if n["type"] == "RATING")["text"] == "rui rated Robin 4★"
        assert [n["type"] for n in inbox].count("FOLLOW") == 1
        assert [n["type"] for n in inbox].count("LIKE") == 3  # rui on 40, actor 3 on 40, rui on 41
        assert [n["type"] for n in inbox].count("COMMENT") == 2

        # after the window, the same reaction is news again
        from app import main
        main.COLLAPSE_WINDOW = main.timedelta(seconds=0)
        assert client.post("/internal/events", json=rate(2), headers=INTERNAL).json() == {"created": 1, "merged": 0}
        main.COLLAPSE_WINDOW = main.timedelta(hours=24)


def test_anonymous_reports_merge_per_sighting():
    with TestClient(app) as client:
        me = {"Authorization": f"Bearer {create_token(21, 'twentyone')}"}

        def report(sighting_id, reason):
            body = event([21], "REPORT", f"Your sighting Robin was reported: {reason}", sighting_id, actor_id=None)
            return client.post("/internal/events", json={**body, "actor_username": "Sightings"}, headers=INTERNAL).json()

        # two people report the same sighting: one notification, with the latest reason
        assert report(50, "wrong location") == {"created": 1, "merged": 0}
        assert report(50, "wrong category") == {"created": 0, "merged": 1}
        # another sighting is news
        assert report(51, "spam or not a real sighting") == {"created": 1, "merged": 0}

        inbox = client.get("/notifications", headers=me).json()
        reports = [n for n in inbox if n["type"] == "REPORT"]
        assert len(reports) == 2
        assert all(n["actor_id"] is None for n in reports)  # nobody's profile to open
        assert next(n for n in reports if n["sighting_id"] == 50)["text"].endswith("wrong category")


import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/messages-test.db"
os.environ["INTERNAL_TOKEN"] = "test-internal"
os.environ["USERS_URL"] = ""  # users- and sightings-service "down": messaging must still work
os.environ["SIGHTINGS_URL"] = ""

from fastapi.testclient import TestClient  # noqa: E402

from app import main  # noqa: E402
from app.main import app  # noqa: E402
from common.auth import create_token  # noqa: E402

ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}
RUI = {"Authorization": f"Bearer {create_token(2, 'rui')}"}
MARTA = {"Authorization": f"Bearer {create_token(3, 'marta')}"}


def test_chat_conversations_and_unread():
    with TestClient(app) as client:
        assert client.get("/messages/conversations").status_code == 401
        assert client.post("/messages/with/1", json={"body": "hi me"}, headers=ANA).status_code == 422
        assert client.post("/messages/with/2", json={"body": "   "}, headers=ANA).status_code == 422

        first = client.post("/messages/with/2", json={"body": " Hi Rui! ", "recipient_username": "rui"}, headers=ANA)
        assert first.status_code == 201 and first.json()["body"] == "Hi Rui!"
        shared = client.post("/messages/with/2", json={"sighting_id": 7}, headers=ANA).json()
        assert shared["sighting_id"] == 7 and shared["sighting_title"] is None  # sightings down: no title
        client.post("/messages/with/1", json={"body": "hello from marta"}, headers=MARTA)

        # Rui sees one conversation with two unread messages
        assert client.get("/messages/unread-count", headers=RUI).json() == {"count": 2}
        (conv,) = client.get("/messages/conversations", headers=RUI).json()
        assert conv["user_id"] == 1 and conv["username"] == "ana" and conv["unread"] == 2
        assert conv["last_body"] == "Shared: a sighting" and conv["last_from_me"] is False

        # Ana's list: newest conversation first, names as she sent them
        convs = client.get("/messages/conversations", headers=ANA).json()
        assert [(c["username"], c["unread"]) for c in convs] == [("marta", 1), ("rui", 0)]

        # opening the chat returns oldest first and marks them read
        chat = client.get("/messages/with/1", headers=RUI).json()
        assert [m["body"] for m in chat] == ["Hi Rui!", ""] and all(m["read"] for m in chat)
        assert client.get("/messages/unread-count", headers=RUI).json() == {"count": 0}

        # polling for newer messages only
        reply = client.post("/messages/with/1", json={"body": "Thanks!"}, headers=RUI).json()
        newer = client.get("/messages/with/2", params={"after_id": chat[-1]["id"]}, headers=ANA).json()
        assert [m["id"] for m in newer] == [reply["id"]]

        # third parties see nothing
        assert client.get("/messages/with/1", headers=MARTA).json()[0]["body"] == "hello from marta"
        assert len(client.get("/messages/with/2", headers=MARTA).json()) == 0


def test_lookups_when_services_are_up(monkeypatch):
    def fake_lookup(base_url, path):
        if path == "/users/99":
            return "missing", None
        if path.startswith("/users/"):
            return "ok", {"username": "rui.real"}
        if path == "/internal/sightings/404":
            return "missing", None
        return "ok", {"id": 5, "author_id": 2, "title": "Robin"}

    monkeypatch.setattr(main, "internal_lookup", fake_lookup)
    with TestClient(app) as client:
        assert client.post("/messages/with/99", json={"body": "hi"}, headers=ANA).status_code == 404
        assert client.post("/messages/with/2", json={"sighting_id": 404}, headers=ANA).status_code == 404
        sent = client.post("/messages/with/4", json={"body": "look", "sighting_id": 5}, headers=ANA).json()
        assert sent["sighting_title"] == "Robin"
        conv = next(c for c in client.get("/messages/conversations", headers=ANA).json() if c["user_id"] == 4)
        assert conv["username"] == "rui.real" and conv["last_body"] == "Shared: Robin · look"

import os
import tempfile

# Configure before the app (and its database engine) is imported.
_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/users-test.db"
os.environ["INTERNAL_TOKEN"] = "test-internal"
os.environ["AVATAR_DIR"] = f"{_tmp}/avatars"

from fastapi.testclient import TestClient  # noqa: E402

from app.main import app  # noqa: E402

INTERNAL = {"X-Internal-Token": "test-internal"}


def register(client: TestClient, username: str, interests=None) -> dict:
    response = client.post(
        "/auth/register",
        json={"username": username, "password": "secret123", "bio": "hi", "interests": interests or []},
    )
    assert response.status_code == 201, response.text
    return response.json()


def auth(token: str) -> dict:
    return {"Authorization": f"Bearer {token}"}


def test_register_login_profile_follow_and_internal_context():
    with TestClient(app) as client:
        ana = register(client, "ana", ["BIRD", "PLANT"])
        rui = register(client, "rui")
        assert ana["user"]["interests"] == ["BIRD", "PLANT"]

        # duplicate usernames are rejected case-insensitively
        assert client.post("/auth/register", json={"username": "ANA", "password": "secret123"}).status_code == 409

        login = client.post("/auth/login", json={"username": "ana", "password": "secret123"})
        assert login.status_code == 200
        assert client.post("/auth/login", json={"username": "ana", "password": "nope123"}).status_code == 401

        # profile and edit
        me = client.get("/users/me", headers=auth(ana["token"])).json()
        assert me["username"] == "ana" and me["created_at"].endswith(("Z", "+00:00"))
        updated = client.patch("/users/me", json={"bio": "birder", "interests": ["FUNGI"]}, headers=auth(ana["token"]))
        assert updated.json()["bio"] == "birder" and updated.json()["interests"] == ["FUNGI"]
        assert client.get("/users/me").status_code == 401

        # follow graph
        rui_id, ana_id = rui["user"]["id"], ana["user"]["id"]
        assert client.post(f"/users/{rui_id}/follow", headers=auth(ana["token"])).status_code == 204
        assert client.post(f"/users/{ana_id}/follow", headers=auth(ana["token"])).status_code == 400
        profile = client.get(f"/users/{rui_id}", headers=auth(ana["token"])).json()
        assert profile["followers_count"] == 1 and profile["is_following"] is True
        assert client.get(f"/users/{rui_id}").json()["is_following"] is None  # visitor
        assert [u["username"] for u in client.get(f"/users/{rui_id}/followers").json()] == ["ana"]

        # search
        assert [u["username"] for u in client.get("/users", params={"q": "ru"}).json()] == ["rui"]

        # internal endpoints need the internal token
        assert client.get(f"/internal/users/{ana_id}/feed-context").status_code == 403
        context = client.get(f"/internal/users/{ana_id}/feed-context", headers=INTERNAL).json()
        assert context == {"interests": ["FUNGI"], "following_ids": [rui_id]}
        assert client.get(f"/internal/users/{rui_id}/follower-ids", headers=INTERNAL).json() == [ana_id]

        # unfollow
        assert client.delete(f"/users/{rui_id}/follow", headers=auth(ana["token"])).status_code == 204
        assert client.get(f"/users/{rui_id}").json()["followers_count"] == 0

        assert client.get("/health").json()["status"] == "ok"


def test_profile_photo():
    import io

    from PIL import Image

    def jpeg(width, height):
        buffer = io.BytesIO()
        Image.new("RGB", (width, height), (40, 120, 60)).save(buffer, "JPEG")
        return buffer.getvalue()

    with TestClient(app) as client:
        token = client.post("/auth/register", json={"username": "photo", "password": "secret123"}).json()["token"]
        user_id = client.get("/users/me", headers=auth(token)).json()["id"]
        assert client.get(f"/users/{user_id}/avatar").status_code == 404  # no photo: app shows initials
        assert client.put("/users/me/avatar", files={"photo": ("a.jpg", jpeg(800, 400), "image/jpeg")}).status_code == 401
        bad = client.put("/users/me/avatar", files={"photo": ("a.txt", b"not an image", "text/plain")}, headers=auth(token))
        assert bad.status_code == 422

        ok = client.put("/users/me/avatar", files={"photo": ("a.jpg", jpeg(800, 400), "image/jpeg")}, headers=auth(token))
        assert ok.status_code == 204
        photo = client.get(f"/users/{user_id}/avatar")
        assert photo.status_code == 200 and photo.headers["content-type"] == "image/jpeg"
        assert Image.open(io.BytesIO(photo.content)).size == (320, 320)  # cropped to a square

        assert client.delete("/users/me/avatar", headers=auth(token)).status_code == 204
        assert client.get(f"/users/{user_id}/avatar").status_code == 404

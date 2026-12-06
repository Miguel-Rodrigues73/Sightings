import io
import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/sightings-test.db"
os.environ["MEDIA_DIR"] = f"{_tmp}/media"
os.environ["INTERNAL_TOKEN"] = "test-internal"
os.environ["USERS_URL"] = ""  # users-service "down": feed must degrade, not fail

from fastapi.testclient import TestClient  # noqa: E402
from PIL import Image  # noqa: E402

from app.main import app  # noqa: E402
from common.auth import create_token  # noqa: E402

INTERNAL = {"X-Internal-Token": "test-internal"}
ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}
RUI = {"Authorization": f"Bearer {create_token(2, 'rui')}"}


def jpeg_bytes() -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", (2000, 1200), (40, 120, 60)).save(buffer, "JPEG")
    return buffer.getvalue()


def post_sighting(client: TestClient, headers: dict, title: str, category: str = "BIRD", **extra) -> dict:
    data = {"title": title, "category": category, "source": "LIVE", **{k: str(v) for k, v in extra.items()}}
    response = client.post(
        "/sightings", data=data, files={"photo": ("p.jpg", jpeg_bytes(), "image/jpeg")}, headers=headers
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_publish_browse_sort_feed_and_counters():
    with TestClient(app) as client:
        assert len(client.get("/categories").json()) == 7

        # publishing needs a login and a valid category
        files = {"photo": ("p.jpg", jpeg_bytes(), "image/jpeg")}
        assert client.post("/sightings", data={"title": "x", "category": "BIRD", "source": "LIVE"}, files=files).status_code == 401
        bad = client.post("/sightings", data={"title": "x", "category": "DRAGON", "source": "LIVE"}, files=files, headers=ANA)
        assert bad.status_code == 422

        robin = post_sighting(client, ANA, "European robin", latitude=41.15, longitude=-8.61, heading_deg=270)
        oak = post_sighting(client, RUI, "Cork oak", category="PLANT")
        assert robin["author_username"] == "ana" and robin["heading_deg"] == 270
        assert robin["photo_url"].startswith("/media/") and robin["created_at"].endswith(("Z", "+00:00"))

        # photo and thumbnail are served and resized
        thumb = Image.open(io.BytesIO(client.get(robin["thumb_url"]).content))
        assert max(thumb.size) == 480

        # views + engagement counters drive sorting
        for _ in range(3):
            assert client.post(f"/sightings/{oak['id']}/views").status_code == 204
        counters = {"comment_count": 2, "like_count": 1, "rating_count": 2, "rating_sum": 9}
        assert client.put(f"/internal/sightings/{robin['id']}/counters", json=counters).status_code == 403
        assert client.put(f"/internal/sightings/{robin['id']}/counters", json=counters, headers=INTERNAL).status_code == 204

        def titles(**params):
            return [s["title"] for s in client.get("/sightings", params=params).json()["items"]]

        assert titles(sort="views") == ["Cork oak", "European robin"]
        assert titles(sort="rating") == ["European robin", "Cork oak"]
        assert titles(sort="recent") == ["Cork oak", "European robin"]
        assert titles(category="PLANT") == ["Cork oak"]
        assert titles(q="robin") == ["European robin"]
        assert titles(author_id=2) == ["Cork oak"]
        assert client.get(f"/sightings/{robin['id']}").json()["rating_avg"] == 4.5

        # paging
        page = client.get("/sightings", params={"size": 1}).json()
        assert len(page["items"]) == 1 and page["has_more"] is True

        # visitors and (with users-service down) logged-in users both get the popular feed
        assert client.get("/feed").json()["personalized"] is False
        feed = client.get("/feed", headers=ANA).json()
        assert feed["personalized"] is False and feed["items"][0]["title"] == "European robin"

        # only the author can delete
        assert client.delete(f"/sightings/{oak['id']}", headers=ANA).status_code == 403
        assert client.delete(f"/sightings/{oak['id']}", headers=RUI).status_code == 204
        assert client.get(f"/sightings/{oak['id']}").status_code == 404


def test_nearby_sort():
    with TestClient(app) as client:
        here = (41.1496, -8.6109)  # Porto
        post_sighting(client, ANA, "Far: Lisbon gull", latitude=38.7223, longitude=-9.1393)
        post_sighting(client, ANA, "Near: Serralves owl", latitude=41.1597, longitude=-8.6596)
        post_sighting(client, ANA, "Nearest: Clerigos pigeon", latitude=41.1456, longitude=-8.6145)
        post_sighting(client, ANA, "No location: imported fern")

        assert client.get("/sightings", params={"sort": "nearby"}).status_code == 422
        page = client.get("/sightings", params={"sort": "nearby", "lat": here[0], "lng": here[1]}).json()
        titles = [s["title"] for s in page["items"] if s["title"].split(":")[0] in ("Far", "Near", "Nearest", "No location")]
        assert titles == ["Nearest: Clerigos pigeon", "Near: Serralves owl", "Far: Lisbon gull"]

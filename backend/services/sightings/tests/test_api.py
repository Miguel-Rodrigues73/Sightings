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



def test_map_area():
    with TestClient(app) as client:
        # Madeira, far from the other tests' sightings
        post_sighting(client, ANA, "Map: Funchal petrel", latitude=32.65, longitude=-16.91)
        post_sighting(client, ANA, "Map: Laurel forest moss", "PLANT", latitude=32.76, longitude=-16.95)
        post_sighting(client, ANA, "Map: Porto Santo lizard", "HERP", latitude=33.07, longitude=-16.34)
        post_sighting(client, ANA, "Map: imported, no location")
        box = {"south": 32.6, "west": -17.3, "north": 32.9, "east": -16.6}  # Madeira only

        area = client.get("/sightings/area", params=box).json()
        assert sorted(s["title"] for s in area["items"]) == ["Map: Funchal petrel", "Map: Laurel forest moss"]
        assert area["truncated"] is False
        plants = client.get("/sightings/area", params={**box, "category": "PLANT"}).json()["items"]
        assert [s["title"] for s in plants] == ["Map: Laurel forest moss"]
        # more than the limit: the most popular are sent, and the answer says so
        assert client.get("/sightings/area", params={**box, "limit": 1}).json()["truncated"] is True
        assert client.get("/sightings/area", params={**box, "south": 33, "north": 32}).status_code == 422
        # not read as a sighting id
        assert client.get("/sightings/area").status_code == 422

        # a box across the 180° meridian
        post_sighting(client, ANA, "Map: Fiji east", latitude=-17.0, longitude=179.5)
        post_sighting(client, ANA, "Map: Fiji west", latitude=-17.0, longitude=-179.5)
        fiji = client.get("/sightings/area", params={"south": -18, "west": 179, "north": -16, "east": -179}).json()
        assert sorted(s["title"] for s in fiji["items"]) == ["Map: Fiji east", "Map: Fiji west"]

def test_sound_recording():
    from app.media import MEDIA_DIR

    sound = b"\x00\x00\x00\x18ftypM4A " + b"\x00" * 2000  # an .m4a header and some bytes
    with TestClient(app) as client:
        files = {"photo": ("p.jpg", jpeg_bytes(), "image/jpeg"), "audio": ("song.m4a", sound, "audio/mp4")}
        data = {"title": "Blackbird singing", "category": "BIRD", "source": "LIVE"}
        created = client.post("/sightings", data=data, files=files, headers=ANA)
        assert created.status_code == 201, created.text
        audio_url = created.json()["audio_url"]
        assert audio_url.endswith(".m4a")
        assert client.get(audio_url).content == sound  # served like the photos

        # no sound: audio_url is null
        assert post_sighting(client, ANA, "Silent fern")["audio_url"] is None

        # not a sound file: rejected, and the photo isn't left behind
        before = set(MEDIA_DIR.iterdir())
        files = {"photo": ("p.jpg", jpeg_bytes(), "image/jpeg"), "audio": ("notes.txt", b"hello", "text/plain")}
        assert client.post("/sightings", data=data, files=files, headers=ANA).status_code == 422
        assert set(MEDIA_DIR.iterdir()) == before

        # deleting the sighting deletes the sound too
        name = audio_url.rsplit("/", 1)[1]
        assert client.delete(f"/sightings/{created.json()['id']}", headers=ANA).status_code == 204
        assert not (MEDIA_DIR / name).exists()


def test_new_optional_column_is_added_to_an_old_database(tmp_path):
    from sqlalchemy import create_engine, inspect, text

    from common.db import add_missing_optional_columns

    old = create_engine(f"sqlite:///{tmp_path}/old.db")
    with old.begin() as conn:  # a sightings table from before sounds existed
        conn.execute(text("CREATE TABLE sightings (id INTEGER PRIMARY KEY, title VARCHAR NOT NULL, photo_path VARCHAR)"))
        conn.execute(text("INSERT INTO sightings (id, title, photo_path) VALUES (1, 'Robin', 'a.jpg')"))
    added = add_missing_optional_columns(old)
    assert "sightings.audio_path" in added
    assert "audio_path" in {c["name"] for c in inspect(old).get_columns("sightings")}
    with old.connect() as conn:  # existing rows are kept, with no sound
        assert conn.execute(text("SELECT title, audio_path FROM sightings")).one() == ("Robin", None)
    assert add_missing_optional_columns(old) == []  # running again changes nothing

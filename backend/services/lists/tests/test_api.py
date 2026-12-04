import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/lists-test.db"

from fastapi.testclient import TestClient  # noqa: E402

from app.main import app  # noqa: E402
from common.auth import create_token  # noqa: E402

ANA = {"Authorization": f"Bearer {create_token(1, 'ana')}"}
RUI = {"Authorization": f"Bearer {create_token(2, 'rui')}"}


def test_lists_are_private_named_and_hold_sightings():
    with TestClient(app) as client:
        assert client.get("/lists").status_code == 401

        birds = client.post("/lists", json={"name": "  Birds to find "}, headers=ANA).json()
        assert birds["name"] == "Birds to find" and birds["item_count"] == 0
        assert client.post("/lists", json={"name": "birds to find"}, headers=ANA).status_code == 409
        assert client.post("/lists", json={"name": "   "}, headers=ANA).status_code == 422
        trip = client.post("/lists", json={"name": "Gerês trip"}, headers=ANA).json()

        for sighting in (7, 9, 7):  # adding twice is harmless
            assert client.put(f"/lists/{birds['id']}/items/{sighting}", headers=ANA).status_code == 204
        assert client.get(f"/lists/{birds['id']}", headers=ANA).json()["sighting_ids"] == [9, 7]

        # the picker marks which lists contain a sighting
        marks = {lst["name"]: lst["contains"] for lst in client.get("/lists", params={"sighting_id": 7}, headers=ANA).json()}
        assert marks == {"Birds to find": True, "Gerês trip": False}

        # other users can't see or change them
        assert client.get(f"/lists/{birds['id']}", headers=RUI).status_code == 404
        assert client.put(f"/lists/{birds['id']}/items/1", headers=RUI).status_code == 404
        assert client.get("/lists", headers=RUI).json() == []

        # rename, remove an item, delete a list
        assert client.patch(f"/lists/{trip['id']}", json={"name": "Gerês 2027"}, headers=ANA).json()["name"] == "Gerês 2027"
        client.delete(f"/lists/{birds['id']}/items/9", headers=ANA)
        assert client.get(f"/lists/{birds['id']}", headers=ANA).json()["sighting_ids"] == [7]
        assert client.delete(f"/lists/{birds['id']}", headers=ANA).status_code == 204
        assert [lst["name"] for lst in client.get("/lists", headers=ANA).json()] == ["Gerês 2027"]

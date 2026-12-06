"""Fill the backend with demo users and sightings, through the gateway like the app does.

Usage (backend running):  python scripts/seed.py [--base http://localhost:8080]
Needs: pip install httpx pillow

Re-running is safe for users (it logs in if they exist) but adds the sightings again.
Placeholder images are generated; replace them with real photos before recording the demo.
"""
import argparse
import io
import random

import httpx
from PIL import Image, ImageDraw

PASSWORD = "password123"

USERS = [
    ("ana_birds", "Birdwatcher from Porto. Mostly estuaries and coastal walks.", ["BIRD", "HERP"]),
    ("rui.trails", "Weekend hiker in Gerês. Plants and the occasional deer.", ["PLANT", "MAMMAL"]),
    ("marta_fungi", "Mushroom hunter. Never eat what you can't identify!", ["FUNGI", "PLANT"]),
    ("tiago_wild", "Macro photography: insects up close.", ["INSECT", "BIRD"]),
]

FOLLOWS = [("ana_birds", "tiago_wild"), ("rui.trails", "marta_fungi"), ("tiago_wild", "ana_birds"),
           ("marta_fungi", "rui.trails"), ("marta_fungi", "ana_birds")]

# (author, title, category, description, latitude, longitude)
SIGHTINGS = [
    ("ana_birds", "Little egret fishing", "BIRD", "Low tide at the Douro estuary.", 41.142, -8.664),
    ("ana_birds", "European robin", "BIRD", "Very curious, came within 2 m.", 41.158, -8.629),
    ("ana_birds", "Iberian green frog", "HERP", "Small pond next to the trail.", 41.170, -8.600),
    ("rui.trails", "Cork oak", "PLANT", "Bark recently harvested — the number marks the year.", 41.727, -8.155),
    ("rui.trails", "Roe deer at dawn", "MAMMAL", "Two of them crossing the forest road.", 41.760, -8.140),
    ("rui.trails", "Wild foxglove", "PLANT", "Whole slope covered in purple.", 41.735, -8.170),
    ("marta_fungi", "Fly agaric", "FUNGI", "Under birches. Toxic!", 41.420, -8.300),
    ("marta_fungi", "Chanterelles", "FUNGI", "Small group on mossy ground.", 41.430, -8.310),
    ("marta_fungi", "Turkey tail", "FUNGI", "On a fallen oak branch.", 41.425, -8.305),
    ("tiago_wild", "Swallowtail butterfly", "INSECT", "Feeding on lavender.", 41.180, -8.680),
    ("tiago_wild", "Seven-spot ladybird", "INSECT", "Lots of them on the nettles.", 41.181, -8.682),
    ("tiago_wild", "Hoopoe", "BIRD", "Heard it before seeing it.", 41.190, -8.690),
]

COLORS = {"BIRD": (52, 101, 164), "PLANT": (78, 154, 6), "FUNGI": (143, 89, 2), "INSECT": (196, 160, 0),
          "MAMMAL": (117, 80, 123), "HERP": (32, 150, 120), "OTHER": (110, 110, 110)}


def placeholder(title: str, category: str) -> bytes:
    image = Image.new("RGB", (1200, 900), COLORS[category])
    draw = ImageDraw.Draw(image)
    for i in range(0, 900, 6):  # simple vertical gradient
        shade = int(60 * i / 900)
        draw.line([(0, i), (1200, i)], fill=tuple(max(0, c - shade) for c in COLORS[category]))
    draw.text((60, 780), f"{title} · {category}", fill=(255, 255, 255))
    buffer = io.BytesIO()
    image.save(buffer, "JPEG", quality=85)
    return buffer.getvalue()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://localhost:8080")
    args = parser.parse_args()
    api = httpx.Client(base_url=args.base, timeout=15)

    tokens: dict[str, str] = {}
    ids: dict[str, int] = {}
    for username, bio, interests in USERS:
        response = api.post("/api/auth/register",
                            json={"username": username, "password": PASSWORD, "bio": bio, "interests": interests})
        if response.status_code == 409:
            response = api.post("/api/auth/login", json={"username": username, "password": PASSWORD})
        response.raise_for_status()
        tokens[username] = response.json()["token"]
        ids[username] = response.json()["user"]["id"]
        print(f"user   {username:12} id={ids[username]}")

    def auth(username: str) -> dict:
        return {"Authorization": f"Bearer {tokens[username]}"}

    for follower, followee in FOLLOWS:
        api.post(f"/api/users/{ids[followee]}/follow", headers=auth(follower)).raise_for_status()
    print(f"follows {len(FOLLOWS)}")

    random.seed(7)
    sighting_ids: dict[str, int] = {}
    for author, title, category, description, lat, lng in SIGHTINGS:
        response = api.post(
            "/api/sightings",
            headers=auth(author),
            data={
                "title": title, "category": category, "description": description, "source": "LIVE",
                "latitude": str(lat), "longitude": str(lng),
                "heading_deg": str(random.randint(0, 359)), "light_lux": str(random.randint(800, 40000)),
            },
            files={"photo": (f"{category.lower()}.jpg", placeholder(title, category), "image/jpeg")},
        )
        response.raise_for_status()
        sighting_id = response.json()["id"]
        for _ in range(random.randint(0, 25)):
            api.post(f"/api/sightings/{sighting_id}/views")
        engage(api, auth, sighting_id, author)
        sighting_ids[title] = sighting_id
        print(f"sighting {title}")

    send_messages(api, auth, ids, sighting_ids)
    print(f"\nDone. Every demo user's password is '{PASSWORD}'.")


COMMENTS = ["Great find!", "Where exactly was this?", "Beautiful light in this one.",
            "I saw one of these last week too.", "Lovely photo!", "Didn't know these lived around here."]


def engage(api: httpx.Client, auth, sighting_id: int, author: str) -> None:
    """Other demo users rate, like and comment, so sorting by rating/interactions has data.
    Skipped quietly if engagement-service isn't running."""
    others = [name for name, _, _ in USERS if name != author]
    for username in random.sample(others, k=random.randint(1, len(others))):
        response = api.put(f"/api/engagement/sightings/{sighting_id}/rating",
                           json={"stars": random.choice([3, 4, 4, 5, 5])}, headers=auth(username))
        if response.status_code == 503:
            return
        if random.random() < 0.6:
            api.put(f"/api/engagement/sightings/{sighting_id}/like", headers=auth(username))
        if random.random() < 0.4:
            api.post(f"/api/engagement/sightings/{sighting_id}/comments",
                     json={"text": random.choice(COMMENTS)}, headers=auth(username))


# (sender, recipient, text, title of a sighting to share or None)
MESSAGES = [
    ("ana_birds", "tiago_wild", "Your hoopoe photo is amazing. Where was it?", None),
    ("tiago_wild", "ana_birds", "Thanks! Near the dunes north of Matosinhos, early morning.", None),
    ("ana_birds", "tiago_wild", "", "Little egret fishing"),
    ("rui.trails", "marta_fungi", "Found these on the Gerês trail, you'll like them", "Wild foxglove"),
    ("marta_fungi", "rui.trails", "Going back there on Sunday?", None),
]


def send_messages(api: httpx.Client, auth, ids: dict[str, int], sighting_ids: dict[str, int]) -> None:
    """A few conversations so the inbox isn't empty. Skipped if messages-service isn't running."""
    for sender, recipient, text, shared in MESSAGES:
        body = {"body": text, "sighting_id": sighting_ids.get(shared) if shared else None}
        response = api.post(f"/api/messages/with/{ids[recipient]}", json=body, headers=auth(sender))
        if response.status_code == 503:
            print("messages-service not running: no demo messages")
            return
        response.raise_for_status()
    print(f"messages {len(MESSAGES)}")


if __name__ == "__main__":
    main()

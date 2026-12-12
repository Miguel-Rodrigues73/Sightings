"""Fill the backend with demo users and sightings, through the gateway like the app does.

Usage (backend running):  python scripts/seed.py [--base http://localhost:8080]
Needs: pip install httpx pillow

The sightings use real photos from scripts/demo_photos/ (shared with permission, kept out of git).
A photo that isn't there is replaced by a generated placeholder, so the seed also works from a
fresh clone. Every seeded sighting is IMPORTED with a location set by hand and no sensor data:
only photos taken with the app's camera are LIVE.

Re-running is safe for users (it logs in if they exist) but adds the sightings again.
"""
import argparse
import io
import random
from pathlib import Path

import httpx
from PIL import Image, ImageDraw

PASSWORD = "password123"
PHOTOS = Path(__file__).parent / "demo_photos"

USERS = [
    ("ana_birds", "Birdwatcher from Porto. Mostly estuaries and coastal walks.", ["BIRD", "HERP"]),
    ("rui.trails", "Weekend hiker in Gerês. Plants and the occasional deer.", ["PLANT", "MAMMAL"]),
    ("marta_fungi", "Mushroom hunter. Never eat what you can't identify!", ["FUNGI", "PLANT"]),
    ("tiago_wild", "Macro photography: insects up close.", ["INSECT", "BIRD"]),
    ("ines.travels", "Travelling naturalist: safaris, reefs and tropical gardens.", ["MAMMAL", "BIRD"]),
]

FOLLOWS = [("ana_birds", "tiago_wild"), ("rui.trails", "marta_fungi"), ("tiago_wild", "ana_birds"),
           ("marta_fungi", "rui.trails"), ("marta_fungi", "ana_birds"), ("tiago_wild", "ines.travels"),
           ("ana_birds", "ines.travels"), ("ines.travels", "ana_birds")]

# (photo file, author, title, category, description, latitude, longitude)
SIGHTINGS = [
    # Portugal
    ("p16_mute_swan.jpg", "ana_birds", "Mute swan on its nest", "BIRD",
     "Sitting tight on a nest of twigs by the lake wall. Kept a respectful distance.", 41.1695, -8.6745),
    ("p12_steppe_eagle.jpg", "ana_birds", "Steppe eagle at the falconry", "BIRD",
     "One of the birds at the Falcoaria Real. The yellow gape reaching past the eye gives away a steppe eagle.",
     39.0274, -8.7929),
    ("p13_falconry.jpg", "ana_birds", "Falconry birds on their perches", "BIRD",
     "Late afternoon at the Falcoaria Real: the birds rest on the lawn between flights.", 39.0275, -8.7928),
    ("p11_water_hyacinth.jpg", "rui.trails", "Water hyacinth in an irrigation ditch", "PLANT",
     "Pretty, but invasive: it covers whole ditches in the lezíria and chokes the water.", 38.9850, -8.8050),
    ("p01_pig.jpg", "rui.trails", "Pig on an Alentejo farm", "MAMMAL",
     "Came straight over to say hello. A domestic pig on a small farm near Évora.", 38.6000, -7.9500),
    ("p02_goat_kid.jpg", "rui.trails", "Goat kid", "MAMMAL",
     "Only a few weeks old, at a city farm.", 38.7715, -9.1150),
    ("p06_alpaca.jpg", "rui.trails", "Alpaca", "MAMMAL",
     "At an alpaca farm. Very calm, and happy to pose.", 38.9400, -9.3000),
    ("p09_water_lilies.jpg", "rui.trails", "Water lilies in a stone channel", "PLANT",
     "In an old garden's water channel, with purple tradescantia along the edge.", 38.7935, -9.4210),
    ("p33_lichen.jpg", "marta_fungi", "Help me identify: crust on a granite rock", "FUNGI",
     "Not a mushroom, I know! A pale round crust with a white rim, on a granite rock by the sea. "
     "A lichen? Any ideas?", 41.1285, -8.6665),
    ("p34_moss.jpg", "marta_fungi", "Moss on an old wall", "PLANT",
     "Cushions of moss on a granite wall after a week of rain.", 41.7300, -8.1620),
    ("p17_queen_of_the_night.jpg", "marta_fungi", "Queen of the night, after flowering", "PLANT",
     "Epiphyllum oxypetalum flowers open for a single night; these had closed by morning.", 32.6560, -16.9100),
    ("p22_yellow_oleander.jpg", "marta_fungi", "Yellow oleander", "PLANT",
     "Cascabela thevetia in a park. Pretty, but every part of it is toxic.", 32.6455, -16.9135),
    ("p15_safflower.jpg", "tiago_wild", "Safflower (açafrão-bastardo)", "PLANT",
     "Carthamus tinctorius in a planter. Often sold as 'açafrão', but true saffron comes from a crocus.",
     38.0150, -7.8650),
    ("p14_chilli.jpg", "tiago_wild", "Piri-piri plant full of chillies", "PLANT",
     "Capsicum in a pot by the wall, loaded with small red peppers.", 37.1270, -7.6500),
    ("p18_torch_ginger.jpg", "tiago_wild", "Torch ginger (rosa-de-porcelana)", "PLANT",
     "Etlingera elatior flower heads, cut from a garden in Madeira, where it's called rosa-de-porcelana.",
     32.6495, -16.9050),
    ("p21_star_fruit.jpg", "tiago_wild", "Star fruit tree at night", "PLANT",
     "Averrhoa carambola in a Madeira garden: fruit and tiny pink flowers on the same branch.", 32.6890, -16.7980),
    ("p32_meerkat.jpg", "tiago_wild", "Meerkat on sentry duty", "MAMMAL",
     "At the zoo, standing guard while the others dug.", 38.7430, -9.1705),
    # Tanzania
    ("p25_elephant.jpg", "ines.travels", "African bush elephant by the river", "MAMMAL",
     "A lone bull came down to the Tarangire River late in the morning.", -3.9200, 36.0000),
    ("p26_giraffes.jpg", "ines.travels", "Masai giraffes under the acacias", "MAMMAL",
     "Browsing in the bush; the jagged, leaf-shaped patches are typical of Masai giraffes.", -3.8800, 36.0500),
    ("p27_baboons.jpg", "ines.travels", "Olive baboons at the park gate", "MAMMAL",
     "A whole troop sitting on the road by the entrance, waiting for someone to drop food.", -3.3870, 35.8240),
    ("p31_impala.jpg", "ines.travels", "Impala herd", "MAMMAL",
     "About twenty impala grazing below the escarpment.", -3.4500, 35.8000),
    ("p28_buffalo.jpg", "ines.travels", "African buffalo grazing", "MAMMAL",
     "Head down in the green grass, not bothered by the car at all.", -3.5000, 35.7800),
    ("p29_wildebeest.jpg", "ines.travels", "Wildebeest with a cattle egret", "MAMMAL",
     "The egret follows the herd to catch the insects they stir up.", -3.1800, 35.5800),
    ("p30_buffalo_bull.jpg", "ines.travels", "Cape buffalo bull", "MAMMAL",
     "Massive horns and a long stare. We stayed in the car.", -3.2000, 35.5500),
    # Indonesia
    ("p08_macaque.jpg", "ines.travels", "Long-tailed macaque at Uluwatu", "MAMMAL",
     "The macaques here grab sunglasses and phones; this one settled for a tissue.", -8.8291, 115.0849),
    ("p07_palm_civet.jpg", "ines.travels", "Asian palm civet asleep", "MAMMAL",
     "At a coffee plantation, kept for kopi luwak (a practice with real welfare concerns).", -8.4300, 115.2800),
    ("p04_land_snail.jpg", "ines.travels", "Giant African land snail", "OTHER",
     "Huge snail on a garden post after the rain. Invasive in much of the tropics.", -8.5069, 115.2625),
    ("p05_hawksbill_turtle.jpg", "ines.travels", "Hawksbill sea turtle", "HERP",
     "Snorkelling over the reef when it swam right past. Note the narrow, hooked beak.", -8.7160, 115.4550),
]

# Comments that answer a post, instead of random ones: (title, commenter, text)
THREADS = [
    ("Help me identify: crust on a granite rock", "ana_birds", "No idea, but it's beautiful up close."),
    ("Help me identify: crust on a granite rock", "rui.trails",
     "Looks like crab's-eye lichen (Ochrolechia parella) to me. Very common on coastal rocks."),
    ("Help me identify: crust on a granite rock", "marta_fungi", "That fits! Thanks, Rui."),
    ("Steppe eagle at the falconry", "tiago_wild", "Didn't know they had eagles there too."),
]

COLORS = {"BIRD": (52, 101, 164), "PLANT": (78, 154, 6), "FUNGI": (143, 89, 2), "INSECT": (196, 160, 0),
          "MAMMAL": (117, 80, 123), "HERP": (32, 150, 120), "OTHER": (110, 110, 110)}


def photo_bytes(file: str, title: str, category: str) -> bytes:
    """The real photo if it's in demo_photos/, otherwise a plain placeholder with the title."""
    path = PHOTOS / file
    if path.exists():
        return path.read_bytes()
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
    api = httpx.Client(base_url=args.base, timeout=30)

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
    placeholders = 0
    for file, author, title, category, description, lat, lng in SIGHTINGS:
        placeholders += not (PHOTOS / file).exists()
        response = api.post(
            "/api/sightings",
            headers=auth(author),
            data={
                "title": title, "category": category, "description": description, "source": "IMPORTED",
                "latitude": str(lat), "longitude": str(lng),
            },
            files={"photo": (file, photo_bytes(file, title, category), "image/jpeg")},
        )
        response.raise_for_status()
        sighting_id = response.json()["id"]
        for _ in range(random.randint(0, 25)):
            api.post(f"/api/sightings/{sighting_id}/views")
        engage(api, auth, sighting_id, author)
        sighting_ids[title] = sighting_id
        print(f"sighting {title}")
    if placeholders:
        print(f"({placeholders} photos not found in {PHOTOS}: placeholders used)")

    for title, commenter, text in THREADS:
        api.post(f"/api/engagement/sightings/{sighting_ids[title]}/comments", json={"text": text},
                 headers=auth(commenter))
    send_messages(api, auth, ids, sighting_ids)
    print(f"\nDone. Every demo user's password is '{PASSWORD}'.")


# Nothing asking where it was: every sighting already shows its location.
COMMENTS = ["Great find!", "Beautiful light in this one.", "Lovely photo!", "What a sighting!", "Love this one.",
            "Thanks for sharing!"]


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
        if random.random() < 0.3:
            api.post(f"/api/engagement/sightings/{sighting_id}/comments",
                     json={"text": random.choice(COMMENTS)}, headers=auth(username))


# (sender, recipient, text, title of a sighting to share or None)
MESSAGES = [
    ("ana_birds", "tiago_wild", "Have you been to the falconry in Salvaterra de Magos? Worth the trip.", None),
    ("tiago_wild", "ana_birds", "Not yet! Going in the spring.", None),
    ("ana_birds", "tiago_wild", "", "Steppe eagle at the falconry"),
    ("ines.travels", "tiago_wild", "Back from Tanzania! You'd love the insects there too.", None),
    ("ines.travels", "tiago_wild", "", "Masai giraffes under the acacias"),
    ("rui.trails", "marta_fungi", "Saw your lichen post, left you a comment", None),
    ("marta_fungi", "rui.trails", "Thanks! Going to Gerês on Sunday?", None),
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

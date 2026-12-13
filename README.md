# Sightings

A social app for nature field observations: an Android app (Kotlin, Jetpack Compose, MVVM)
backed by Python microservices (FastAPI + PostgreSQL) behind an nginx gateway, orchestrated with
Docker Compose.

```
backend/    microservices, gateway, docker-compose.yml, seed and demo scripts
android/    the Android Studio project (open THIS folder in Android Studio)
```

## Architecture

Seven services, each in its own container, with its own PostgreSQL database (stats keeps none: it
asks the others). The nginx gateway on port 8080 routes `/api/<service>/…` to the right one; when a
service is stopped it answers with a JSON 503, and the app turns that into "temporarily unavailable"
only where that service is needed.

| Service | Responsibility |
|---|---|
| users | Accounts, login (JWT), profiles, profile photos, following |
| sightings | Sightings, photos and sounds, search, sorting, feeds, map areas |
| engagement | Comments, 0–5 ratings, likes, reports |
| lists | Favourite lists |
| messages | Private chats and sightings sent to someone |
| notifications | Each user's activity inbox |
| stats | Statistics dashboard and badges |

## Running it

### 1. Backend

Requires Docker Desktop.

```bash
cd backend
cp .env.example .env          # Windows PowerShell: copy .env.example .env
# open .env and change the three values to any random strings
docker compose up -d --build
```

The first run downloads images and takes a few minutes. `docker compose ps` should then show every
service as healthy, and http://localhost:8080/health returns `{"status":"ok","service":"gateway"}`.

### 2. Demo data

```bash
cd backend
pip install httpx pillow
python scripts/seed.py
```

Creates 5 users (password `password123`: `ana_birds`, `rui.trails`, `marta_fungi`,
`tiago_wild`, `ines.travels`), follows between them, 28 sightings (Portugal, a Tanzania safari,
Bali), ratings, likes, comments (including a "help me identify" thread) and a few messages.
All of them are **Imported** with a location set by hand and no sensor data; only photos taken
with the app's camera are Live. The photos come from `scripts/demo_photos/`, which is kept out of
git (they were shared with permission for the demo); without them the seed uses placeholders.

To show notifications and chat with only one phone, act as another user from the laptop:

```bash
python scripts/act_as.py rui.trails message tiago_wild "Did you see the egret?"
python scripts/act_as.py rui.trails comment 12 "Great shot!"
```

(`act_as.py --help` lists all actions: message, share, like, comment, follow, report.)

### 3. Android app

Open the **`android`** folder (not the repository root) in Android Studio and let Gradle sync.
The app reads the server address from `sightings.baseUrl` in `android/local.properties` (not
committed); without it, it uses `http://10.0.2.2:8080/`, the emulator's address for the laptop.

- **Emulator:** nothing to configure, press **Run ▶**.
- **Physical phone over USB:** add `sightings.baseUrl=http://localhost:8080/` to
  `android/local.properties` and forward the port, then press **Run ▶**:
  `adb reverse tcp:8080 tcp:8080`
- **Physical phone over Wi-Fi:** use `sightings.baseUrl=http://<laptop-LAN-IP>:8080/` instead (same
  network, firewall allowing port 8080).

### Graceful degradation

Stop one service at a time and the rest of the app keeps working:

```bash
docker compose stop engagement     # comments, ratings and likes unavailable; statistics partial
docker compose start engagement
```

### Resetting the demo data

`docker compose down -v` wipes every database. Afterwards run `python scripts/seed.py` again,
and on the phone clear the app's data (Settings → Apps → Sightings → Storage → Clear data) so
no old cached sightings or old logins remain.

## Tests

Backend (pytest, each service against a temporary SQLite database):

```bash
cd backend && python -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
for f in services/*/requirements.txt; do pip install -r "$f"; done; pip install pytest
for s in users sightings engagement lists messages notifications stats; do
  (cd services/$s && PYTHONPATH=../..:. pytest -q)
done
```

Android (JVM unit tests for the ViewModels): from `android/`, run `./gradlew test`
(Windows: `.\gradlew test`), or right-click a module's `src/test` folder → *Run Tests*.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| App shows "Couldn't reach the server" | Backend not running, or the `adb reverse` was lost (run it again) |
| `CLEARTEXT communication not permitted` | A release build; use the debug build |
| Physical phone can't connect over Wi-Fi | Wrong LAN IP in `local.properties`, different network, or the firewall blocks 8080 |
| `docker compose` complains about `.env` | Copy `.env.example` to `.env` (step 1) |
| Gradle sync fails on a plugin/library version | Keep the versions in the project; don't accept upgrade prompts |

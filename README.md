# Sightings

A social app for nature field observations: an Android app (Kotlin, Jetpack Compose, MVVM)
backed by Python microservices (FastAPI + PostgreSQL) behind an nginx gateway, orchestrated with
Docker Compose. Full design: [docs/SPEC.md](docs/SPEC.md).

```
backend/    microservices, gateway, docker-compose.yml, seed script
android/    the Android Studio project (open THIS folder in Android Studio)
docs/       specification (base for the report)
```

## Status

| Step | State |
|---|---|
| 1. Backend core (users, sightings, gateway) + app skeleton, feeds, offline cache | ✅ done, tested on device |
| 2. Engagement (comments, 0–5 ratings, likes) + sighting detail, share, maps | ✅ done, tested on device |
| 3. Profiles, follow/unfollow, followers/following, user search (now in Explore), edit profile | ✅ done, tested on device |
| 4. Capture: camera, gallery import, GPS, compass, light, pressure, offline upload queue | ✅ done, tested on device |
| 5. Favourite lists, delete own sightings, full-photo framing | ✅ done, tested on device |
| 6. Messages, send a sighting to someone, notifications (inbox, badges, system notifications) | ✅ done, tested on device |
| 7. Stats dashboard (stats-service + My statistics screen), demo script | ✅ done, tested on device |
| 8. Landscape layout (side rail, scrolling filters, 2-column feed), profile photos | ✅ done, tested on device |
| 9. Extras: Nearby sort ✅ · Discard ✅ · sound recordings ✅ · badges, slide-to-rate, no notification flooding ✅ · sightings map ✅ · wordmark, icon-only tabs, Map tab + Activity bell, locations for imported photos ✅ · help screen, people search in Explore ✅ · reporting sightings ✍ to test | in progress |
| 10. Real demo photos, full reset, report, video | next |

Demo walkthrough, including stopping services to show graceful degradation: [docs/DEMO.md](docs/DEMO.md).

## Every work session

1. Docker Desktop open → in `backend/`: `docker compose up` (add `--build` when backend code changed)
2. Plug in the phone → `& "C:\Android\SDK\platform-tools\adb.exe" reverse tcp:8080 tcp:8080`
3. Android Studio → select the phone → Run ▶
4. When something works: `git add .` → `git commit -m "..."` → `git push`

The phone reaches the backend through the USB cable (`adb reverse`), configured by
`sightings.baseUrl=http://localhost:8080/` in `android/local.properties` (not committed).
Without that line the app uses `http://10.0.2.2:8080/` (the emulator's address for the laptop).

### Resetting the demo data

`docker compose down -v` wipes every database. Afterwards run `python scripts/seed.py` again,
and on the phone clear the app's data (Settings → Apps → Sightings → Storage → Clear data) so
no old cached sightings or old logins remain.

## First-time setup (already done on the main laptop)

### 1. Install

- **Android Studio** (stable) → in the setup wizard accept the SDK. Then *Tools → SDK Manager*:
  install **Android 15 (API 35)**. *Device Manager*: create a **Pixel** emulator with a
  **Google Play** system image, API 34 or 35.
- **Docker Desktop** → open it once and wait until it says it's running.
- **Git**, and create an empty GitHub repository for the project.

### 2. Start the backend

```bash
cd backend
cp .env.example .env          # Windows PowerShell: copy .env.example .env
# open .env and change the three values to any random strings
docker compose up --build
```

First run downloads images and takes a few minutes. It's ready when the logs show
`Uvicorn running on http://0.0.0.0:8000` for both `users` and `sightings`.

Check it in a browser:

- http://localhost:8080/health → `{"status":"ok","service":"gateway"}`
- http://localhost:8080/api/categories → list of 7 categories
- http://localhost:8080/api/engagement/x → JSON 503 (that service doesn't exist yet: this is
  the graceful degradation working)

### 3. Load demo data (second terminal)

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
python scripts/act_as.py rui.trails like 12
```

(`act_as.py --help` lists all actions: message, share, like, comment, follow, report.)

### 4. Open the Android project

*File → Open* → select the **`android`** folder (not the repo root). Let Gradle sync finish.
If Android Studio offers to upgrade the Android Gradle Plugin or libraries, **say no for now**.

### 5. Run

Start the emulator, press **Run ▶**. You should see the Popular feed with the seeded sightings.

### 6. Test the day-1 flow

- [ ] Feed shows the seeded sightings; pull down refreshes
- [ ] Explore: search "buffalo", category chips, sort menu all change the list
- [ ] Profile → Log in as `marta_fungi` → feed tab becomes **For you** (plants, fungi, people she follows)
- [ ] Register a new account with some interests → lands on a personalised feed
- [ ] Tap a sighting → detail with photo
- [ ] **Airplane mode** → offline banner, feed still shows cached sightings, detail still opens
- [ ] Rotate the phone on the feed → nothing is lost
- [ ] Unit tests: right-click `feature/feed/src/test` → *Run Tests* → 3 green

### 7. First commit

```bash
git init && git add . && git commit -m "Day 0: backend services, gateway, Android skeleton"
git remote add origin <your-repo-url> && git push -u origin main
```

## If something fails

Send the **full** error text (the *Build* tab for Gradle, *Logcat* for crashes, or the terminal
for Docker), not a summary.

| Symptom | Likely cause |
|---|---|
| Gradle sync fails on a plugin/library version | Studio and versions disagree; send the error, don't accept random upgrades |
| App shows "Couldn't reach the server" | Backend not running, or not on port 8080 |
| `CLEARTEXT communication not permitted` | You're running a release build; use the debug build |
| Physical phone can't connect | Add `sightings.baseUrl=http://<laptop-LAN-IP>:8080/` to `android/local.properties`, same Wi-Fi network, firewall allows 8080 |
| `docker compose` complains about `.env` | Step 2: copy `.env.example` to `.env` |

## Running backend tests (optional)

```bash
cd backend && python -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r services/sightings/requirements.txt bcrypt pytest
cd services/users && PYTHONPATH=../..:. pytest -q && cd ../sightings && PYTHONPATH=../..:. pytest -q
```

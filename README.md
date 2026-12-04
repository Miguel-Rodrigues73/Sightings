# Sightings

A social app for nature field observations: an Android app (Kotlin, Jetpack Compose, MVVM)
backed by Python microservices (FastAPI + PostgreSQL) behind an nginx gateway, orchestrated with
Docker Compose. Full design: [docs/SPEC.md](docs/SPEC.md).

```
backend/    microservices, gateway, docker-compose.yml, seed script
android/    the Android Studio project (open THIS folder in Android Studio)
docs/       specification (base for the report)
```

## Status (day 0)

| Part | State |
|---|---|
| users-service, sightings-service | Done and tested (automated tests + end-to-end run) |
| Gateway + docker-compose | Written; **first Docker run happens on your machine** |
| Android skeleton | Written, **not compiled yet** (no Android SDK where it was written) |
| App flow working today | Register/login, visitor mode, For you / Popular feed, Explore with search + category filter + sort, offline cache + offline banner, basic detail screen |

## Day 1 setup (about 1–2 hours)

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

Creates 4 users (password `password123`: `ana_birds`, `rui.trails`, `marta_fungi`,
`tiago_wild`), follows between them, and 12 sightings with placeholder images.

### 4. Open the Android project

*File → Open* → select the **`android`** folder (not the repo root). Let Gradle sync finish.
If Android Studio offers to upgrade the Android Gradle Plugin or libraries, **say no for now**.

### 5. Run

Start the emulator, press **Run ▶**. You should see the Popular feed with the seeded sightings.

### 6. Test the day-1 flow

- [ ] Feed shows the 12 sightings; pull down refreshes
- [ ] Explore: search "oak", category chips, sort menu all change the list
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

# Development log

Decisions, problems and fixes during development. Source material for the report
("design decisions", "challenges", "testing"). Newest entries at the bottom of each day.

## Thu 3 Dec — planning

- **Product chosen:** Sightings, a social app for nature field observations. Chosen because
  live capture naturally uses device hardware (camera, GPS, compass, light, pressure) and field
  work justifies an offline-first design (no signal outdoors).
- **Stack aligned with the course:** Kotlin, Jetpack Compose, MVVM + unidirectional data flow,
  Room, DataStore, Retrofit + kotlinx.serialization, WorkManager, Navigation Compose with
  type-safe routes, manual dependency injection (AppContainer + ViewModel factories, as in the labs).
- **Backend:** Python FastAPI microservices, one PostgreSQL container per service
  (database-per-service), nginx gateway, Docker Compose.
- **Scope cut for one week:** no Firebase push (local notifications from polling instead),
  no Google Maps SDK (open the location in the Maps app), no custom camera UI.

## Fri 4 Dec

### Step 1 — environment + skeleton
- Dependency versions pinned to a known-compatible set (AGP 8.7.3, Kotlin 2.1.0, Gradle 8.11.1)
  instead of the newest; Android Studio's upgrade prompts declined until submission.
- Compiling against SDK 35 required installing "Android SDK Platform 35" alongside the
  preinstalled newer platform.
- **First build error:** `:app` could not see `RoomDatabase` because Room was an
  `implementation` dependency of `:core:data`. Fixed by exposing it as `api` — a lesson in
  module boundaries: types in a module's public API must be visible to its consumers.
- Project kept outside OneDrive-synced folders (sync locks Gradle's build files).
- Backend secrets in `backend/.env` (git-ignored), generated randomly.

### Step 2 — engagement + sighting detail
- New engagement-service (comments, 0–5 ratings, likes). It pushes aggregated counters to
  sightings-service, so feeds can be sorted by rating/interactions without cross-service joins
  (denormalised counters, eventual consistency).
- If sightings-service is down, engagement still accepts the interaction and skips the
  notification (graceful degradation).
- Detail screen loads the full photo on Wi-Fi and the thumbnail on metered networks
  (fidelity adapted to connectivity).
- **Bug found in testing:** the sort dropdown stopped opening (ripple but no menu) under heavy
  memory pressure. Replaced the popup with a row of sort chips: more robust and one tap fewer.
- Testing insight: "offline" (no connectivity, known in advance → actions disabled) and
  "server down" (only discovered by trying → error message) are different cases; the app
  handles both.

### Development environment
- Laptop memory at 92% with disk at 100% (paging): the emulator, Android Studio and Gradle did
  not fit in RAM. Fixes: Gradle heap lowered from 4 GB to 2 GB, and testing moved to a physical
  Android phone over USB, with `adb reverse tcp:8080 tcp:8080` so the phone reaches the
  laptop's backend at `localhost:8080` without Wi-Fi or firewall issues.

### Step 3 — profiles and follows
- Profile, other users' profiles, follow/unfollow, followers/following lists, user search
  (also for visitors), edit bio and interests.
- Follow button is optimistic (updates instantly) and rolls back if the server refuses.
- **Bug found in testing:** changing the sort kept the list anchored to the post being viewed
  (LazyColumn keys anchor the scroll position to an item). Fixed by jumping to the top whenever
  filters change, while keeping the position when returning from a detail screen.
- Code review fixes: passwords with multi-byte characters over 72 bytes crashed bcrypt (now a
  validation error); whitespace-only titles rejected; sightings deleted on the server are removed
  from the local cache; if your own account no longer exists (backend reset) the app logs out.
- Observation: "For you" showed a bird first even after choosing plants/reptiles as interests,
  because posts from followed users get a ranking bonus. Ranking = popularity + recency bonus
  + follow bonus; an interest bonus is planned so interests reshape the feed more visibly.

### Step 4 — capture and offline publishing
- **Live capture:** the photo is taken by the system camera app (`TakePicture` intent + a
  FileProvider URI to a private cache file), so no CAMERA permission is needed. While framing,
  the screen shows live field data: compass heading (rotation-vector sensor, axes remapped so
  the heading is where the back camera points), ambient light, air pressure and GPS position.
  Values are frozen at the moment the shutter is pressed.
- **Import:** gallery photos via the Android photo picker (no storage permission); they are
  labelled "Imported" and carry no sensor data — the two publishing modes from the brief.
- **Sensors and battery:** listeners registered when the screen becomes visible and removed
  when it stops (`LifecycleStartEffect`); location is a one-shot fused-provider request with a
  10 s timeout, not continuous tracking.
- **Device adaptation:** sensors the phone doesn't have (`getDefaultSensor == null`) are shown as
  "not available" and left out of the upload; the hardware is declared `required="false"`.
- **Permissions at the point of use:** location when the capture screen opens (with a way to
  re-ask or open Settings after "don't ask again"); notifications when first publishing. Denying
  either still lets the user publish.
- **Offline-first publishing:** "Publish" copies the photo into app storage and inserts a row in
  a new `pending_uploads` Room table, then WorkManager uploads it with a network constraint and
  exponential backoff; success posts a notification and the new sighting appears in the feeds.
  Temporary failures retry automatically; server rejections are kept for the user to retry or
  discard.
- **Database migration:** version 2 adds `pending_uploads` through a Room auto-migration
  generated from the exported v1 schema, so cached data and logins survive the update.
- **Feed ranking:** added an interest bonus (+30) next to the follow bonus (+50), after testing
  showed interests had little visible effect on "For you".

### Step 5 — favourite lists, delete, published status, photo framing
- New lists-service (own database): private, named lists of sighting ids; other users get 404
  (not 403) so they can't even tell a list exists. The app shows a list's sightings from the
  local cache and downloads only the ones it hasn't seen (`ensureCached`).
- "Save to list" picker (checkboxes, optimistic with rollback, create-and-add in one step),
  "My lists" screen (create, rename, delete) reached from your profile.
- Delete your own sightings (confirmation dialog); removed from the server and the cache.
- **Bug found in testing:** portrait photos lost their top and bottom (eyes cut off) because
  every photo was cropped into a 4:3 landscape frame. Detail screen and capture preview now
  show the whole photo (`ContentScale.Fit`); grids and cards keep cropped thumbnails.
- **UX issue found in testing:** after publishing, the confirmation kept saying "being
  published" forever. It now follows the upload queue and switches to "Published ✓".

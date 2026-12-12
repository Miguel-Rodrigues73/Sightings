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

### Step 6 — messages, sharing to users, notifications
- Two new services, each with its own database: **messages-service** (direct messages; sharing a
  sighting = a message with `sighting_id`) and **notifications-service** (each user's activity
  inbox). Every existing service already pushed events through `common.notify()`; it now also
  sends `actor_id` so a notification can open the actor's profile or the chat.
- **Graceful degradation:** a message is delivered even if users- or sightings-service is down;
  names and the sighting title are copied at send time, and the service falls back to the name
  it last saw. Badges are fetched from each service separately, so one being down doesn't blank
  the other.
- **Notifications without Firebase:** the app polls every 15 s while open (badges + system
  notifications) and a WorkManager periodic job checks every 15 min while closed (Android's
  minimum). Real push (FCM) would need a Google cloud project, so polling keeps the backend
  self-contained. The first check after login only records where the inbox is, so old history
  is never replayed as a burst of notifications.
- **Deep links:** tapping a system notification opens the sighting, profile or chat it is about,
  whether the app was closed or already open (`onNewIntent`). Messages from the chat that is on
  screen don't raise a notification.
- **Polling only while visible:** chat every 4 s, conversations every 10 s, inbox every 15 s,
  started and stopped with `LifecycleResumeEffect`, so hidden screens cost nothing.
- New entry points: "Message" on other people's profiles, "Send to someone" on a sighting
  (people you follow first, search for anyone else, optional note), and two new bottom-bar tabs
  (Messages, Activity) with unread badges. The notification permission is asked from the
  Activity tab, where it is useful.
- Demo helper `scripts/act_as.py`: act as another user from the laptop, so one phone can show
  incoming messages and notifications live.

### Step 7 — statistics dashboard
- New **stats-service** with no database: it aggregates sightings-service (the user's sightings
  and their counters) and engagement-service (ratings histogram, likes/ratings/comments given).
  If engagement is down the dashboard is partial (totals still come from the counters kept by
  sightings-service); if sightings is down it still shows what the user gave others. The
  response lists what was unavailable and the app says so.
- **My statistics** screen, reached from your own profile: totals, a ratings histogram and a
  6-month publishing history drawn with Compose `Canvas`, sightings per category, the three most
  popular sightings (tap to open), and activity on others' sightings. Charts have a text
  description for screen readers.
- **Offline:** the last dashboard is saved (DataStore, per user) and shown with an "offline,
  saved …" notice; it refreshes by itself when the network returns.
- Demo script for the presentation in `docs/DEMO.md`, including which service to stop to show
  each graceful-degradation case.

### Step 8 — landscape layout and profile photos
- **Issue found in testing:** sideways, Explore could barely scroll: title bar, tabs, search,
  category chips, sort chips and the bottom bar filled almost the whole height. Now, when the
  screen is short (`screenHeightDp < 480`): the bottom bar becomes a navigation rail on the left,
  the feed drops its title bar ("Find people" moves next to the tabs), and in every orientation
  the Explore filters scroll away with the list instead of staying pinned. Wide screens show the
  feed as a 2+ column grid (`GridCells.Adaptive(320.dp)`).
- **Profile photos:** picked with the system photo picker (no storage permission) on Edit
  profile, uploaded as-is; users-service fixes the rotation from EXIF, crops to 320×320 and
  stores `<user id>.jpg` in its own volume. No database column: any screen that knows a user id
  loads `/api/users/<id>/avatar`, and a 404 simply leaves the initials avatar (also the offline
  fallback). Photos appear on profiles, people lists, conversations, chat, comments and the
  sighting page. A version number in the URL changes when you change your photo, so caches
  reload it.

### Step 9a — Nearby sort
- New sort **Nearby** in Explore: closest sightings first, with "1.2 km away" on each card.
  Location is asked for the moment you tap it (approximate location is enough), and the app
  takes a single GPS fix, no tracking. No location (denied, GPS off, timeout) → the previous
  order stays and a short message says why.
- Server: `sort=nearby&lat=&lng=` orders by squared equirectangular distance (plain SQL, no
  PostGIS: at city or country scale it gives the same order as the true distance). Imported
  photos have no location and are left out.
- Offline: the Room cache uses the same formula (`observeNearby`), so Nearby also works with no
  connection. The card label uses the exact great-circle (haversine) distance.
- The one-shot location reader moved from `:feature:capture` to `:core:data` (`location/`), shared
  by capture and the feed through `AppContainer`.

### Step 9b — Discard on Post, sound recordings
- **Discard** (found in testing): once a photo was chosen there was no way back except Retake,
  and leaving the tab kept the draft. Post now has a Discard action (with a confirmation) that
  clears the photo, field data and form. Leaving the tab still keeps the draft on purpose.
- **Sound recordings:** a second kind of live recording with the device's hardware. On Post,
  "Record a sound" uses the microphone (`MediaRecorder`, AAC in .m4a, mono 44.1 kHz 64 kb/s,
  30 s maximum, ~240 KB) with a live level meter from `getMaxAmplitude()`; you can play it back,
  record again or remove it. RECORD_AUDIO is asked only when you tap Record, and the section is
  hidden on devices without a microphone (`uses-feature … required=false`).
- The sound travels with the photo through the same offline upload queue (its own copy in app
  storage, since the cache can be cleared); a missing sound never blocks the sighting.
- sightings-service stores it unchanged next to the photos (`audio_url`), deletes it with the
  sighting, and refuses non-audio files without leaving an orphan photo. The sighting page and
  the Post preview share one `SoundPlayer` (Android `MediaPlayer`, streamed, released when it
  leaves the screen; offline it says it can't play and offers a retry). Feed cards say "· sound".
- **Schema changes without losing data:** Room v3 adds the two sound columns with an
  `AutoMigration(2 → 3)`. On the server, `create_all()` never alters existing tables, so
  `common.db.add_missing_optional_columns()` now adds new nullable columns at startup (tested
  against a database created before the change).

### Step 9c — Achievement badges
- Twelve badges that reward using the app the way it's meant to be used: publishing, live
  capture with the phone's sensors, recording sounds, variety of categories, distance covered,
  and taking part (ratings, comments, followers).
- **No new storage:** stats-service works badges out on each request from the data it already
  gathers for the dashboard (plus the followers count from users-service), so there is no extra
  table, no background job, and a deleted sighting simply stops counting. `GET /api/stats/me`
  now includes `badges`, and a public `GET /api/stats/users/{id}/badges` serves profiles.
- **Degrades like the rest of the dashboard:** a badge whose source service is down reports
  `current: null` and the app says "can't check right now" for that badge only.
- App: My statistics has a Badges section (two per row: earned ones coloured, locked ones faded
  with a progress bar and "3 / 5"); profiles show the earned ones as chips under the bio. The
  server sends ids and texts; the emoji for each id is chosen in the app (`core/ui`
  `Badges.kt`), with a plain medal for ids it doesn't know. Badges are an extra on the profile:
  if stats-service can't be reached the profile still loads, just without them (unit-tested).

### Step 9d — Tap or slide to rate, and Remove
- Found while testing badges: tapping your star again set the rating to **0★**, which looked
  exactly like "not rated" but still counted (in the average and towards the Critic badge).
- The stars now take a tap (the star you touch, 1–5) or a slide: the stars fill up to your finger
  as you move, with a small vibration tick per star, and the value is sent once when you let go.
  Sliding to the far left gives 0, so the whole 0–5 range is reachable. Vertical scrolling still
  works because only a horizontal movement starts a slide. For TalkBack the bar is a 0–5 slider.
- "You rated it 3★ · **Remove**" under the stars: Remove deletes the rating on the server (the
  endpoint already existed), so it leaves the average, the ratings count and the badges.
- The finger-position maths is unit-tested; the server test now covers removing a rating.

### Step 9e — No notification flooding
- Found while testing: rating, re-rating and removing a rating 20 times sent the author 20
  notifications (likes and follows had the same problem).
- Fixed in one place, notifications-service, so it covers every producer: a LIKE, RATING or
  FOLLOW from the same person about the same thing within 24 h updates the existing notification
  (its text shows the latest stars) instead of creating a new one, so the phone isn't buzzed
  again either. Comments, messages and new sightings are real new content and are never merged.

### Step 10 — Sightings map
- A new `:feature:map` module: an OpenStreetMap map (osmdroid, free and without an API key,
  unlike Google Maps) inside Compose through `AndroidView`, with its lifecycle forwarded.
- **Pins for the visible area:** as the map moves it reports the box on screen. Pins come from the
  Room cache for that box at once (so the map also works offline), and once the map rests
  (debounced) sightings-service's new `GET /sightings/area` fills the cache, and Room updates the
  pins. At most 300 per area, most popular first; the app says when there were more.
- **Looks:** zoomed out, a dot per sighting in its category's colour (the category chips carry the
  same colours, so they are the legend); zoomed in, the most popular become round photo pins.
  Pins are drawn on a Canvas, and thumbnails come through Coil's cache. Only pins that changed are
  redrawn.
- Tapping a pin shows a card (photo, author, distance from you, counters) → open the sighting, or
  Directions to a maps app. "My location" takes one GPS fix (permission asked when tapped).
- Entry points: Feed → Map, and the sighting page's location now opens the app's map centred on it.
- Tile usage: OpenStreetMap's policy asks apps to identify themselves (user agent = package name)
  and to credit "© OpenStreetMap contributors" (shown on the map). Tiles are cached on the phone.
- **Fixes from testing the map:** (1) after picking a category the map could draw over the
  filter bar: a classic View inside Compose isn't clipped to its box, and osmdroid draws tiles
  past its edges while redrawing, so the map is now clipped (`clipToBounds`). (2) Pins at the same
  spot hid each other and the one underneath was nearly impossible to tap: a tap now collects
  every pin within a pin's width on screen, and the card gets ‹ 2 of 3 › arrows to step through
  them (the selected pin is always drawn on top).

### Step 11 — Look, navigation and locations for imported photos
- **Look:** the app's name at the top of the Feed is now a small wordmark in the green of the
  app icon (#2E6B3F), with the icon's leaf as the dot of the first i (a dotless "ı" with the
  leaf drawn over it, sized in sp so it scales with the font). The bottom bar (and the side rail
  sideways) shows icons only, in the same green; TalkBack still reads each tab's name.
- **Navigation:** the Map became a bottom-bar tab, and Activity (notifications) moved to a bell
  with the unread count at the top of the Feed. Opened from a sighting, the map still has a back
  arrow; as a tab it doesn't.
- **Location for imported photos:** a gallery photo can now get a location marked by hand on a
  map (pin fixed in the middle, move the map under it; "Use where I am now" jumps to the GPS
  fix). Live photos keep their GPS location, which can't be edited, so the rule that live
  recordings use the device's hardware is untouched. No schema change was needed: the source
  already tells them apart (an imported sighting's location is always hand-set), and the
  sighting page and map card label it "set by hand". The Explorer badge counts only live (GPS)
  locations, so it can't be earned by placing pins.
- **From testing step 11:** the location picker's confirm button sat under the phone's
  navigation bar (a full-screen dialog reaches under it): the dialog now keeps its content clear
  of the system bars (`safeDrawingPadding`) and has Done in its top bar too. The bell and the
  sideways People icon use the theme's light green like the People button, and the tabs are now
  Feed, Map, Post, Messages, Profile.

### Step 12 — Help screen, people search inside Explore
- **Help:** "How Sightings works" explains each bottom-bar icon and the bell, then answers the
  main "how do I…" questions (Live vs Imported, finding people, rating, saving and sharing,
  offline, badges). It opens from an (i) next to the bell, and by itself once on the first start
  (a single flag in SharedPreferences: nothing observes it, so DataStore would add nothing). It
  answers the weak point of icon-only tabs: they are harder to learn than labelled ones.
- **People search moved into Explore:** one search box with a **Sightings · People** switch
  instead of a separate People button and screen. The text stays when switching, so the same word
  can be tried in both. People mode calls users-service as you type (debounced; a new keystroke
  cancels the last search; an empty box lists everyone, so visitors can browse users too), hides
  the category and sort chips (they only apply to sightings) and shows one row per user; tapping
  opens the profile. The spinner and error banner follow the mode, so an offline people search
  says so instead of showing an empty list. The profile module keeps only followers and
  following lists. Two new FeedViewModel tests cover the switch and the offline error.
- **From testing step 12:** on the test phone the dialog's padding didn't keep the picker's old
  bottom row clear of the navigation bar (a dialog doesn't always get the system-bar insets), so
  the row is gone: Done and the X are in the top bar, "Use where I am now" is at the top of the
  map, and the OpenStreetMap credit is drawn by Compose at the top instead of by osmdroid at the
  bottom.

### Step 13 — Reporting sightings
- **Why:** hand-set locations (step 11) can be wrong, by mistake or on purpose, and any app where
  people post content needs a way to flag it.
- **App:** a **Report** button on the sighting page (not on your own; visitors are asked to log
  in) opens the choices: Inappropriate content, Wrong location, Wrong category, Spam or not a real
  sighting. Once sent it reads "Reported"; tapping it again changes the reason or withdraws it.
  When 2 or more people gave the same reason, the page shows a warning such as "2 people say the
  location is wrong" (one person alone can't brand a post).
- **Server:** engagement-service owns reports, like ratings and likes: a `reports` table (one per
  person per sighting), `PUT/DELETE /engagement/sightings/{id}/report`, and the counts per reason
  added to the summary the page already loads, so no other service and no phone database changed.
- **Anonymous:** the author gets a REPORT notification ("Your sighting X was reported: wrong
  location") with no actor, so it can't lead to the reporter. notifications-service merges
  anonymous reports per sighting within 24 h, so withdrawing and reporting again can't flood.
- **Not done (limitation):** no moderator console and no automatic hiding; the author can't move
  a published location, only delete and post again.
- Tests: engagement (one per person, reason change, anonymity, counts, withdraw), notifications
  (anonymous merge), app (warning threshold and order; a report notification opens the sighting).
  `act_as.py ... report <id> <REASON>` sends one from another demo user.

### Step 14 — Real demo content
- The seed now posts 28 real photos (shared with permission) instead of coloured placeholders:
  Portugal (Falcoaria Real in Salvaterra de Magos, the lezíria, Alentejo, Lisbon, Sintra, Gerês,
  Madeira, the Algarve), a Tanzania safari and Bali, spread over the demo users by their interests
  plus a new traveller, `ines.travels`.
- **Honest data:** every seeded sighting is IMPORTED with a hand-set location and no sensor values.
  The old seed marked its placeholders LIVE with random compass and light readings, which
  contradicted what Live means (and would have counted toward the Explorer badge). Live sightings
  in the demo are taken with the phone.
- Species were checked photo by photo; where unsure, the post says so (marta_fungi's "Help me
  identify" lichen, answered in the comments as probably crab's-eye lichen).
- The photos stay out of git (`backend/scripts/demo_photos/` is ignored): they were shared for the
  demo, not for publishing. Without them the seed falls back to placeholders, still IMPORTED.
- Skipped: pets at home, a road-killed snake, a caught sailfish, a duplicate and fruit on a counter.
- **From testing step 14:** the lichen's pin was just off the beach (moved onto Praia de Lavadores),
  the star fruit's moved inland, and random comments no longer ask "where exactly was this?" (every
  sighting shows its location). A notification already seen in Activity still popped up on the
  phone: opening Activity marks everything read and refreshes the badges through the poller, which
  notified about anything newer than its bookmark without checking `read`. Now only unread ones
  become phone notifications.
- **Report notifications sum up:** two people reporting for different reasons became one merged
  notification showing only the latest reason, so the first seemed lost. Each report (or change
  of reason) now sends the whole picture, e.g. "reported by 2 people: spam or not a real
  sighting, wrong category"; re-sending the same reason sends nothing.
- **Known limit (not fixed, documented):** queued uploads belong to the phone, not the account.
  They are sent with whoever is logged in when the connection returns, so switching accounts with
  posts still queued would publish them under the other account. Storing the account with each
  queued post (a new Room column) would fix it.


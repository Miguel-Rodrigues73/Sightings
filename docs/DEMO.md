# Demo walkthrough

About 8–10 minutes. Phone logged in as `tiago_wild`, backend running, a second terminal open in
`backend/` for `act_as.py` and `docker compose` commands. Each step names the assignment
requirement it shows.

## Before starting

- Fresh data: `docker compose down -v`, `docker compose up -d --build`, then `python scripts/seed.py`
  (the photos must be in `scripts/demo_photos/`). On the phone, clear Sightings' data so the help
  screen opens on the first start.
- `adb reverse tcp:8080 tcp:8080` with the phone plugged in.
- Phone: Wi-Fi on, Do Not Disturb off, notifications allowed for Sightings.
- Have one place outdoors (or a plant at a window) ready for a live capture.

## 1. Visitors and accounts (≈1 min)

0. After clearing the app's data, the first start opens **How Sightings works** (also on the (i)
   next to the bell). Scroll it briefly, tap **Got it**.
1. Log out. As a visitor, the Feed shows **Explore**, ordered by popularity. Try a category chip,
   a search and a sort chip, then switch to **People** and search a username.
   *Visitors, view and search contents and users, categories, popularity order, sorting.*
2. Tap Post or Messages: the app asks you to log in. Log in as `tiago_wild`.
3. **For you** now ranks by recency, people you follow and your interests. *Personalised order.*

## 2. A sighting and its engagement (≈1.5 min)

1. Open a sighting: photo, field data (where, heading, light, pressure). Tap **Map** next to the
   location: the app's own map opens centred on it.
2. Rate it (tap a star, or slide across the stars, all the way left for 0), like it, write a comment; then **Remove** the rating. *Comments, 0–5 ratings, likes.*
3. Save it to a list (create one), then **Send to someone** and pick a person. *Favourite lists, sharing with users.*
4. Tap **Report** under the field data → pick **Wrong location** → Send report: the button now
   reads "Reported". In the terminal, `python scripts/act_as.py rui.trails report <id> WRONG_LOCATION`
   (a sighting that isn't rui's), then go back and open it again: "2 people say the location is
   wrong". *Reporting, anonymous to the author.*

## 3. Social (≈1 min)

1. Tap the author → profile with description and their sightings. Follow / unfollow.
   *Profiles, following.*
2. Tap **Message** and send a message.
3. In the terminal: `python scripts/act_as.py rui.trails message tiago_wild "Nice one!"` →
   within ~15 s a notification arrives; tap it to open the chat. *Messaging, notifications.*
4. `python scripts/act_as.py rui.trails comment 12 "Great shot!"` → badge on the bell (Feed, top right) + notification
   that opens the sighting.

## 3b. The sightings map (≈1 min)

1. **Map** tab. Coloured dots per category; zoom in and the most popular become little photos.
   Where several pins overlap, the card's ‹ › arrows step through them.
2. Tap a pin → card with photo, author, distance from you → **View** opens it, **Directions** hands it
   to a maps app. Tap a category chip (the chips are the legend) to filter.
3. Tap the location button: the map flies to you (one GPS fix). Drag around: new areas load as the
   map comes to rest. *Location, content characterised by place.*

## 4. Live capture with the phone's hardware (≈1.5 min)

1. Post → take a photo: the screen shows live compass heading, light, pressure and GPS; the
   values freeze at the shutter. *Publishing from live data using device hardware.*
2. Tap **Record a sound** and record a few seconds (the level meter moves with your voice), then
   play it back. *A second live recording with device hardware (microphone).*
3. Publish. Open it from the feed: the card says "Live · sound" and the page plays the recording.
4. Import a gallery photo: it is labelled Imported and has no sensor data. Tap **Add location** and
   move the map until the pin is on the place: the sighting page and the map then say "location set
   by hand", never GPS.
   *Publishing from local data.*

## 5. Offline (≈1 min)

1. Airplane mode. The feed still shows the cached sightings with an offline banner, and
   Explore → **Nearby** still sorts them by distance. *Offline contents, connectivity adaptation.*
2. Publish a photo while offline: it waits in the queue. Turn the network back on → it uploads
   by itself and a "Published" notification appears.
3. Profile → **My statistics** still opens with the saved numbers ("offline, saved …").

## 6. Graceful degradation (≈2 min)

Each service is its own container, so stop one at a time and show the rest still working.

| Stop | What still works | What the app says |
|---|---|---|
| `docker compose stop engagement` | Feed, sighting photo and details, capture, messages | Comments area: service unavailable. My statistics: partial, totals still shown; Critic/Commentator badges say "can't check right now" |
| `docker compose stop users` | Logged-in users keep using the app (each service checks the token itself); For you falls back to popular order | Profiles and people search unavailable |
| `docker compose stop messages` | Everything except chat | Messages tab: service unavailable |
| `docker compose stop sightings` | Messages, Activity, lists; feeds show the cache | Feed: service unavailable banner over cached content |

Bring each back with `docker compose start <name>` before stopping the next.

## 7. Statistics dashboard (≈1 min)

Profile → **My statistics**: totals, achievement badges (earned ones coloured, the rest with
progress such as "3 / 5"), ratings received (histogram), sightings per month, by category, most
popular sightings, activity on others' sightings. *History and statistics dashboard.* Then open
another user's profile: their earned badges show under the bio.

## 8. Wrap up (≈30 s)

Show `docker compose ps` (one container per service and per database) and the GitHub repository.

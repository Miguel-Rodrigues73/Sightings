# Sightings — Project Specification

Working document. The report's design, data model and API chapters are built from this file.

## 1. Product

**Sightings** is a social app for field observations of nature. Users photograph wildlife, plants
and fungi in the field. A *live* sighting records the photo together with device sensor data
(GPS position, compass heading, ambient light and air pressure where the hardware exists).
Sightings can also be *imported* from the gallery; those carry no sensor data and are labelled
as imported.

- **Audience:** hikers, students, birdwatchers, citizen-science hobbyists.
- **Why mobile:** capture happens outdoors, often without signal, so the app is offline-first:
  sightings captured offline are queued and published automatically when connectivity returns.

### Content categories

| Code | Label |
|---|---|
| `BIRD` | Birds |
| `PLANT` | Plants |
| `INSECT` | Insects |
| `FUNGI` | Fungi |
| `MAMMAL` | Mammals |
| `HERP` | Reptiles & amphibians |
| `OTHER` | Other |

### Users

- **Visitors** (not logged in): browse the Explore feed (ranked by popularity), search sightings
  and users, view profiles and sighting details.
- **Registered users**: everything above, plus a personalised *For you* feed (followed users and
  interest categories), publishing, commenting, rating, liking, favourite lists, following,
  messaging, sharing, notifications and a personal stats dashboard.

## 2. Requirements traceability

| Assignment requirement | Where it is met |
|---|---|
| Registered and unregistered users | users-service JWT auth; app guest mode, login prompt on protected actions |
| View and search contents | sightings-service `GET /sightings?q=`; feature:feed |
| View and search users | users-service `GET /users?q=`; feature:feed (Explore, People mode), feature:profile |
| Profile with username, description, published contents | users-service + sightings-service `author_id` filter; feature:profile |
| Contents categorised | `category` field, fixed category list |
| Visitor ordering by ratings, views, interactions | `sort=popular` (popularity score) on Explore |
| Personalised ordering for registered users | `GET /feed` (followed users + interests, popularity fallback) |
| Publish new contents | `POST /sightings` (multipart); feature:capture |
| Comment, rate (0–5 stars), like | engagement-service; feature:sighting |
| Named interest/favourite lists | lists-service; feature:lists |
| Share contents with other users | messages-service (message with `sighting_id`) + Android share sheet |
| Publish from local data or live data | gallery import (`source=IMPORTED`, optional location set by hand on a map) or live capture (`source=LIVE`, GPS) |
| Contents characterised by type and metrics | category, source, sensor metadata, counters |
| Sortable by date, rating, interactions, views, distance | `sort=recent|rating|interactions|views|popular|nearby` |
| Live recording uses device hardware | camera, Fused Location (GPS), rotation vector (compass), light, pressure |
| History + statistics dashboard | stats-service aggregates; feature:dashboard |
| Social tools: follow, likes, ratings, messaging, reporting | users, engagement, messages services |
| Notifications | notifications-service + WorkManager polling + local notifications |
| (optional) Offline contents | Room cache for feeds, sighting details and own profile |
| (optional) Adapt to connectivity | connectivity observer: offline banner, online-only actions disabled, publish queued |
| (optional) Adapt fidelity | thumbnails on metered networks; sensor fields hidden when hardware is missing |
| (optional) Graceful degradation | per-service isolation at the gateway; feed falls back to popular; dashboard returns partial data |

## 3. Infrastructure

```
Android app ──HTTP──► gateway (nginx :8080)
                         ├── /api/auth, /api/users     → users-service        → users-db
                         ├── /api/sightings, /api/feed,
                         │   /api/categories, /media   → sightings-service    → sightings-db + media volume
                         ├── /api/engagement           → engagement-service   → engagement-db
                         ├── /api/lists                → lists-service        → lists-db
                         ├── /api/messages             → messages-service     → messages-db
                         ├── /api/notifications        → notifications-service→ notifications-db
                         └── /api/stats                → stats-service        (no database: aggregator)
```

- Each service: Python 3.12 + FastAPI + SQLModel, its own Dockerfile and its own PostgreSQL
  container (database-per-service). Interactive API docs at `/docs` on every service.
- **Auth:** users-service issues HS256 JWTs (`sub` = user id, `username`). Every service verifies
  tokens locally with the shared `JWT_SECRET`, so no service needs users-service to be up to
  authenticate a request.
- **Service-to-service calls:** plain HTTP inside the compose network, with short timeouts
  (1.5 s). Internal endpoints live under `/internal/...`, require the `X-Internal-Token` header,
  and are not exposed by the gateway.
- **Graceful degradation:**
  - The gateway resolves upstreams at request time, so it starts and keeps serving even if a
    service is down. An unreachable service returns `503 {"detail": "...", "service": "..."}`.
  - Personalised feed: if users-service is down, sightings-service falls back to the popular
    feed and returns `"personalized": false`.
  - Counters: if sightings-service is down when engagement changes, engagement still stores the
    comment/rating; counters are re-synced by the next successful update.
  - Stats: returns whatever it could gather plus `"partial": true` and the list of unavailable
    sources.
  - App: every feature handles its own errors; cached data stays visible.
- **Orchestration:** `docker-compose.yml` with healthchecks, `depends_on: service_healthy` for
  databases, and `restart: unless-stopped`.

## 4. Services, data models and endpoints

All paths below are as seen **through the gateway**. `🔒` = requires `Authorization: Bearer <jwt>`.

### 4.1 users-service (auth, profiles, follows, interests)

```
users(id PK, username UNIQUE, password_hash, bio, created_at)
user_interests(user_id FK, category)            PK(user_id, category)
follows(follower_id FK, followee_id FK, created_at)   PK(follower_id, followee_id)
```

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | `{username, password, bio?, interests[]}` → `{token, user}` |
| POST | `/api/auth/login` | `{username, password}` → `{token, user}` |
| GET | `/api/users/me` 🔒 | own profile |
| PATCH | `/api/users/me` 🔒 | `{bio?, interests?}` |
| PUT / DELETE | `/api/users/me/avatar` 🔒 | set (multipart `photo`, cropped to 320×320) / remove your profile photo |
| GET | `/api/users/{id}/avatar` | profile photo (JPEG), 404 if none: the app shows initials |
| GET | `/api/users?q=` | search users by username |
| GET | `/api/users/{id}` | public profile (+ `is_following` when authenticated) |
| POST / DELETE | `/api/users/{id}/follow` 🔒 | follow / unfollow |
| GET | `/api/users/{id}/followers`, `/following` | lists of users |
| GET | `/internal/users/{id}/feed-context` | `{interests[], following_ids[]}` (for sightings-service) |
| GET | `/internal/users/{id}/follower-ids` | for notification fan-out |

### 4.2 sightings-service (content, media, search, feeds)

```
sightings(id PK, author_id, author_username, title, description, category, source LIVE|IMPORTED,
          photo_path, thumb_path, latitude?, longitude?, heading_deg?, light_lux?, pressure_hpa?,
          taken_at, created_at,
          view_count, comment_count, like_count, rating_count, rating_sum)
```

Counters are denormalised copies owned by engagement-service and pushed through an internal
endpoint, so sorting never needs a cross-service join.

`popularity = view_count + 3·comment_count + 2·like_count + 2·rating_sum`

| Method | Path | Description |
|---|---|---|
| GET | `/api/categories` | category list |
| GET | `/api/sightings?q=&category=&author_id=&sort=&lat=&lng=&page=&size=` | search / browse; `sort=nearby` needs `lat`, `lng` (closest first, only sightings with a location) |
| POST | `/api/sightings` 🔒 | multipart: `photo` file + form fields → created sighting; optional `audio` part (sound recorded with the microphone, ≤ 5 MB, returned as `audio_url`) |
| GET | `/api/sightings/area?south=&west=&north=&east=&category=&limit=` | for the map: located sightings inside the box, most popular first, at most 300 (`{items, truncated}`); a box with west > east crosses the 180° meridian |
| GET | `/api/sightings/{id}` | details |
| DELETE | `/api/sightings/{id}` 🔒 | author only |
| POST | `/api/sightings/{id}/views` | register a view |
| GET | `/api/feed` | authenticated → personalised; visitor → popular. `{items, personalized}` |
| GET | `/media/{file}` | photo or thumbnail |
| PUT | `/internal/sightings/{id}/counters` | set comment/like/rating counters |
| GET | `/internal/sightings/{id}` | `{id, author_id}` lookup for other services |

### 4.3 engagement-service (comments, ratings, likes, reports)

```
comments(id PK, sighting_id, author_id, author_username, text, created_at)
ratings(sighting_id, user_id, stars 0..5, created_at)     PK(sighting_id, user_id)
likes(sighting_id, user_id, created_at)                   PK(sighting_id, user_id)
reports(sighting_id, user_id, reason, created_at)         PK(sighting_id, user_id)
reason ∈ INAPPROPRIATE | WRONG_LOCATION | WRONG_CATEGORY | SPAM
```

| Method | Path | Description |
|---|---|---|
| GET | `/api/engagement/sightings/{id}` | `{comment_count, like_count, rating_avg, rating_count, my_rating?, liked_by_me?, report_counts{reason: n}, my_report?}` |
| GET / POST | `/api/engagement/sightings/{id}/comments` | list / add 🔒 |
| PUT | `/api/engagement/sightings/{id}/rating` 🔒 | `{stars}` (0–5; replaces your previous rating) |
| DELETE | `/api/engagement/sightings/{id}/rating` 🔒 | remove your rating (it leaves the average) |
| PUT / DELETE | `/api/engagement/sightings/{id}/like` 🔒 | like / unlike |
| PUT | `/api/engagement/sightings/{id}/report` 🔒 | `{reason}`: flag it (not your own; reporting again changes the reason); the author is notified anonymously |
| DELETE | `/api/engagement/sightings/{id}/report` 🔒 | withdraw your report |
| GET | `/internal/engagement/histogram?sighting_ids=` | ratings histogram 0..5 |

**Reports** are anonymous: the author's notification has no `actor_id` and names no one. Its text sums
up every report so far ("Your sighting X was reported by 2 people: wrong location, spam or not a real
sighting"), since the inbox merges them into one notification per sighting. Counts per
reason are public, and the app warns readers once 2 or more people gave the same reason. There is no
moderator console; a real deployment would add a review queue and hide content past a threshold.

### 4.4 lists-service (favourite lists)

```
lists(id PK, owner_id, name, created_at)
list_items(list_id FK, sighting_id, added_at)    PK(list_id, sighting_id)
```

| Method | Path | Description |
|---|---|---|
| GET / POST | `/api/lists` 🔒 | own lists / create `{name}` |
| PATCH / DELETE | `/api/lists/{id}` 🔒 | rename / delete |
| GET | `/api/lists/{id}` 🔒 | list with sighting ids |
| PUT / DELETE | `/api/lists/{id}/items/{sightingId}` 🔒 | add / remove |

### 4.5 messages-service (messaging and sharing)

```
messages(id PK, sender_id, sender_username, recipient_id, recipient_username, body,
         sighting_id?, sighting_title?, created_at, read_at?)
```

Usernames and the shared sighting's title are copied when the message is sent, so conversations
still read well when users- or sightings-service is down. Sending checks that the recipient and
the sighting exist (404 if not); if those services can't be reached the message is still
delivered (graceful degradation).

| Method | Path | Description |
|---|---|---|
| GET | `/api/messages/conversations` 🔒 | one row per other user: last message, time, unread count |
| GET | `/api/messages/with/{userId}?after_id=` 🔒 | thread, oldest first (latest 100, or only newer than `after_id` for polling); marks theirs as read |
| POST | `/api/messages/with/{userId}` 🔒 | `{body, sighting_id?, recipient_username?}` — sharing = message with `sighting_id` |
| GET | `/api/messages/unread-count` 🔒 | `{count}` for the badge |

### 4.6 notifications-service

```
notifications(id PK, user_id, type, actor_id?, actor_username, text, sighting_id?, created_at, read)
type ∈ NEW_SIGHTING | COMMENT | RATING | LIKE | FOLLOW | MESSAGE | REPORT
```

| Method | Path | Description |
|---|---|---|
| GET | `/api/notifications?after_id=&limit=` 🔒 | newest first; `after_id` = only newer (polling) |
| GET | `/api/notifications/unread-count` 🔒 | `{count, latest_id}` for the badge and the poller |
| POST | `/api/notifications/read` 🔒 | mark all read |
| POST | `/api/notifications/{id}/read` 🔒 | mark one read |
| POST | `/internal/events` | producers push events (fan-out done by the producer); inbox pruned to 200 per user |

**No flooding:** reactions that can be undone and redone (LIKE, RATING, FOLLOW) are merged: a repeat from the
same person about the same sighting (or the same follow) within 24 h updates the existing notification's text
(e.g. the new number of stars) instead of adding one, so no new phone notification either. Comments, messages
and new sightings are always new content and never merged. Reports are anonymous (no actor), so they merge
per sighting: several reports on one sighting within 24 h are one notification with the latest reason.
The response says `{created, merged}`.

Producers: sightings (new sighting → followers), engagement (comment, rating, like, report → author),
users (follow), messages (message or shared sighting → recipient). `actor_id` and
`sighting_id` let the app open the right screen (chat, profile or sighting).

### 4.7 stats-service (dashboard aggregator, no database)

Owns no data: on each request it asks sightings-service for the user's sightings and
engagement-service for the ratings histogram and what the user gave others. A missing source
gives a partial answer (`partial: true`, `unavailable: ["engagement"]`) instead of an error.
Totals still work with engagement down, because sightings-service keeps the denormalised counters.

| Method | Path | Description |
|---|---|---|
| GET | `/api/stats/me` 🔒 | `{totals{sightings, live, imported, views, likes, comments, ratings, avg_rating}, per_category[], per_month[6], top_sightings[3], rating_histogram[6], given{likes, ratings, comments}, badges[], partial, unavailable[], generated_at}` |
| GET | `/api/stats/users/{id}/badges` | Anyone's badges, for profiles: `{badges[], partial}` |

Internal sources: `GET /internal/sightings?author_id=` (sightings),
`GET /internal/engagement/histogram?sighting_ids=` and
`GET /internal/engagement/users/{id}/given` (engagement), `GET /users/{id}` (followers count).

**Achievement badges** are worked out on each request from the same sources, so nothing new is
stored and nothing can get out of sync. Each badge is `{id, title, description, target,
current, earned}`, sorted earned first, then the closest to being earned. If the service a badge
depends on is down, its `current` is `null` ("can't check right now") and the rest still show.

| Badge | Target | Source |
|---|---|---|
| First sighting · Field regular | 1 · 10 sightings | sightings |
| Field recorder | 5 live sightings (captured with the phone's sensors) | sightings |
| Sound hunter | 3 sightings with a recorded sound | sightings |
| Birder · Botanist | 5 bird · 5 plant sightings | sightings |
| All-rounder | sightings in 5 categories | sightings |
| Explorer | two live sightings ≥ 10 km apart (haversine; hand-set locations don't count) | sightings |
| Crowd favourite | 10 likes on one sighting | sightings (denormalised counter) |
| Critic · Commentator | 10 ratings · 10 comments given | engagement |
| Well followed | 5 followers | users |

## 5. Android app

Kotlin, Jetpack Compose (Material 3), MVVM with unidirectional data flow, Navigation Compose,
Room, DataStore, Retrofit + kotlinx.serialization, WorkManager, Coil, Fused Location Provider,
SensorManager, osmdroid (OpenStreetMap map view: free, no API key). Manual dependency injection through an `AppContainer` (same idea as the labs'
repository providers and ViewModel factories).

### Modules

| Module | Content |
|---|---|
| `:app` | Application + AppContainer, MainActivity (deep links), NavHost, icon-only bottom bar (Feed, Map, Post, Messages, Profile) with badges, help screen (How Sightings works, shown once on the first start) |
| `:core:data` | domain models, Retrofit APIs + DTOs, Room cache, DataStore session, repositories, connectivity observer, upload queue worker, inbox poller + system notifications |
| `:core:ui` | theme, shared composables (sighting card and tile, banners, avatar, achievement badges, sound player), window-size helper |
| `:feature:auth` | login, register (with interests) |
| `:feature:feed` | For you / Explore, one search box for sightings or people, category filter, sort |
| `:feature:sighting` | detail, comments, tap-or-slide rating (0–5) with remove, like, add to list, share, report (with warnings once 2+ people agree) |
| `:feature:capture` | camera capture, gallery import (with an optional location set by hand on a map), permissions, location + sensors, publish |
| `:feature:profile` | profile, edit profile, follow, followers/following |
| `:feature:lists` | favourite lists |
| `:feature:messages` | conversations, chat, send a sighting to someone |
| `:feature:notifications` | activity inbox, notification permission |
| `:feature:dashboard` | My statistics: totals, ratings histogram and monthly history (Canvas bar charts), categories, top sightings, activity given; last copy kept for offline |
| `:feature:map` | sightings map (osmdroid in Compose): pins for the visible area from the cache then the server, category filter (chips double as the legend), photo pins when zoomed in, my location, card for the tapped pin, directions |

Dependency rule: features depend on `:core:*` only, never on each other; `:app` wires them.

### Per-screen pattern

`XxxRoute` (stateful: gets the ViewModel, collects `uiState` with
`collectAsStateWithLifecycle`) → `XxxScreen` (stateless, previewable) ← `XxxViewModel`
(`StateFlow<XxxUiState>`, events as functions) → repository interface.

## 6. Plan (deadline Tue 15 Dec)

| Day | Goal |
|---|---|
| Fri 4 | Setup; skeleton running end to end (register/login + feeds); engagement-service |
| Sat 5 | Sighting detail (comments, rating, like); profile, follow, user search |
| Sun 6 | Capture: camera, gallery import, permissions, GPS, compass/light/pressure, upload |
| Mon 7 | Offline upload queue + connectivity banner; lists |
| Tue 8 | Messages + sharing; notifications service + worker |
| Wed 9 | Stats service + dashboard; personalised feed polish |
| Thu 10 | Graceful degradation cases; unit tests + 1 UI test |
| Fri 11 | Bug fixing on a real device; demo seed data |
| Sat 12 | **Feature freeze** at end of day; start report |
| Sun 13 | Report + diagrams |
| Mon 14 | Demo video; final checks |
| Tue 15 | Submit |

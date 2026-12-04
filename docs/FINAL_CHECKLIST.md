# Final steps checklist (before screenshots, video and submission)

## Clean demo data
- [ ] Remove the test sightings posted while testing (e.g. the joke photos on **tiago_wild**'s
      profile). The full reset below deletes them; if you skip the reset, delete them one by one.
- [ ] Full reset: `docker compose down -v` → `docker compose up` → `python scripts/seed.py`
      (seed with the real photos from friends, with their permission)
- [ ] Phone: Settings → Apps → Sightings → Storage → **Clear data** (removes cached test posts)
- [ ] 2–3 live captures with the app on the phone, outdoors (real GPS, compass, light)

## Before the presentation
- [ ] Install the final version on the phone the evening before
- [ ] Start Docker + `docker compose up` 10 minutes early; plug in the phone; `adb reverse`
- [ ] Demo video ready as a backup

## Polish backlog (found while testing; do on polish day if time allows)
- [ ] Landscape layout: feed is unusable sideways (top bar, tabs and chips take the whole height) → two-column grid when wide
- [ ] View farming: opening your own sighting repeatedly inflates its views → don't count the author's own views, and count each user at most once per sighting per day

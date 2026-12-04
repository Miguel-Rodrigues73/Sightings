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

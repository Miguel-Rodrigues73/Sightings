"""Act as another demo user from the laptop, so a single phone can show notifications and chat live.

Usage (backend running, demo users seeded):
  python scripts/act_as.py rui.trails message tiago_wild "Did you see the egret?"
  python scripts/act_as.py rui.trails share   tiago_wild 12
  python scripts/act_as.py rui.trails like    12
  python scripts/act_as.py rui.trails comment 12 "Great shot!"
  python scripts/act_as.py rui.trails follow  tiago_wild
  python scripts/act_as.py rui.trails report  12 WRONG_LOCATION
    (reasons: INAPPROPRIATE, WRONG_LOCATION, WRONG_CATEGORY, SPAM)
Needs: pip install httpx
"""
import argparse
import sys

import httpx

PASSWORD = "password123"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("actor", help="username to act as (password: password123)")
    parser.add_argument("action", choices=["message", "share", "like", "comment", "follow", "report"])
    parser.add_argument("target", help="a username (message, share, follow) or a sighting id (like, comment, report)")
    parser.add_argument("extra", nargs="?", default="", help="message or comment text, the sighting id to share, or the report reason")
    parser.add_argument("--base", default="http://localhost:8080")
    args = parser.parse_args()

    api = httpx.Client(base_url=args.base, timeout=10)
    login = api.post("/api/auth/login", json={"username": args.actor, "password": PASSWORD})
    if login.status_code != 200:
        sys.exit(f"Can't log in as {args.actor}: {login.status_code} {login.text}")
    headers = {"Authorization": f"Bearer {login.json()['token']}"}

    def user_id(username: str) -> int:
        matches = [u for u in api.get("/api/users", params={"q": username}).json() if u["username"] == username]
        if not matches:
            sys.exit(f"No user called {username}")
        return matches[0]["id"]

    if args.action == "message":
        response = api.post(f"/api/messages/with/{user_id(args.target)}", json={"body": args.extra}, headers=headers)
    elif args.action == "share":
        body = {"body": "", "sighting_id": int(args.extra)}
        response = api.post(f"/api/messages/with/{user_id(args.target)}", json=body, headers=headers)
    elif args.action == "like":
        response = api.put(f"/api/engagement/sightings/{int(args.target)}/like", headers=headers)
    elif args.action == "comment":
        body = {"text": args.extra or "Great find!"}
        response = api.post(f"/api/engagement/sightings/{int(args.target)}/comments", json=body, headers=headers)
    elif args.action == "report":
        body = {"reason": (args.extra or "WRONG_LOCATION").upper()}
        response = api.put(f"/api/engagement/sightings/{int(args.target)}/report", json=body, headers=headers)
    else:
        response = api.post(f"/api/users/{user_id(args.target)}/follow", headers=headers)

    print(response.status_code, response.text[:200])


if __name__ == "__main__":
    main()

"""Service-to-service HTTP calls.

Every helper returns None (or False) instead of raising when the other service is down or slow.
Callers decide how to degrade.
"""
import logging
from typing import Any

import httpx

from common.config import INTERNAL_TIMEOUT_SECONDS, INTERNAL_TOKEN, NOTIFICATIONS_URL

log = logging.getLogger(__name__)
_HEADERS = {"X-Internal-Token": INTERNAL_TOKEN}


def internal_get(base_url: str, path: str, params: dict[str, Any] | None = None) -> Any | None:
    if not base_url:
        return None
    try:
        response = httpx.get(
            f"{base_url}{path}", params=params, headers=_HEADERS, timeout=INTERNAL_TIMEOUT_SECONDS
        )
        response.raise_for_status()
        return response.json()
    except httpx.HTTPError as exc:
        log.warning("GET %s%s failed: %s", base_url, path, exc)
        return None


def internal_send(method: str, base_url: str, path: str, json: Any) -> bool:
    if not base_url:
        return False
    try:
        response = httpx.request(
            method, f"{base_url}{path}", json=json, headers=_HEADERS, timeout=INTERNAL_TIMEOUT_SECONDS
        )
        response.raise_for_status()
        return True
    except httpx.HTTPError as exc:
        log.warning("%s %s%s failed: %s", method, base_url, path, exc)
        return False


def notify(
    user_ids: list[int],
    type_: str,
    actor_username: str,
    text: str,
    sighting_id: int | None = None,
) -> None:
    """Push an event to notifications-service. Best effort: run it as a BackgroundTask."""
    recipients = sorted(set(user_ids))
    if not recipients:
        return
    internal_send(
        "POST",
        NOTIFICATIONS_URL,
        "/internal/events",
        {
            "user_ids": recipients,
            "type": type_,
            "actor_username": actor_username,
            "sighting_id": sighting_id,
            "text": text,
        },
    )

"""JWT handling.

users-service issues tokens; every other service verifies them locally with the shared secret,
so authentication keeps working even when users-service is down (graceful degradation).
"""
import hmac
from dataclasses import dataclass
from datetime import timedelta

import jwt
from fastapi import Depends, Header, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from common.config import INTERNAL_TOKEN, JWT_SECRET
from common.db import utcnow

ALGORITHM = "HS256"
TOKEN_LIFETIME = timedelta(days=30)

_bearer = HTTPBearer(auto_error=False)


@dataclass(frozen=True)
class CurrentUser:
    id: int
    username: str


def create_token(user_id: int, username: str) -> str:
    now = utcnow()
    payload = {"sub": str(user_id), "username": username, "iat": now, "exp": now + TOKEN_LIFETIME}
    return jwt.encode(payload, JWT_SECRET, algorithm=ALGORITHM)


def _decode(token: str) -> CurrentUser:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=[ALGORITHM])
        return CurrentUser(id=int(payload["sub"]), username=str(payload["username"]))
    except (jwt.PyJWTError, KeyError, ValueError) as exc:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid or expired token") from exc


def optional_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(_bearer),
) -> CurrentUser | None:
    """Visitors get None; a token that is present but invalid is rejected with 401."""
    if credentials is None:
        return None
    return _decode(credentials.credentials)


def require_user(user: CurrentUser | None = Depends(optional_user)) -> CurrentUser:
    if user is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Login required")
    return user


def require_internal(x_internal_token: str | None = Header(default=None)) -> None:
    """Guards /internal endpoints, which the gateway never exposes."""
    if x_internal_token is None or not hmac.compare_digest(x_internal_token, INTERNAL_TOKEN):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Internal endpoint")

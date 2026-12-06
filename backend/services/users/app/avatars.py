"""Profile photos: one square JPEG per user, stored as <user_id>.jpg.

Kept as files named by user id (no database column), so any screen that knows a user id can
show their photo at /api/users/<id>/avatar without the other services storing anything.
"""
import io
import os
from pathlib import Path

from fastapi import HTTPException, UploadFile, status
from PIL import Image, ImageOps, UnidentifiedImageError

AVATAR_DIR = Path(os.getenv("AVATAR_DIR", "./avatars"))
MAX_UPLOAD_BYTES = 15 * 1024 * 1024
SIZE = 320  # px, square


def avatar_path(user_id: int) -> Path:
    return AVATAR_DIR / f"{user_id}.jpg"


async def save_avatar(user_id: int, upload: UploadFile) -> None:
    data = await upload.read()
    if len(data) > MAX_UPLOAD_BYTES:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Photo larger than 15 MB")
    try:
        image = ImageOps.exif_transpose(Image.open(io.BytesIO(data))).convert("RGB")
    except (UnidentifiedImageError, OSError) as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "File is not an image") from exc
    AVATAR_DIR.mkdir(parents=True, exist_ok=True)
    square = ImageOps.fit(image, (SIZE, SIZE))  # centre crop, like a profile picture
    tmp = avatar_path(user_id).with_suffix(".tmp")
    square.save(tmp, "JPEG", quality=85, optimize=True)
    tmp.replace(avatar_path(user_id))  # atomic: readers never see a half-written file


def delete_avatar(user_id: int) -> None:
    avatar_path(user_id).unlink(missing_ok=True)

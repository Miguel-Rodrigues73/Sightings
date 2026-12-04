"""Photo storage: a full-size copy and a thumbnail (served on metered networks)."""
import io
import os
import uuid
from pathlib import Path

from fastapi import HTTPException, UploadFile, status
from PIL import Image, ImageOps, UnidentifiedImageError

MEDIA_DIR = Path(os.getenv("MEDIA_DIR", "./media"))
MAX_UPLOAD_BYTES = 15 * 1024 * 1024
FULL_SIZE = 1600
THUMB_SIZE = 480


def ensure_media_dir() -> None:
    MEDIA_DIR.mkdir(parents=True, exist_ok=True)


async def save_photo(upload: UploadFile) -> tuple[str, str]:
    """Returns (photo_file_name, thumb_file_name)."""
    data = await upload.read()
    if len(data) > MAX_UPLOAD_BYTES:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Photo larger than 15 MB")
    try:
        image = Image.open(io.BytesIO(data))
        image = ImageOps.exif_transpose(image).convert("RGB")  # respect phone orientation
    except (UnidentifiedImageError, OSError) as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "File is not an image") from exc

    ensure_media_dir()
    stem = uuid.uuid4().hex
    photo_name, thumb_name = f"{stem}.jpg", f"{stem}_thumb.jpg"

    full = image.copy()
    full.thumbnail((FULL_SIZE, FULL_SIZE))
    full.save(MEDIA_DIR / photo_name, "JPEG", quality=85, optimize=True)

    thumb = image.copy()
    thumb.thumbnail((THUMB_SIZE, THUMB_SIZE))
    thumb.save(MEDIA_DIR / thumb_name, "JPEG", quality=75, optimize=True)
    return photo_name, thumb_name


def delete_files(*names: str) -> None:
    for name in names:
        (MEDIA_DIR / name).unlink(missing_ok=True)

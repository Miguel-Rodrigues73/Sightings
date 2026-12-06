"""Media storage: photos (a full-size copy and a thumbnail, served on metered networks) and sounds."""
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


MAX_AUDIO_BYTES = 5 * 1024 * 1024  # ~10 minutes of AAC at 64 kb/s; the app records at most 30 s
AUDIO_EXTENSIONS = {".m4a", ".mp4", ".aac", ".3gp", ".ogg", ".webm", ".mp3", ".wav"}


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


async def save_audio(upload: UploadFile) -> str:
    """Stores a sound recording unchanged (phones record AAC in .m4a). Returns the file name."""
    data = await upload.read()
    if not data:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Sound file is empty")
    if len(data) > MAX_AUDIO_BYTES:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Sound larger than 5 MB")
    extension = Path(upload.filename or "").suffix.lower() or ".m4a"
    content_type = (upload.content_type or "").lower()
    looks_like_audio = content_type.startswith("audio/") or content_type in ("", "application/octet-stream", "video/mp4")
    if extension not in AUDIO_EXTENSIONS or not looks_like_audio:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "File is not a sound recording")
    ensure_media_dir()
    name = f"{uuid.uuid4().hex}{extension}"
    (MEDIA_DIR / name).write_bytes(data)
    return name


def delete_files(*names: str | None) -> None:
    for name in names:
        if name:
            (MEDIA_DIR / name).unlink(missing_ok=True)

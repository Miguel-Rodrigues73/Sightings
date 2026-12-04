import os

SERVICE_NAME = os.getenv("SERVICE_NAME", "service")
JWT_SECRET = os.getenv("JWT_SECRET", "dev-only-jwt-secret-change-me-0123456789")
INTERNAL_TOKEN = os.getenv("INTERNAL_TOKEN", "dev-only-internal-token")
DATABASE_URL = os.getenv("DATABASE_URL", f"sqlite:///./{SERVICE_NAME}.db")

# Base URLs of other services inside the compose network. Empty = feature disabled.
USERS_URL = os.getenv("USERS_URL", "")
SIGHTINGS_URL = os.getenv("SIGHTINGS_URL", "")
ENGAGEMENT_URL = os.getenv("ENGAGEMENT_URL", "")
NOTIFICATIONS_URL = os.getenv("NOTIFICATIONS_URL", "")

# Every service-to-service call is short: a slow dependency must never block a user request.
INTERNAL_TIMEOUT_SECONDS = float(os.getenv("INTERNAL_TIMEOUT_SECONDS", "1.5"))

CATEGORIES: dict[str, str] = {
    "BIRD": "Birds",
    "PLANT": "Plants",
    "INSECT": "Insects",
    "FUNGI": "Fungi",
    "MAMMAL": "Mammals",
    "HERP": "Reptiles & amphibians",
    "OTHER": "Other",
}

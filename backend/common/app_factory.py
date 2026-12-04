import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, Response, status

from common.config import SERVICE_NAME
from common.db import database_is_up, init_db

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


def create_app(title: str, description: str, uses_database: bool = True) -> FastAPI:
    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        if uses_database:
            init_db()
        yield

    app = FastAPI(title=title, description=description, version="1.0.0", lifespan=lifespan)

    @app.get("/health", tags=["health"])
    def health(response: Response) -> dict[str, str]:
        if uses_database and not database_is_up():
            response.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
            return {"status": "degraded", "service": SERVICE_NAME, "database": "down"}
        return {"status": "ok", "service": SERVICE_NAME}

    return app

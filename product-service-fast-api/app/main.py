from contextlib import (
    asynccontextmanager,
)
from re import fullmatch
from uuid import uuid4

import httpx

from fastapi import FastAPI, Request

from app.api.v1.api import (
    api_router,
)

from app.core.config import (
    settings,
)

from app.db.seed import (
    seed_database,
)


@asynccontextmanager
async def lifespan(
    app: FastAPI,
):

    print("🚀 Iniciando Product Service...")

    # ========================================
    # Base de datos
    # ========================================

    if settings.ENABLE_SEED:

        seed_database()

    # ========================================
    # Cliente HTTP compartido para
    # comunicación con User Service
    # ========================================

    timeout = httpx.Timeout(
        settings.USER_SERVICE_TIMEOUT_SECONDS,
        connect=2.0,
    )

    app.state.user_service_client = httpx.AsyncClient(
        base_url=(settings.USER_SERVICE_URL.rstrip("/")),
        timeout=timeout,
        follow_redirects=False,
    )

    print("✅ Product Service inicializado")

    try:

        yield

    finally:

        await app.state.user_service_client.aclose()

        print("🛑 Product Service detenido")


app = FastAPI(
    title=settings.APP_NAME,
    version=settings.APP_VERSION,
    description=("Microservicio de gestión " "de productos y categorías"),
    openapi_url="/openapi.json" if settings.ENABLE_DOCS else None,
    lifespan=lifespan,
)


@app.middleware("http")
async def assign_request_id(request: Request, call_next):
    received = request.headers.get("X-Request-Id", "")
    request_id = received if fullmatch(r"[A-Za-z0-9._-]{1,64}", received) else str(uuid4())
    request.state.request_id = request_id

    response = await call_next(request)
    response.headers["X-Request-Id"] = request_id
    return response


# ============================================
# Health público
# ============================================


@app.get(
    "/health",
    tags=["Health"],
)
def health():

    return {
        "status": "ok",
        "service": settings.APP_NAME,
    }


# ============================================
# API
# ============================================

app.include_router(
    api_router,
    prefix=settings.API_V1_STR,
)

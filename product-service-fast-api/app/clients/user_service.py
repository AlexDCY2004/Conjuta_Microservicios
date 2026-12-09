import httpx
from fastapi import (
    HTTPException,
    status,
)
from pydantic import ValidationError

from app.core.config import settings
from app.schemas.auth import AuthenticatedUser


async def validate_user_token(
    client: httpx.AsyncClient,
    token: str,
    request_id: str | None = None,
) -> AuthenticatedUser:
    headers = {
        "Authorization": (
            f"Bearer {token}"
        ),
    }

    if request_id:
        headers["X-Request-Id"] = (
            request_id[:64]
        )

    # ============================================
    # Llamar al User Service para validar el token
    # ============================================

    try:
        response = await client.get(
            settings.USER_SERVICE_AUTH_ME_PATH,
            headers=headers,
        )

    except httpx.TimeoutException as exc:
        raise HTTPException(
            status_code=status.HTTP_504_GATEWAY_TIMEOUT,
            detail=(
                "Tiempo de espera agotado al contactar "
                "el servicio de autenticación"
            ),
        ) from exc

    except httpx.RequestError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail=(
                "No se pudo conectar con el servicio "
                "de autenticación"
            ),
        ) from exc

    # ============================================
    # Revisar la respuesta del User Service
    # ============================================

    if response.status_code == status.HTTP_401_UNAUTHORIZED:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail=("Token inválido o expirado"),
            headers={
                "WWW-Authenticate": "Bearer",
            },
        )

    if response.status_code >= 400:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail=(
                f"El servicio de autenticación respondió "
                f"con error: {response.status_code}"
            ),
        )

    # ============================================
    # Parsear y devolver el usuario autenticado
    # ============================================

    try:
        data = response.json()
    except (ValueError, ValidationError) as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail=(
                "Respuesta inválida del servicio "
                "de autenticación"
            ),
        ) from exc

    try:
        return AuthenticatedUser(**data)
    except ValidationError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail=(
                "Respuesta inválida del servicio "
                "de autenticación"
            ),
        ) from exc

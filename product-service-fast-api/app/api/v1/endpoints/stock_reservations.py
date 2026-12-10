from hmac import compare_digest
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Header, HTTPException, Request, Response, status
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from app.api.deps import get_db
from app.core.config import settings
from app.crud.stock_reservation import release, reserve


def verify_order_service(
    token: Annotated[str | None, Header(alias="X-Order-Inventory-Token")] = None,
) -> None:
    expected = settings.ORDER_INVENTORY_TOKEN
    if expected is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND)
    if token is None or not compare_digest(token.encode(), expected.encode()):
        raise HTTPException(status.HTTP_403_FORBIDDEN)


class ReservationItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    productId: UUID
    quantity: int = Field(ge=1, le=100, strict=True)


class ReleaseRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    actorId: UUID


class ReserveRequest(ReleaseRequest):
    items: list[ReservationItem] = Field(min_length=1, max_length=50)


router = APIRouter(
    prefix="/internal/stock-reservations",
    dependencies=[Depends(verify_order_service)],
    include_in_schema=False,
)


@router.put("/{order_id}", status_code=status.HTTP_204_NO_CONTENT)
def reserve_stock(
    request: Request, order_id: UUID, payload: ReserveRequest, db: Session = Depends(get_db)
) -> Response:
    quantities = {item.productId: item.quantity for item in payload.items}
    if len(quantities) != len(payload.items):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Productos repetidos en la reserva")

    with db.begin():
        result = reserve(db, order_id, payload.actorId, quantities, request.state.request_id)
    if result == "REJECTED":
        raise HTTPException(status.HTTP_409_CONFLICT, "Stock insuficiente o producto no disponible")
    if result != "RESERVED":
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "La reserva no coincide o ya fue liberada")
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/{order_id}/release", status_code=status.HTTP_204_NO_CONTENT)
def release_stock(
    request: Request, order_id: UUID, payload: ReleaseRequest, db: Session = Depends(get_db)
) -> Response:
    with db.begin():
        released = release(db, order_id, payload.actorId, request.state.request_id)
    if not released:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Reserva inexistente")
    return Response(status_code=status.HTTP_204_NO_CONTENT)

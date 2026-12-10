from uuid import UUID

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.crud.product import apply_audited_changes
from app.models.product import Product
from app.models.stock_reservation import StockReservation


def _locked_reservation(db: Session, order_id: UUID) -> StockReservation | None:
    return db.scalar(
        select(StockReservation).where(StockReservation.order_id == order_id).with_for_update()
    )


def _locked_products(db: Session, quantities: dict[UUID, int]) -> dict[UUID, Product]:
    statement = select(Product).where(Product.id.in_(quantities)).order_by(Product.id).with_for_update()
    return {product.id: product for product in db.scalars(statement)}


def reserve(
    db: Session, order_id: UUID, actor_id: UUID, quantities: dict[UUID, int], request_id: str
) -> str:
    items = [
        {"productId": str(product_id), "quantity": quantity}
        for product_id, quantity in sorted(quantities.items())
    ]
    db.execute(
        insert(StockReservation)
        .values(order_id=order_id, actor_id=actor_id, items=items, status="PENDING")
        .on_conflict_do_nothing(index_elements=[StockReservation.order_id])
    )
    reservation = _locked_reservation(db, order_id)
    if reservation is None:
        raise RuntimeError("No se pudo adquirir el registro de reserva")
    if reservation.items != items or reservation.actor_id != actor_id:
        return "MISMATCH"
    if reservation.status != "PENDING":
        return reservation.status

    products = _locked_products(db, quantities)
    if len(products) != len(quantities) or any(
        not product.estado or product.fecha_eliminacion is not None or product.stock < quantities[product.id]
        for product in products.values()
    ):
        reservation.status = "REJECTED"
        return reservation.status

    for product in products.values():
        apply_audited_changes(db, product, {"stock": product.stock - quantities[product.id]}, actor_id, request_id)
    reservation.status = "RESERVED"
    return reservation.status


def release(db: Session, order_id: UUID, actor_id: UUID, request_id: str) -> bool:
    # Una cancelación que llega primero cierra la reserva sin tocar el stock.
    db.execute(
        insert(StockReservation)
        .values(order_id=order_id, actor_id=actor_id, items=[], status="RELEASED")
        .on_conflict_do_nothing(index_elements=[StockReservation.order_id])
    )
    reservation = _locked_reservation(db, order_id)
    if reservation is None or reservation.status == "PENDING":
        return False
    if reservation.status in ("REJECTED", "RELEASED"):
        reservation.status = "RELEASED"
        return True

    quantities = {UUID(item["productId"]): item["quantity"] for item in reservation.items}
    products = _locked_products(db, quantities)
    if len(products) != len(quantities):
        raise RuntimeError("Falta un producto de una reserva activa")
    for product in products.values():
        apply_audited_changes(db, product, {"stock": product.stock + quantities[product.id]}, actor_id, request_id)
    reservation.status = "RELEASED"
    return True

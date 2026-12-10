from datetime import datetime
from datetime import datetime, timezone

from uuid import UUID

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.product import Product
from app.models.product_audit import ProductAudit
from app.schemas.product import ProductCreate, ProductUpdate


def create_product(db: Session, obj_in: ProductCreate) -> Product:
    db_obj = Product(**obj_in.model_dump())
    db.add(db_obj)
    db.commit()
    db.refresh(db_obj)
    return db_obj


def get_product(db: Session, product_id, *, for_update: bool = False):
    stmt = select(Product).where(
        Product.id == product_id,
        Product.fecha_eliminacion.is_(None),
    )
    if for_update:
        stmt = stmt.with_for_update()
    return db.scalar(stmt)


def get_products(db: Session, skip: int = 0, limit: int = 20):
    stmt = (
        select(Product)
        .where(Product.fecha_eliminacion.is_(None))
        .offset(skip)
        .limit(limit)
        .order_by(Product.nombre.asc())
    )
    return db.scalars(stmt).all()


def update_product(
    db: Session, db_obj: Product, obj_in: ProductUpdate, actor_id: UUID, request_id: str
) -> Product:
    changes = obj_in.model_dump(exclude_unset=True)
    _apply_audited_changes(db, db_obj, changes, actor_id, request_id)
    return db_obj


def delete_product(db: Session, db_obj: Product, actor_id: UUID, request_id: str) -> Product:
    changes = {"estado": False, "fecha_eliminacion": datetime.now(timezone.utc)}
    _apply_audited_changes(db, db_obj, changes, actor_id, request_id)
    return db_obj


def _apply_audited_changes(
    db: Session, product: Product, changes: dict, actor_id: UUID, request_id: str
) -> None:
    if not changes:
        return

    previous = {field: getattr(product, field) for field in changes}
    for field, value in changes.items():
        setattr(product, field, value)

    db.flush()
    db.refresh(product, attribute_names=list(changes))
    for field, old_value in previous.items():
        new_value = getattr(product, field)
        if old_value != new_value:
            db.add(
                ProductAudit(
                    product_id=product.id,
                    actor_id=actor_id,
                    campo=field,
                    valor_anterior=None if old_value is None else str(old_value),
                    valor_nuevo=None if new_value is None else str(new_value),
                    request_id=request_id,
                )
            )

from uuid import UUID

from fastapi import (
    APIRouter,
    Depends,
    HTTPException,
    Query,
    Request,
    status,
)
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import get_db
from app.crud.product import (
    create_product,
    delete_product,
    get_product,
    get_products,
    update_product,
)
from app.schemas.auth import AuthenticatedUser
from app.schemas.product import (
    ProductCreate,
    ProductRead,
    ProductUpdate,
)
from app.security.dependencies import require_roles
from app.security.roles import (
    ADMIN_ONLY,
    PRODUCT_WRITE_ROLES,
    READ_ROLES,
)

# ============================================================
# ROUTER
# ============================================================

router = APIRouter(
    prefix="/products",
    tags=["Products"],
)


# ============================================================
# POST /products
#
# Crear un producto.
#
# Seguridad:
# ADMIN
# OPERADOR
# ============================================================


@router.post(
    "/",
    response_model=ProductRead,
    status_code=status.HTTP_201_CREATED,
)
def create_product_endpoint(
    payload: ProductCreate,
    _current_user: AuthenticatedUser = Depends(require_roles(*PRODUCT_WRITE_ROLES)),
    db: Session = Depends(get_db),
):
    try:
        return create_product(db, payload)
    except IntegrityError:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="Ya existe un producto con ese SKU",
        )


# ============================================================
# GET /products
#
# Listar productos.
#
# Seguridad:
# ADMIN
# OPERADOR
# CLIENTE
# ============================================================


@router.get(
    "/",
    response_model=list[ProductRead],
)
def list_products_endpoint(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    _current_user: AuthenticatedUser = Depends(require_roles(*READ_ROLES)),
    db: Session = Depends(get_db),
):
    skip = (page - 1) * limit

    return get_products(
        db,
        skip=skip,
        limit=limit,
    )


# ============================================================
# GET /products/{product_id}
#
# Consultar un producto por UUID.
#
# Seguridad:
# ADMIN
# OPERADOR
# CLIENTE
# ============================================================


@router.get(
    "/{product_id}",
    response_model=ProductRead,
)
def get_product_endpoint(
    product_id: UUID,
    _current_user: AuthenticatedUser = Depends(require_roles(*READ_ROLES)),
    db: Session = Depends(get_db),
):
    db_obj = get_product(db, product_id)

    if not db_obj:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Producto no encontrado",
        )

    return db_obj


# ============================================================
# PATCH /products/{product_id}
#
# Actualizar parcialmente un producto.
#
# Seguridad:
# ADMIN
# OPERADOR
# ============================================================


@router.patch(
    "/{product_id}",
    response_model=ProductRead,
)
def update_product_endpoint(
    request: Request,
    product_id: UUID,
    payload: ProductUpdate,
    current_user: AuthenticatedUser = Depends(require_roles(*PRODUCT_WRITE_ROLES)),
    db: Session = Depends(get_db),
):
    try:
        with db.begin():
            product = get_product(db, product_id, for_update=True)
            if product is None:
                raise HTTPException(
                    status_code=status.HTTP_404_NOT_FOUND,
                    detail="Producto no encontrado",
                )

            return update_product(db, product, payload, current_user.userId, request.state.request_id)
    except IntegrityError:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=(
                "No fue posible actualizar el producto. "
                "Verifique que el SKU no esté registrado."
            ),
        )


# ============================================================
# DELETE /products/{product_id}
#
# Eliminación lógica de un producto.
#
# Seguridad:
# SOLO ADMIN
# ============================================================


@router.delete(
    "/{product_id}",
    response_model=ProductRead,
    status_code=status.HTTP_200_OK,
    summary="Eliminar producto",
    description="Realiza la eliminación lógica de un producto. Requiere rol ADMIN.",
)
def delete_product_endpoint(
    request: Request,
    product_id: UUID,
    current_user: AuthenticatedUser = Depends(require_roles(*ADMIN_ONLY)),
    db: Session = Depends(get_db),
):
    with db.begin():
        product = get_product(db, product_id, for_update=True)
        if product is None:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Producto no encontrado",
            )

        return delete_product(db, product, current_user.userId, request.state.request_id)

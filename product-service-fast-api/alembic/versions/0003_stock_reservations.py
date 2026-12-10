"""Registro idempotente de reservas de inventario por pedido."""

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects.postgresql import JSONB

revision = "0003_stock_reservations"
down_revision = "0002_product_audit"


def upgrade() -> None:
    op.create_table(
        "stock_reservations",
        sa.Column("order_id", sa.Uuid(), primary_key=True),
        sa.Column("actor_id", sa.Uuid(), nullable=False),
        sa.Column("items", JSONB(), nullable=False),
        sa.Column("status", sa.String(16), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.CheckConstraint(
            "status IN ('PENDING', 'RESERVED', 'REJECTED', 'RELEASED')",
            name="ck_stock_reservations_status",
        ),
    )


def downgrade() -> None:
    op.drop_table("stock_reservations")

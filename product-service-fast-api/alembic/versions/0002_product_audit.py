"""Auditoría de cambios en el catálogo."""

from alembic import op
import sqlalchemy as sa

revision = "0002_product_audit"
down_revision = "0001_catalog"


def upgrade() -> None:
    op.create_table(
        "product_audit",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("product_id", sa.Uuid(), nullable=False),
        sa.Column("actor_id", sa.Uuid(), nullable=False),
        sa.Column("campo", sa.String(64), nullable=False),
        sa.Column("valor_anterior", sa.Text()),
        sa.Column("valor_nuevo", sa.Text()),
        sa.Column("request_id", sa.String(64), nullable=False),
        sa.Column("fecha", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
    )
    op.create_index("ix_product_audit_product_id", "product_audit", ["product_id"])
    op.execute("""
        CREATE FUNCTION reject_product_audit_changes() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
            RAISE EXCEPTION 'product_audit solo admite inserciones';
        END;
        $$
    """)
    op.execute("""
        CREATE TRIGGER product_audit_append_only
        BEFORE UPDATE OR DELETE OR TRUNCATE ON product_audit
        FOR EACH STATEMENT EXECUTE FUNCTION reject_product_audit_changes()
    """)


def downgrade() -> None:
    op.drop_table("product_audit")
    op.execute("DROP FUNCTION reject_product_audit_changes()")

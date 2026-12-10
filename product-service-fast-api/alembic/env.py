from alembic import context

from app.db.base_class import Base
from app.db.session import engine
from app.models.category import Category
from app.models.product import Product
from app.models.product_audit import ProductAudit
from app.models.product_category import ProductCategory
from app.models.stock_reservation import StockReservation

target_metadata = Base.metadata

if context.is_offline_mode():
    context.configure(url=engine.url, target_metadata=target_metadata, literal_binds=True)
    with context.begin_transaction():
        context.run_migrations()
else:
    with engine.connect() as connection:
        context.configure(connection=connection, target_metadata=target_metadata)
        with context.begin_transaction():
            context.run_migrations()

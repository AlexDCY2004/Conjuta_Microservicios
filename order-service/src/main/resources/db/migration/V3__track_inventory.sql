ALTER TABLE orders ADD COLUMN inventory_status VARCHAR(16) NOT NULL DEFAULT 'UNTRACKED';
ALTER TABLE orders ADD COLUMN inventory_actor_id CHAR(36);
ALTER TABLE orders ADD COLUMN inventory_request_id VARCHAR(64);
ALTER TABLE orders ADD COLUMN inventory_retry_at DATETIME(6);

ALTER TABLE orders ADD CONSTRAINT ck_orders_inventory_status CHECK (
    inventory_status IN ('UNTRACKED', 'RESERVING', 'RESERVED', 'REJECTED', 'RELEASING', 'RELEASED')
);
CREATE INDEX idx_orders_inventory_retry ON orders (inventory_status, inventory_retry_at, id);

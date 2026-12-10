GRANT SELECT, INSERT, UPDATE ON order_db.orders TO 'orders_app'@'%';
GRANT SELECT, INSERT ON order_db.order_items TO 'orders_app'@'%';
GRANT SELECT, INSERT ON order_db.order_audit TO 'orders_app'@'%';

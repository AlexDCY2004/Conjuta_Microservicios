CREATE TRIGGER order_audit_no_update BEFORE UPDATE ON order_audit
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order_audit solo admite inserciones';

CREATE TRIGGER order_audit_no_delete BEFORE DELETE ON order_audit
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order_audit solo admite inserciones';

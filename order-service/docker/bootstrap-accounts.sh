#!/bin/sh

configure_orders_accounts() {
    app_password=$(printf '%s' "${ORDER_DB_PASSWORD:?}" | sed "s/'/''/g")
    migrator_password=$(printf '%s' "${ORDER_DB_MIGRATOR_PASSWORD:?}" | sed "s/'/''/g")

    MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?}" mysql --protocol=socket -uroot <<SQL
SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';

CREATE USER IF NOT EXISTS 'orders_app'@'%' IDENTIFIED BY '$app_password';
ALTER USER 'orders_app'@'%' IDENTIFIED BY '$app_password';
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'orders_app'@'%';

CREATE USER IF NOT EXISTS 'orders_migrator'@'%' IDENTIFIED BY '$migrator_password';
ALTER USER 'orders_migrator'@'%' IDENTIFIED BY '$migrator_password';
GRANT SELECT, INSERT, UPDATE ON order_db.* TO 'orders_migrator'@'%' WITH GRANT OPTION;
GRANT DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES, TRIGGER ON order_db.* TO 'orders_migrator'@'%';
SQL
}

configure_orders_accounts

-- Izinler ve roller sabit bir katalogdur (kod: com.smartlogistics.security.Permissions / Roles). Tohum asagida.
CREATE TABLE permissions (
    name        VARCHAR(64)  PRIMARY KEY,
    description VARCHAR(200) NOT NULL
);

CREATE TABLE roles (
    name        VARCHAR(64)  PRIMARY KEY,
    description VARCHAR(200) NOT NULL
);

CREATE TABLE role_permissions (
    role_name       VARCHAR(64) NOT NULL REFERENCES roles (name),
    permission_name VARCHAR(64) NOT NULL REFERENCES permissions (name),
    PRIMARY KEY (role_name, permission_name)
);

CREATE TABLE users (
    id                    UUID         PRIMARY KEY,
    email                 VARCHAR(254) NOT NULL,
    display_name          VARCHAR(200) NOT NULL,
    password_hash         VARCHAR(100) NOT NULL,            -- {bcrypt}... ; parola ASLA acik saklanmaz
    active                BOOLEAN      NOT NULL DEFAULT TRUE,
    store_id              UUID,                              -- STORE_OPERATOR icin magaza kapsami (baska servisin kaydi: FK yok)
    failed_login_attempts INT          NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    last_login_at         TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    version               BIGINT       NOT NULL DEFAULT 0
);

-- E-posta buyuk/kucuk harf duyarsiz benzersizdir.
CREATE UNIQUE INDEX uq_users_email ON users (lower(email));

CREATE TABLE user_roles (
    user_id   UUID        NOT NULL REFERENCES users (id),
    role_name VARCHAR(64) NOT NULL REFERENCES roles (name),
    PRIMARY KEY (user_id, role_name)
);

-- Refresh token'lar yalnizca SHA-256 ozetiyle saklanir (veritabani sizsa bile kullanilamaz).
-- family_id: bir login'den tureyen tum rotasyonlar; yeniden kullanim tespitinde butun aile iptal edilir.
CREATE TABLE refresh_tokens (
    id             UUID        PRIMARY KEY,
    user_id        UUID        NOT NULL REFERENCES users (id),
    family_id      UUID        NOT NULL,
    token_hash     CHAR(64)    NOT NULL,
    issued_at      TIMESTAMPTZ NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    revoked_at     TIMESTAMPTZ,
    revoked_reason VARCHAR(32),
    replaced_by    UUID,
    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

-- ------------------------------------------------------------------ katalog tohumu
INSERT INTO permissions (name, description) VALUES
    ('product:read',        'View products and categories'),
    ('product:write',       'Create and change products and categories'),
    ('warehouse:read',      'View warehouses and locations'),
    ('warehouse:write',     'Create and change warehouses and locations'),
    ('inventory:read',      'View stock, reservations and movements'),
    ('inventory:adjust',    'Receive, issue and correct stock'),
    ('inventory:reserve',   'Create and release stock reservations manually'),
    ('store:read',          'View stores'),
    ('store:write',         'Create stores'),
    ('order:read',          'View orders'),
    ('order:create',        'Create orders'),
    ('order:cancel',        'Cancel orders'),
    ('order:prepare',       'Start preparation and mark orders ready for shipment'),
    ('shipment:read',       'View shipments and tracking'),
    ('shipment:dispatch',   'Dispatch shipments'),
    ('shipment:deliver',    'Confirm deliveries'),
    ('shipment:track',      'Add tracking points to shipments'),
    ('user:manage',         'Manage users and roles'),
    ('notification:manage', 'Manage notification subscriptions and retry failed notifications'),
    ('notification:inbox',  'Read own in-app notifications'),
    ('report:read',         'View reports and dashboards');

INSERT INTO roles (name, description) VALUES
    ('ADMIN',              'Users, roles and system management'),
    ('LOGISTICS_MANAGER',  'Warehouse, order, stock and shipment follow-up'),
    ('WAREHOUSE_OPERATOR', 'Stock receipt, picking and shipment preparation'),
    ('STORE_OPERATOR',     'Creating and following the store''s own orders'),
    ('REPORT_VIEWER',      'Read-only access to reports');

-- ADMIN: tum izinler
INSERT INTO role_permissions (role_name, permission_name) SELECT 'ADMIN', name FROM permissions;

INSERT INTO role_permissions (role_name, permission_name) VALUES
    ('LOGISTICS_MANAGER', 'product:read'), ('LOGISTICS_MANAGER', 'product:write'),
    ('LOGISTICS_MANAGER', 'warehouse:read'), ('LOGISTICS_MANAGER', 'warehouse:write'),
    ('LOGISTICS_MANAGER', 'inventory:read'), ('LOGISTICS_MANAGER', 'inventory:adjust'), ('LOGISTICS_MANAGER', 'inventory:reserve'),
    ('LOGISTICS_MANAGER', 'store:read'), ('LOGISTICS_MANAGER', 'store:write'),
    ('LOGISTICS_MANAGER', 'order:read'), ('LOGISTICS_MANAGER', 'order:create'), ('LOGISTICS_MANAGER', 'order:cancel'),
    ('LOGISTICS_MANAGER', 'order:prepare'),
    ('LOGISTICS_MANAGER', 'shipment:read'), ('LOGISTICS_MANAGER', 'shipment:dispatch'), ('LOGISTICS_MANAGER', 'shipment:deliver'),
    ('LOGISTICS_MANAGER', 'shipment:track'),
    ('LOGISTICS_MANAGER', 'notification:manage'), ('LOGISTICS_MANAGER', 'notification:inbox'), ('LOGISTICS_MANAGER', 'report:read'),

    ('WAREHOUSE_OPERATOR', 'product:read'), ('WAREHOUSE_OPERATOR', 'warehouse:read'),
    ('WAREHOUSE_OPERATOR', 'inventory:read'), ('WAREHOUSE_OPERATOR', 'inventory:adjust'),
    ('WAREHOUSE_OPERATOR', 'order:read'), ('WAREHOUSE_OPERATOR', 'order:prepare'),
    ('WAREHOUSE_OPERATOR', 'shipment:read'), ('WAREHOUSE_OPERATOR', 'shipment:dispatch'), ('WAREHOUSE_OPERATOR', 'shipment:track'),
    ('WAREHOUSE_OPERATOR', 'notification:inbox'),

    ('STORE_OPERATOR', 'product:read'), ('STORE_OPERATOR', 'store:read'), ('STORE_OPERATOR', 'inventory:read'),
    ('STORE_OPERATOR', 'order:read'), ('STORE_OPERATOR', 'order:create'), ('STORE_OPERATOR', 'order:cancel'),
    ('STORE_OPERATOR', 'shipment:read'), ('STORE_OPERATOR', 'shipment:deliver'),
    ('STORE_OPERATOR', 'notification:inbox'),

    ('REPORT_VIEWER', 'product:read'), ('REPORT_VIEWER', 'warehouse:read'), ('REPORT_VIEWER', 'inventory:read'),
    ('REPORT_VIEWER', 'store:read'), ('REPORT_VIEWER', 'order:read'), ('REPORT_VIEWER', 'shipment:read'),
    ('REPORT_VIEWER', 'report:read'), ('REPORT_VIEWER', 'notification:inbox');

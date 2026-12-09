-- Milestone 7: arama ve rapor yonetimi izinleri. V1 degistirilmez (Flyway checksum); katalog ek migration ile genisler.
INSERT INTO permissions (name, description) VALUES
    ('search:read',  'Search products, orders and shipments'),
    ('search:admin', 'Rebuild search indexes'),
    ('report:admin', 'Rebuild the reporting read model');

-- ADMIN: tum izinler (yeni izinler dahil)
INSERT INTO role_permissions (role_name, permission_name)
SELECT 'ADMIN', name FROM permissions WHERE name IN ('search:read', 'search:admin', 'report:admin');

-- Arama herkese acik (magaza operatoru icin sonuclar kendi magazasina daraltilir); yeniden olusturma (search:admin, report:admin) yalnizca ADMIN.
INSERT INTO role_permissions (role_name, permission_name) VALUES
    ('LOGISTICS_MANAGER', 'search:read'), ('WAREHOUSE_OPERATOR', 'search:read'),
    ('STORE_OPERATOR', 'search:read'), ('REPORT_VIEWER', 'search:read');

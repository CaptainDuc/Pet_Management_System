UPDATE roles SET description = 'Nhân viên chăm sóc và vệ sinh thú cưng' WHERE name = 'VETERINARIAN';

INSERT INTO permissions (code, name, module, description)
VALUES ('booking:perform', 'Thực hiện dịch vụ được giao', 'booking', 'Xem lịch được giao, bắt đầu và ghi kết quả chăm sóc')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'VETERINARIAN' AND p.code = 'booking:perform'
ON CONFLICT (role_id, permission_id) DO NOTHING;

DELETE FROM role_permissions rp USING roles r, permissions p
WHERE rp.role_id = r.id AND rp.permission_id = p.id AND r.name = 'VETERINARIAN'
  AND p.code IN ('user:read', 'pet:read', 'pet:write', 'schedule:read',
                 'booking:read', 'booking:create', 'booking:update', 'invoice:read',
                 'medical:read', 'medical:create', 'medical:update');

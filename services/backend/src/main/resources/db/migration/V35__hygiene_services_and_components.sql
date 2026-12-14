ALTER TABLE services ADD COLUMN requires_veterinarian BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE services SET requires_veterinarian = TRUE
WHERE category_id IN (SELECT id FROM service_categories WHERE lower(name) IN ('khám bệnh', 'tiêm phòng'));

CREATE TABLE service_components (
    combo_service_id UUID NOT NULL REFERENCES services(id),
    component_service_id UUID NOT NULL REFERENCES services(id),
    PRIMARY KEY (combo_service_id, component_service_id),
    CHECK (combo_service_id <> component_service_id)
);

INSERT INTO services (id, category_id, name, description, base_price, duration_minutes) VALUES
('ca4e1000-0000-4000-8000-000000000009', 'ca4e0000-0000-4000-8000-000000000001', 'Vệ sinh & nhổ lông tai', 'Vệ sinh tai ngoài; chỉ nhổ lông tai khi phù hợp sau kiểm tra.', 50000, 15),
('ca4e1000-0000-4000-8000-000000000010', 'ca4e0000-0000-4000-8000-000000000001', 'Cắt & mài dũa móng', 'Cắt và mài dũa móng.', 40000, 15),
('ca4e1000-0000-4000-8000-000000000011', 'ca4e0000-0000-4000-8000-000000000001', 'Cạo vệ sinh bàn chân, bụng & hậu môn', 'Làm gọn lông bàn chân, bụng và vùng hậu môn.', 60000, 15),
('ca4e1000-0000-4000-8000-000000000012', 'ca4e0000-0000-4000-8000-000000000001', 'Vắt tuyến hôi chuyên sâu', 'Kiểm tra và thực hiện khi phù hợp; chuyển bác sĩ nếu có dấu hiệu bệnh lý.', 50000, 15),
('ca4e1000-0000-4000-8000-000000000013', 'ca4e0000-0000-4000-8000-000000000001', 'Vệ sinh răng miệng', 'Chải răng và làm sạch bề mặt; không bao gồm lấy cao răng hoặc điều trị nha khoa.', 60000, 15),
('ca4e1000-0000-4000-8000-000000000014', 'ca4e0000-0000-4000-8000-000000000001', 'Chải lông & gỡ rối', 'Chải lông và gỡ rối nhẹ trong 30 phút; đánh giá riêng nếu lông rối nặng.', 90000, 30),
('ca4e1000-0000-4000-8000-000000000015', 'ca4e0000-0000-4000-8000-000000000002', 'Combo vệ sinh toàn diện', 'Vệ sinh tai, móng, cạo vệ sinh và kiểm tra/vắt tuyến hôi khi phù hợp.', 150000, 45),
('ca4e1000-0000-4000-8000-000000000016', 'ca4e0000-0000-4000-8000-000000000002', 'Combo tắm & vệ sinh trọn gói', 'Tắm sấy cùng vệ sinh tai, móng, cạo vệ sinh và kiểm tra/vắt tuyến hôi khi phù hợp.', 280000, 90)
ON CONFLICT (id) DO NOTHING;

-- Flattened coverage also recognizes the equivalent original catalogue entries.
INSERT INTO service_components (combo_service_id, component_service_id)
SELECT ('ca4e1000-0000-4000-8000-' || lpad(combo::text, 12, '0'))::uuid,
       ('ca4e1000-0000-4000-8000-' || lpad(component::text, 12, '0'))::uuid
FROM (VALUES
    (15,9),(15,10),(15,11),(15,12),(15,3),(15,4),(15,5),
    (16,1),(16,9),(16,10),(16,11),(16,12),(16,3),(16,4),(16,5),
    (6,1),(6,2),(6,3),(6,4),(6,9),(6,10),
    (7,1),(7,2),(7,3),(7,4),(7,5),(7,9),(7,10),(7,11),
    (8,1),(8,2),(8,3),(8,4),(8,5),(8,9),(8,10),(8,11),(8,14)
) AS coverage(combo, component)
ON CONFLICT DO NOTHING;

-- Only equivalent existing qualifications are inherited. New specialist services
-- and new combos require an explicit staff skill (veterinarians remain eligible).
INSERT INTO staff_skills (staff_id, service_id, proficiency_level)
SELECT sk.staff_id, ('ca4e1000-0000-4000-8000-' || lpad(mapping.new_id::text,12,'0'))::uuid, sk.proficiency_level
FROM staff_skills sk JOIN (VALUES (3,9),(4,10),(5,11)) mapping(old_id,new_id)
ON sk.service_id = ('ca4e1000-0000-4000-8000-' || lpad(mapping.old_id::text,12,'0'))::uuid
ON CONFLICT (staff_id,service_id) DO NOTHING;

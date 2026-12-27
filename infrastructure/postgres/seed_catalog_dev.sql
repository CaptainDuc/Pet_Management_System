-- Development only. Run via scripts/apply-catalog-dev.ps1 after reviewing the target.
-- One atomic statement. A failed precondition leaves all services and components intact.
DO $catalog$
DECLARE
    prefix constant text := 'ca4e1000-0000-4000-8000-';
    basic constant uuid := 'ca4e0000-0000-4000-8000-000000000001';
    packages constant uuid := 'ca4e0000-0000-4000-8000-000000000002';
    item record;
    sid uuid;
    children uuid[];
    category uuid;
BEGIN
    IF current_setting('petcare.catalog_dev', true) IS DISTINCT FROM 'on' THEN
        RAISE EXCEPTION 'Development seed requires explicit opt-in';
    END IF;
    LOCK TABLE services, service_components IN SHARE ROW EXCLUSIVE MODE;
    IF NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='47' AND success)
       OR NOT EXISTS (SELECT FROM service_categories WHERE id=basic AND lower(name) NOT LIKE '%combo%')
       OR NOT EXISTS (SELECT FROM service_categories WHERE id=packages AND lower(name) LIKE '%combo%') THEN
        RAISE EXCEPTION 'Expected PetCare V47 and the two standard service categories';
    END IF;
    FOR item IN SELECT * FROM (VALUES
        (1, 'Tắm vệ sinh'),
        (9, 'Vệ sinh & nhổ lông tai'),
        (10, 'Cắt & mài dũa móng'),
        (13, 'Vệ sinh răng miệng')
    ) AS source(n, label) LOOP
        sid := (prefix || lpad(item.n::text,12,'0'))::uuid;
        IF NOT EXISTS (SELECT FROM services WHERE id=sid AND name=item.label AND is_active
                       AND NOT requires_veterinarian AND category_id=basic)
           OR EXISTS (SELECT FROM service_components WHERE combo_service_id=sid) THEN
            RAISE EXCEPTION 'Missing or incompatible standalone service %', item.label;
        END IF;
    END LOOP;
    FOR item IN SELECT * FROM (VALUES
        (17, 'Tắm nhanh và sấy', 'Tắm và sấy, không chải hoàn thiện.', 150000, 45, ARRAY[]::int[]),
        (18, 'Tắm khử mùi', 'Tắm, dùng sản phẩm khử mùi, sấy và chải.', 240000, 75, ARRAY[]::int[]),
        (19, 'Tỉa lông khuôn mặt', 'Chỉ tỉa phần mặt, không vệ sinh quanh mắt.', 80000, 15, ARRAY[]::int[]),
        (20, 'Vệ sinh quanh mắt', 'Làm sạch bên ngoài, không tỉa, không điều trị.', 40000, 15, ARRAY[]::int[]),
        (21, 'Vệ sinh bàn chân', 'Rửa và làm khô, không cạo hoặc cắt móng.', 40000, 15, ARRAY[]::int[]),
        (22, 'Dưỡng đệm chân', 'Thoa sản phẩm đã xác nhận, không gồm rửa.', 50000, 15, ARRAY[]::int[]),
        (23, 'Chải loại bỏ lông rụng', 'Chải chuyên biệt, không gỡ rối hoặc tắm.', 120000, 30, ARRAY[]::int[]),
        (24, 'Ủ dưỡng lông', 'Ủ, hoàn thiện theo sản phẩm, không tính thêm một lần tắm.', 100000, 30, ARRAY[]::int[]),
        (25, 'Combo tắm nhanh và vệ sinh chân', 'Quick Care. Tắm rút gọn, thêm vệ sinh chân riêng.', 175000, 60, ARRAY[17,21]::int[]),
        (26, 'Combo tắm, tai và móng', 'Fresh Care. Tắm vệ sinh, làm sạch tai và cắt mài móng, không cạo hoặc tỉa. Thời lượng 60 phút chỉ dùng thử ở môi trường phát triển.', 240000, 60, ARRAY[1,9,10]::int[]),
        (27, 'Combo vệ sinh răng và tai', 'Dental Care. Chải răng bề mặt và vệ sinh tai, không điều trị.', 95000, 30, ARRAY[13,9]::int[]),
        (28, 'Combo chăm sóc chân và móng', 'Paw Care. Rửa, dưỡng và cắt mài móng, không cạo lông.', 115000, 45, ARRAY[21,22,10]::int[]),
        (29, 'Combo tắm và ủ dưỡng lông', 'Silky Coat. Một lần tắm đầy đủ, một lần ủ.', 280000, 90, ARRAY[1,24]::int[]),
        (30, 'Combo tắm và chải lông rụng', 'De-shedding. Tắm đầy đủ và chải thu gom bổ sung, không gỡ rối.', 290000, 90, ARRAY[1,23]::int[]),
        (31, 'Combo tỉa mặt và vệ sinh quanh mắt', 'Beauty Care. Tỉa phần mặt và làm sạch quanh mắt, không tỉa thân.', 105000, 30, ARRAY[19,20]::int[])
    ) AS source(n, label, details, price, minutes, parts) ORDER BY n LOOP
        sid := (prefix || lpad(item.n::text,12,'0'))::uuid;
        category := CASE WHEN cardinality(item.parts)=0 THEN basic ELSE packages END;
        children := ARRAY(SELECT (prefix || lpad(n::text,12,'0'))::uuid FROM unnest(item.parts) n ORDER BY 1);
        IF EXISTS (SELECT FROM services WHERE id<>sid AND lower(btrim(name))=lower(item.label))
           OR (cardinality(children)>0 AND EXISTS (
             SELECT FROM service_components WHERE combo_service_id<>sid
             GROUP BY combo_service_id HAVING array_agg(component_service_id ORDER BY component_service_id)=children
           )) THEN
            RAISE EXCEPTION 'Existing name or duplicate package for %', item.label;
        END IF;
        IF EXISTS (SELECT FROM services WHERE id=sid) THEN
            -- Never repair an administrator's edit. Keep custom prices, descriptions and durations.
            IF NOT EXISTS (SELECT FROM services WHERE id=sid AND name=item.label AND category_id=category
                         AND is_active AND NOT requires_veterinarian)
               OR children <> ARRAY(SELECT component_service_id FROM service_components
                                    WHERE combo_service_id=sid ORDER BY 1) THEN
                RAISE EXCEPTION 'Existing service % differs. Review it manually.', sid;
            END IF;
        ELSE
            INSERT INTO services(id,category_id,name,description,base_price,duration_minutes,is_active)
            VALUES (sid,category,item.label,item.details,item.price,item.minutes,true);
            INSERT INTO service_components(combo_service_id,component_service_id) SELECT sid,unnest(children);
        END IF;
    END LOOP;
END
$catalog$;

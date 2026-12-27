-- Remove the seed prefix, preserving care results and the no-charge notice.
UPDATE pets SET notes = substr(notes, length('[DEMO AI] ') + 1)
WHERE notes LIKE '[DEMO AI] %';

UPDATE bookings SET notes = substr(notes, length('[DEMO AI] ') + 1)
WHERE notes LIKE '[DEMO AI] %';

UPDATE booking_items SET care_result = substr(care_result, length('[DEMO AI] ') + 1)
WHERE care_result LIKE '[DEMO AI] %';

UPDATE booking_items SET notes = substr(notes, length('[DEMO AI] ') + 1)
WHERE notes LIKE '[DEMO AI] %';

UPDATE pets SET notes = replace(notes, 'Thông tin và dị ứng dùng để demo.', 'Thông tin và dị ứng chỉ dùng để minh họa.')
WHERE notes LIKE '%Thông tin và dị ứng dùng để demo.';

-- Saved booking drafts and replies contain copies of the notes. Limit replacements
-- to the generated text so that free-form conversation history stays intact.
UPDATE booking_chat_sessions
SET state = replace(replace(state, '"careNotes":"[DEMO AI] ', '"careNotes":"'),
                    'Nhân viên ghi: “[DEMO AI] ', 'Nhân viên ghi: “'),
    last_response = replace(replace(last_response, '"careNotes":"[DEMO AI] ', '"careNotes":"'),
                            'Nhân viên ghi: “[DEMO AI] ', 'Nhân viên ghi: “')
WHERE state LIKE '%[DEMO AI] %' OR last_response LIKE '%[DEMO AI] %';

UPDATE permissions
SET name = 'Dùng trợ lý PetCare', description = 'Gửi tin nhắn cho trợ lý PetCare'
WHERE code = 'ai:chat' AND name = 'Dùng trợ lý AI' AND description = 'Gửi tin nhắn tới AI và RAG';

-- Only update known sample labels. Login addresses and transaction identifiers stay unchanged.
UPDATE users SET full_name = 'Minh Anh'
WHERE full_name = 'Minh Anh Demo' AND email LIKE '%@petcare.invalid';

UPDATE staff SET position = 'Nhân viên đặt lịch', bio = 'Hỗ trợ khách hàng đặt lịch.'
WHERE position = '[DEMO] Booking test staff' AND bio = 'Demo only'
  AND user_id IN (SELECT id FROM users WHERE email LIKE '%@petcare.invalid');

UPDATE service_categories SET name = 'Kiểm thử đặt lịch'
WHERE name = '[DEMO] Kiem thu dat lich';

UPDATE services SET name = 'Khám thú cưng (30 phút)', description = 'Giá minh họa, không phải giá áp dụng tại phòng khám.'
WHERE name = '[DEMO] Kham thu cung - 30 phut' AND NOT is_active
  AND description = 'DEMO: gia mau de thu dat lich, khong phai bang gia thuc te.';

UPDATE product_order_items SET product_name = substr(product_name, length('[DEMO] ') + 1)
WHERE product_name LIKE '[DEMO] %'
  AND order_id IN (SELECT id FROM product_orders WHERE payment_method = 'DEMO');

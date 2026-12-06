# Hướng dẫn cập nhật docs/csdl_pet_manager.docx

> File Word này là **thiết kế cũ (legacy design)** — schema logic trước khi triển khai. Implementation thực tế đã khác biệt đáng kể do các Flyway migrations (đặc biệt V34 xóa multi-branch, V13 booking_item_slots, V20/V24 shifts+schedules).

**Khuyến nghị:** Đánh dấu file này là **"Legacy Design — Không còn phản ánh schema hiện tại"**. Tạo file mới `docs/CURRENT_SCHEMA.md` (hoặc dùng `docs/erd.md` đã có) làm tài liệu tham chiếu chính.

---

## Danh sách sự khác biệt chính (Legacy → Actual)

| # | Legacy Design (csdl_pet_manager.docx) | Actual Implementation (Flyway + Code) |
|---|---|---|
| 1 | **Bảng `branches` + `branch_id` trên staff/bookings/resources/inventory** | **ĐÃ XÓA HOÀN TOÀN (V34)** — Single location |
| 2 | **Bảng `veterinarians` riêng** (license_number, specialization, years_experience) | **KHÔNG CÓ** — Bác sĩ = `staff` có `staff_skills.service_id` (medical) |
| 3 | **Bảng `veterinarian_schedules`** với exclusion constraint GiST range `[start,end)` | **THAY BẰNG**: `shifts` (ca cố định) + `schedules` (staff+date+shift UK) + `time_slots` (30p fixed) |
| 4 | **Bảng `appointments`** (appointment_code, veterinarian_id, appointment_date, start_time, end_time) | **THAY BẰNG**: `bookings` + `booking_items` + `booking_item_slots` (multi-slot per item) |
| 5 | **Bảng `appointment_services`** | **THAY BẰNG**: `booking_items` (có `service_id`, `staff_id`, `time_slot_id`, `preferred_staff_id`) |
| 6 | **MedicalRecord có `appointment_id` FK** | **KHÔNG CÓ booking_id/appointment_id** — Chỉ `pet_id` + `veterinarian_id(staff_id)` |
| 7 | **Vaccination có `medical_record_id` FK** | **KHÔNG CÓ medical_record_id** — Độc lập `pet_id` + `veterinarian_id(staff_id)` |
| 8 | **Bảng `coupons` + `coupon_usages`** (per_user_limit transactional) | **CHỈ CÓ**: `promotions` + `promotion_redemptions` (status RESERVED/CONSUMED/RELEASED) |
| 9 | **Bảng `membership_tiers`** (BRONZE/SILVER/GOLD/PLATINUM) + FK từ `user_memberships` | **ENUM TRONG CODE**: `LoyaltyService.TIER_CONFIG` (6 hạng tiếng Việt: CHƯA CÓ HẠNG/ĐỒNG/BẠC/VÀNG/BẠCH KIM/KIM CƯƠNG). `loyalty_accounts.tier` = VARCHAR |
| 10 | **Bảng `inventory_items` + `stock_movements`** | **ĐÃ XÓA (V10)** — Không trong MVP |
| 11 | **Payment tables trong Core DB** (`payments`, `payment_transactions`) | **TÁCH RIÊNG**: Payment Service riêng DB `petcare_payment` (orders, payments, payment_transactions, inbox/outbox) |
| 12 | **Notification tables trong Core DB** | **TÁCH RIÊNG**: Notification Service riêng DB `petcare_notification` |
| 13 | **Không có API Gateway** | **CÓ**: Spring Cloud Gateway port 8000 route 3 services |
| 14 | **Appointment conflict: exclusion constraint** | **Booking conflict**: Unique index `booking_items(time_slot_id)` + `booking_item_slots` |
| 15 | **Role `VETERINARIAN`** | **KHÔNG CÓ** — Chỉ 4 roles: OWNER, STAFF, ADMIN, CUSTOMER |

---

## Các bảng Legacy KHÔNG CÒN TỒN TẠI

```sql
-- Đã drop bởi V34 + V10
DROP TABLE branches;
DROP TABLE veterinarians;
DROP TABLE veterinarian_schedules;
DROP TABLE appointments;
DROP TABLE appointment_services;
DROP TABLE coupons;
DROP TABLE coupon_usages;
DROP TABLE membership_tiers;        -- Thay bằng enum trong code
DROP TABLE user_memberships;        -- Thay bằng loyalty_accounts
DROP TABLE inventory_items;
DROP TABLE stock_movements;
```

> Lưu ý: `membership_tiers` và `user_memberships` được tạo ở V10 nhưng **không được dùng** — Loyalty implementation dùng `loyalty_accounts` + enum `TIER_CONFIG` trong `LoyaltyService.java`.

---

## Các bảng MỚI không có trong Legacy Design

| Bảng | Mô tả | Migration |
|---|---|---|
| `shifts` | Ca làm việc chuẩn (SÁNG 08-12, CHIỀU 13-17, TỐI 17-21) | V20 |
| `schedules` | Staff + work_date + shift_id + available (UK trên 3 cột) | V1 → V24 |
| `time_slots` | Khung giờ 30p fixed từ schedule | V1 → V20/V24 |
| `booking_item_slots` | Many-to-many booking_items ↔ time_slots (1 item = nhiều slot) | V13 |
| `staff_skills` | Staff ↔ Service (UK staff_id, service_id) | V1 → V11 |
| `promotion_redemptions` | Reservation → Consumed/Released khi booking paid/cancelled | V9 |
| `loyalty_accounts` (mới) | user_id, points, tier(VARCHAR), lifetime_points, tier_achieved_at | V1 → V25 |
| `membership_transactions` | EARN/REDEEM/ADJUST/EXPIRE points | V1 → V25 |
| `orders` (Payment DB) | VietQR/SePay order_code, status, booking_id | Payment V1/V2/V3 |
| `payment_events` (Payment DB) | Outbox cho payment.completed events | Payment V3 |
| `notification_templates` | Template code + version + channel | Notif V1 |
| `notification_deliveries` | Per-channel delivery tracking | Notif V1 |

---

## Sửa đổi cột quan trọng trên bảng cũ

| Bảng | Cột cũ | Cột mới / Thay đổi |
|---|---|---|
| `staff` | `branch_id` FK | **ĐÃ XÓA (V34)** |
| `staff` | `position` VARCHAR | Giữ (VD: GROOMER, VET, RECEPTIONIST) |
| `bookings` | `branch_id` FK | **ĐÃ XÓA (V34)** |
| `bookings` | - | `payment_status` (UNPAID/PAID/REFUNDED), `payment_method` (ONLINE/CASH), `paid_at`, `payment_order_code`, `staff_note` |
| `booking_items` | `time_slot_id` FK (1-1) | Giữ + thêm `preferred_staff_id`, `service_duration_minutes`, `started_at`, `completed_at`, `checked_in_at`, `checked_in_by` + **`booking_item_slots` cho multi-slot** |
| `medical_records` | `appointment_id` FK, `vet_name` VARCHAR | **XÓA appointment_id**, `veterinarian_id` FK → `staff.id`, thêm `conclusion`, `symptoms`, `diagnosis`, `treatment`, `next_visit_date` |
| `vaccinations` | `medical_record_id` FK, `vet_name` VARCHAR | **XÓA medical_record_id**, `veterinarian_id` FK → `staff.id`, thêm `batch_number`, `manufacturer` |
| `loyalty_accounts` | `tier` FK → membership_tiers | **tier VARCHAR** (6 giá trị VN), thêm `lifetime_points`, `tier_achieved_at`, `benefits_claimed` JSONB |
| `promotions` | `discount_type` (PERCENTAGE/FIXED_AMOUNT) | Giữ, thêm `min_order_amount`, `max_uses`, `used_count`, `start_date`, `end_date` |

---

## Cross-Service References (Không FK vật lý)

| Core DB | Referenced by | Service |
|---|---|---|
| `users.id` | `payments.owner_id`, `notifications.user_id` | Payment, Notification |
| `bookings.id` | `payments.booking_id`, `orders.booking_id`, `notifications.booking_id` | Payment, Notification |
| `invoices.id` | `payments.invoice_id`, `orders.invoice_id`, `notifications.invoice_id` | Payment, Notification |
| `payments.id` | `notifications.payment_id` | Notification |

> Tất cả là UUID columns, validated qua RabbitMQ events / API snapshots. **Không có FK cross-database.**

---

## Khuyến nghị hành động

1. **Đổi tên file**: `csdl_pet_manager.docx` → `csdl_pet_manager_LEGACY.docx`
2. **Thêm trang bìa/trang đầu**: "⚠️ LEGACY DESIGN — Thiết kế ban đầu, KHÔNG phản ánh schema production hiện tại. Xem `docs/erd.md` cho Physical ERD thực tế từ Flyway migrations."
3. **Tạo file mới** (hoặc dùng `docs/erd.md`): Physical ERD 3 databases (Core, Payment, Notification) như đã có trong `docs/erd.md`
4. **Cập nhật mọi tài liệu tham chiếu** trỏ đến file này → trỏ đến `docs/erd.md` + `docs/architecture.md`

---

## Mapping tài liệu hiện tại

| Mục đích | File tham chiếu |
|---|---|
| Physical ERD (3 DB) | `docs/erd.md` |
| Architecture & Container | `docs/architecture.md` |
| API Contracts | `docs/api-contracts.md` |
| Sequence Diagrams | `docs/sequence-diagrams.md` |
| Product Scope | `PRODUCT.md` |
| Flyway Migrations | `services/backend/src/main/resources/db/migration/V*.sql`, `services/payment-service/...`, `services/notification-service/...` |
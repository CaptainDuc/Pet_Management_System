# Sơ đồ và từ điển dữ liệu

Đối chiếu với PostgreSQL sau khi chạy Flyway. Mỗi nhóm gồm bảng, kiểu cột và khóa ngoại thực tế. Dấu `*` sau tên cột chỉ khóa chính, `?` sau kiểu dữ liệu chỉ cột cho phép giá trị rỗng SQL. Cột tham chiếu liệt kê các khóa ngoại theo dạng `cột → bảng.cột`. Bảng có mặt trong lược đồ chưa chắc được luồng hiện tại sử dụng. Tra ràng buộc đầy đủ bằng `\d+ tên_bảng` trong psql.

## Quan hệ chính của Core

```mermaid
erDiagram
    users ||--o{ user_roles : "có"
    roles ||--o{ user_roles : "gán cho"
    roles ||--o{ role_permissions : "cấp"
    permissions ||--o{ role_permissions : "thuộc"
    users ||--o{ pets : "nuôi"
    users ||--o{ bookings : "đặt"
    pets ||--o{ bookings : "được chăm sóc"
    bookings ||--o{ booking_items : "gồm"
    services ||--o{ booking_items : "được chọn"
    staff ||--o{ schedules : "có ca"
    schedules ||--o{ time_slots : "chia giờ"
    booking_items ||--o{ booking_item_slots : "giữ"
    time_slots ||--o{ booking_item_slots : "được giữ"
    users ||--o{ product_orders : "mua"
    product_orders ||--o{ product_order_items : "gồm"
    product_variants ||--o{ product_order_items : "được chọn"
```

Lịch dùng `schedules`, `time_slots` và `booking_item_slots`. Xem [vòng đời lịch](appointment-lifecycle.md). Hệ thống dùng `loyalty_accounts` để tính điểm và `booking_chat_sessions` để lưu phiên đặt lịch. Kho tài liệu `pet_rag` tách riêng, xem [lược đồ pgvector](../ai/rag/pgvector_bundle/pgvector_schema.sql).

## Nghiệp vụ chính · [Flyway V49](../services/backend/src/main/resources/db/migration/)

| Bảng | Cột và kiểu dữ liệu | Tham chiếu |
|---|---|---|
| `ai_conversations` | `id* uuid`, `user_id uuid`, `title varchar(500)?`, `created_at timestamptz`, `updated_at timestamptz` | `user_id → users.id` |
| `ai_messages` | `id* uuid`, `conversation_id uuid`, `role varchar(20)`, `content text`, `created_at timestamptz` | `conversation_id → ai_conversations.id` |
| `audit_logs` | `id* uuid`, `user_id uuid?`, `action varchar(100)`, `entity_type varchar(100)`, `entity_id uuid?`, `old_value jsonb?`, `new_value jsonb?`, `ip_address varchar(50)?`, `created_at timestamptz` | `user_id → users.id` |
| `auth_email_codes` | `email* varchar(255)`, `purpose* varchar(16)`, `challenge_id uuid`, `code_hash varchar(100)`, `expires_at timestamptz`, `sent_at timestamptz`, `window_started_at timestamptz`, `send_count integer`, `attempts integer`, `consumed boolean`, `full_name varchar(255)?`, `password_hash varchar(100)?`, `phone varchar(20)?` | — |
| `booking_chat_sessions` | `id* uuid`, `customer_id uuid`, `revision bigint`, `state text`, `last_request_id varchar(80)?`, `last_response text?`, `confirmed_booking_id uuid?`, `expires_at timestamptz`, `updated_at timestamptz` | `customer_id → users.id`, `confirmed_booking_id → bookings.id` |
| `booking_customer_messages` | `id* bigint`, `booking_id uuid`, `message text`, `sent_at timestamptz`, `read_at timestamptz?` | `booking_id → bookings.id` |
| `booking_item_slots` | `booking_item_id* uuid`, `time_slot_id* uuid` | `booking_item_id → booking_items.id`, `time_slot_id → time_slots.id` |
| `booking_items` | `id* uuid`, `booking_id uuid`, `service_id uuid`, `staff_id uuid?`, `time_slot_id uuid?`, `status varchar(50)`, `unit_price numeric(12,2)`, `notes text?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `appointment_id uuid?`, `service_duration_minutes integer?`, `started_at timestamptz?`, `completed_at timestamptz?`, `checked_in_at timestamptz?`, `checked_in_by uuid?`, `preferred_staff_id uuid?`, `care_result varchar(2000)?` | `booking_id → bookings.id`, `service_id → services.id`, `staff_id → staff.id`, `time_slot_id → time_slots.id`, `checked_in_by → users.id`, `preferred_staff_id → staff.id` |
| `booking_payment_receipts` | `reference* varchar(80)`, `booking_id uuid`, `received_amount numeric(15,2)`, `refunded_amount numeric(15,2)`, `review_amount numeric(15,2)`, `reason varchar(40)?`, `updated_at timestamptz` | `booking_id → bookings.id` |
| `booking_payment_refunds` | `id* uuid`, `reference varchar(80)`, `amount numeric(15,2)`, `refund_reference varchar(120)`, `note varchar(1000)`, `resolved_by uuid`, `created_at timestamptz` | `reference → booking_payment_receipts.reference`, `resolved_by → users.id` |
| `booking_reminder_dispatches` | `booking_id* uuid`, `reminder_minutes* smallint`, `appointment_start* timestamptz`, `dispatched_at timestamptz`, `reminder_revision* uuid` | `booking_id → bookings.id` |
| `booking_status_history` | `id* uuid`, `booking_id uuid`, `from_status varchar(50)?`, `to_status varchar(50)`, `changed_by uuid`, `reason text?`, `changed_at timestamptz`, `appointment_id uuid?` | `booking_id → bookings.id`, `changed_by → users.id`, `appointment_id → bookings.id` |
| `bookings` | `id* uuid`, `customer_id uuid`, `pet_id uuid`, `promotion_id uuid?`, `status varchar(50)`, `total_amount numeric(12,2)`, `discount_amount numeric(12,2)`, `notes text?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `payment_status varchar(20)`, `payment_method varchar(20)?`, `paid_at timestamptz?`, `payment_order_code varchar(50)?`, `staff_note text?`, `staff_note_at timestamptz?`, `reminder_revision uuid` | `customer_id → users.id`, `pet_id → pets.id`, `promotion_id → promotions.id` |
| `breeds` | `id* uuid`, `name varchar(255)`, `species varchar(100)`, `description text?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `species_id uuid?` | `species_id → pet_species.id` |
| `documents` | `id* uuid`, `filename varchar(500)`, `content text`, `embedding vector(1536)?`, `metadata jsonb?`, `created_at timestamptz` | — |
| `invoice_items` | `id* uuid`, `invoice_id uuid`, `description varchar(500)`, `quantity integer`, `unit_price numeric(12,2)`, `subtotal numeric(12,2)`, `created_at timestamptz` | `invoice_id → invoices.id` |
| `invoices` | `id* uuid`, `booking_id uuid`, `invoice_number varchar(50)`, `total_amount numeric(12,2)`, `issued_at timestamptz`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `status varchar(30)` | `booking_id → bookings.id` |
| `loyalty_accounts` | `id* uuid`, `user_id uuid`, `points bigint`, `tier varchar(50)`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `lifetime_points bigint`, `tier_achieved_at timestamptz?`, `benefits_claimed jsonb?` | `user_id → users.id` |
| `loyalty_transactions` | `id* uuid`, `account_id uuid`, `booking_id uuid?`, `type varchar(50)`, `points bigint`, `description varchar(500)?`, `created_at timestamptz` | `account_id → loyalty_accounts.id`, `booking_id → bookings.id` |
| `medical_records` | `id* uuid`, `pet_id uuid`, `vet_name varchar(255)?`, `diagnosis text?`, `treatment text?`, `notes text?`, `visit_date date`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `pet_id → pets.id` |
| `membership_tiers` | `id* uuid`, `name varchar(50)`, `display_name varchar(100)`, `description text?`, `min_points bigint`, `discount_percentage numeric(5,2)`, `free_shipping boolean`, `priority_support boolean`, `max_active_bookings integer?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `membership_transactions` | `id* uuid`, `membership_id uuid`, `booking_id uuid?`, `type varchar(30)`, `points bigint`, `description text?`, `reference_id uuid?`, `reference_type varchar(100)?`, `created_at timestamptz` | `membership_id → user_memberships.id`, `booking_id → bookings.id` |
| `notification_outbox` | `id* uuid`, `aggregate_type varchar(100)`, `aggregate_id uuid`, `event_type varchar(150)`, `event_version integer`, `payload jsonb`, `occurred_at timestamptz`, `published_at timestamptz?`, `retry_count integer`, `last_error text?` | — |
| `outbox_events` | `id* uuid`, `aggregate_type varchar(100)`, `aggregate_id uuid`, `exchange_name varchar(150)`, `event_type varchar(150)`, `payload text`, `occurred_at timestamptz`, `published_at timestamptz?` | — |
| `permissions` | `id* uuid`, `code varchar(100)`, `name varchar(255)`, `module varchar(100)?`, `description varchar(500)?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `pet_species` | `id* uuid`, `name varchar(100)`, `description text?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `pets` | `id* uuid`, `owner_id uuid`, `breed_id uuid?`, `name varchar(255)`, `species varchar(100)`, `gender varchar(20)?`, `date_of_birth date?`, `weight numeric(6,2)?`, `photo_url text?`, `notes text?`, `is_active boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `allergies varchar(500)?` | `owner_id → users.id`, `breed_id → breeds.id` |
| `product_categories` | `id* uuid`, `code varchar(16)`, `name varchar(60)` | — |
| `product_order_items` | `id* uuid`, `order_id uuid`, `variant_id uuid`, `product_name varchar(150)`, `variant_label varchar(100)`, `quantity integer`, `unit_price numeric(14,0)`, `subtotal numeric(14,0)` | `order_id → product_orders.id`, `variant_id → product_variants.id` |
| `product_orders` | `id* uuid`, `customer_id uuid`, `pet_id uuid?`, `booking_id uuid?`, `pickup_code varchar(12)`, `status varchar(20)`, `total_amount numeric(14,0)`, `discount_amount numeric(14,0)`, `payment_status varchar(20)`, `payment_method varchar(20)`, `paid_at timestamptz?`, `payment_order_code varchar(50)?`, `received_amount numeric(14,2)`, `created_at timestamptz`, `confirmed_at timestamptz?`, `confirmed_by uuid?`, `completed_at timestamptz?`, `completed_by uuid?` | `customer_id → users.id`, `pet_id → pets.id`, `booking_id → bookings.id`, `confirmed_by → users.id`, `completed_by → users.id` |
| `product_variants` | `id* uuid`, `product_id uuid`, `sku varchar(60)`, `label varchar(100)`, `min_weight_kg numeric(6,2)?`, `max_weight_kg numeric(6,2)?`, `price numeric(14,0)`, `is_available boolean`, `is_active boolean` | `product_id → products.id` |
| `products` | `id* uuid`, `category_id uuid`, `name varchar(150)`, `description text?`, `species varchar(4)`, `image_url text?`, `allergen_tags varchar(500)`, `is_active boolean` | `category_id → product_categories.id` |
| `promotion_grants` | `promotion_id* uuid`, `user_id* uuid`, `created_at timestamptz` | `promotion_id → promotions.id`, `user_id → users.id` |
| `promotion_redemptions` | `id* uuid`, `promotion_id uuid`, `booking_id uuid`, `status varchar(20)`, `consumed_at timestamptz?`, `released_at timestamptz?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `promotion_id → promotions.id`, `booking_id → bookings.id` |
| `promotions` | `id* uuid`, `code varchar(50)`, `name varchar(255)`, `discount_type varchar(50)`, `discount_value numeric(12,2)`, `min_order_amount numeric(12,2)?`, `max_uses integer?`, `used_count integer`, `start_date date?`, `end_date date?`, `is_active boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `gift_all_existing boolean` | — |
| `refresh_tokens` | `id* uuid`, `user_id uuid`, `token_hash varchar(64)`, `token_family_id uuid`, `replaced_by_token_id uuid?`, `issued_at timestamptz`, `expires_at timestamptz`, `last_used_at timestamptz?`, `revoked_at timestamptz?`, `revoke_reason varchar(255)?`, `device_id varchar(255)?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `user_id → users.id`, `replaced_by_token_id → refresh_tokens.id` |
| `resources` | `id* uuid`, `name varchar(255)`, `type varchar(100)?`, `capacity integer?`, `is_available boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `reviews` | `id* uuid`, `booking_id uuid`, `customer_id uuid`, `rating integer`, `comment text?`, `is_published boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `booking_id → bookings.id`, `customer_id → users.id` |
| `role_permissions` | `role_id* uuid`, `permission_id* uuid`, `created_at timestamptz` | `role_id → roles.id`, `permission_id → permissions.id` |
| `roles` | `id* uuid`, `name varchar(50)`, `description varchar(500)?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `schedules` | `id* uuid`, `staff_id uuid`, `work_date date`, `start_time time without time zone`, `end_time time without time zone`, `is_available boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `clocked_in_at timestamptz?`, `clocked_out_at timestamptz?` | `staff_id → staff.id` |
| `service_categories` | `id* uuid`, `name varchar(255)`, `description text?`, `icon varchar(255)?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |
| `service_components` | `combo_service_id* uuid`, `component_service_id* uuid` | `combo_service_id → services.id`, `component_service_id → services.id` |
| `services` | `id* uuid`, `category_id uuid?`, `name varchar(255)`, `description text?`, `base_price numeric(12,2)`, `duration_minutes integer`, `is_active boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `requires_veterinarian boolean` | `category_id → service_categories.id` |
| `staff` | `id* uuid`, `user_id uuid`, `position varchar(100)?`, `bio text?`, `is_active boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `user_id → users.id` |
| `staff_skills` | `id* uuid`, `staff_id uuid`, `service_id uuid`, `proficiency_level varchar(50)?`, `created_at timestamptz` | `staff_id → staff.id`, `service_id → services.id` |
| `time_slots` | `id* uuid`, `schedule_id uuid?`, `resource_id uuid?`, `start_time timestamptz`, `end_time timestamptz`, `is_booked boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `schedule_id → schedules.id`, `resource_id → resources.id` |
| `user_memberships` | `id* uuid`, `user_id uuid`, `tier_id uuid`, `points bigint`, `status varchar(30)`, `started_at timestamptz`, `expires_at timestamptz?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `user_id → users.id`, `tier_id → membership_tiers.id` |
| `user_roles` | `user_id* uuid`, `role_id* uuid`, `created_at timestamptz` | `user_id → users.id`, `role_id → roles.id` |
| `users` | `id* uuid`, `email varchar(255)`, `password varchar(255)`, `full_name varchar(255)`, `phone varchar(20)?`, `avatar_url text?`, `role varchar(50)`, `status varchar(50)`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `credential_version integer` | — |
| `vaccinations` | `id* uuid`, `pet_id uuid`, `vaccine_name varchar(255)`, `administered_date date`, `next_due_date date?`, `vet_name varchar(255)?`, `batch_number varchar(100)?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `pet_id → pets.id` |
| `veterinarian_schedules` | `id* uuid`, `veterinarian_id uuid`, `work_date date`, `start_time time without time zone`, `end_time time without time zone`, `is_available boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `veterinarian_id → veterinarians.id` |
| `veterinarians` | `id* uuid`, `user_id uuid`, `license_number varchar(100)`, `specialization varchar(255)?`, `years_experience integer?`, `bio text?`, `consultation_fee numeric(12,2)?`, `is_active boolean`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | `user_id → users.id` |

### Gợi ý dịch vụ và khảo sát · V47 đến V49

| Bảng | Dữ liệu chính | Quan hệ |
|---|---|---|
| `recommendation_requests` | Yêu cầu, mô hình, chế độ xếp hạng và bản chụp đầu vào | Khách hàng, thú cưng và hội thoại nếu có |
| `recommendation_options` | Phương án, điểm, trạng thái và thứ hạng | Thuộc một lượt gợi ý |
| `recommendation_preferences` | Trọng số, số phản hồi, `paused`, `reset_revision`, `control_version` | Một dòng cho mỗi cặp khách và thú cưng có hồ sơ |
| `recommendation_feedback` | Lý do, phiên bản và trọng số trước và sau | Liên kết yêu cầu, phương án và hồ sơ |
| `recommendation_study` | Phiên bản khảo sát, cách trình bày, hai câu trả lời, thời điểm gửi | Khóa chính `customer_id → users.id`. Xóa khi khách rút câu trả lời hoặc tài khoản bị xóa |

## Thanh toán · [Flyway V5](../services/payment-service/src/main/resources/db/migration/)

| Bảng | Cột và kiểu dữ liệu | Tham chiếu |
|---|---|---|
| `inbox_events` | `event_id* uuid`, `event_type varchar(150)`, `payload jsonb`, `received_at timestamptz`, `processed_at timestamptz?`, `failure_reason text?` | — |
| `orders` | `id* uuid`, `order_code varchar(50)`, `invoice_id uuid?`, `invoice_code varchar(100)?`, `description text?`, `total_amount numeric(14,2)`, `status varchar(30)`, `paid_at timestamptz?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint`, `booking_id uuid?`, `product_order_id uuid?` | — |
| `outbox_events` | `id* uuid`, `aggregate_type varchar(100)`, `aggregate_id uuid`, `event_type varchar(150)`, `event_version integer`, `payload jsonb`, `occurred_at timestamptz`, `published_at timestamptz?`, `retry_count integer`, `last_error text?` | — |
| `payment_events` | `id* uuid`, `aggregate_id uuid`, `event_type varchar(100)`, `exchange_name varchar(150)`, `routing_key varchar(150)`, `payload jsonb`, `occurred_at timestamptz`, `published_at timestamptz?` | — |
| `payment_transactions` | `id* uuid`, `payment_id uuid?`, `transaction_type varchar(30)`, `provider varchar(50)`, `provider_transaction_id varchar(255)?`, `provider_event_id varchar(255)?`, `idempotency_key varchar(255)`, `amount numeric(14,2)`, `currency character(3)`, `status varchar(30)`, `request_payload jsonb?`, `response_payload jsonb?`, `failure_code varchar(100)?`, `failure_message text?`, `processed_at timestamptz?`, `created_at timestamptz`, `order_id uuid?`, `sepay_transaction_id bigint?`, `amount_in numeric(14,2)?`, `content text?`, `raw_payload jsonb?` | `payment_id → payments.id`, `order_id → orders.id` |
| `payments` | `id* uuid`, `invoice_id uuid`, `owner_id uuid`, `appointment_id uuid?`, `invoice_code varchar(100)`, `expected_amount numeric(14,2)`, `received_amount numeric(14,2)`, `refunded_amount numeric(14,2)`, `currency character(3)`, `provider varchar(50)?`, `method varchar(50)`, `status varchar(30)`, `paid_at timestamptz?`, `created_at timestamptz`, `updated_at timestamptz`, `version bigint` | — |

## Thông báo · [Flyway V1](../services/notification-service/src/main/resources/db/migration/)

| Bảng | Cột và kiểu dữ liệu | Tham chiếu |
|---|---|---|
| `inbox_events` | `event_id* uuid`, `event_type varchar(150)`, `payload jsonb`, `received_at timestamptz`, `processed_at timestamptz?`, `failure_reason text?` | — |
| `notification_deliveries` | `id* uuid`, `notification_id uuid`, `channel varchar(20)`, `recipient varchar(500)`, `provider varchar(100)?`, `provider_message_id varchar(255)?`, `status varchar(30)`, `attempt_count integer`, `next_attempt_at timestamptz?`, `sent_at timestamptz?`, `last_error text?`, `created_at timestamptz`, `updated_at timestamptz` | `notification_id → notifications.id` |
| `notification_templates` | `id* uuid`, `code varchar(100)`, `version integer`, `channel varchar(20)`, `subject varchar(255)?`, `body_template text`, `active boolean`, `created_at timestamptz` | — |
| `notifications` | `id* uuid`, `user_id uuid?`, `appointment_id uuid?`, `invoice_id uuid?`, `payment_id uuid?`, `template_code varchar(100)?`, `template_version integer?`, `type varchar(100)`, `title varchar(255)`, `body text`, `data jsonb?`, `status varchar(30)`, `is_read boolean`, `read_at timestamptz?`, `scheduled_at timestamptz?`, `created_at timestamptz`, `updated_at timestamptz` | — |
| `outbox_events` | `id* uuid`, `aggregate_type varchar(100)`, `aggregate_id uuid`, `event_type varchar(150)`, `event_version integer`, `payload jsonb`, `occurred_at timestamptz`, `published_at timestamptz?`, `retry_count integer`, `last_error text?` | — |

Các mã người dùng, hóa đơn, lịch hoặc đơn từ Core trong hai dịch vụ còn lại là tham chiếu logic. Đối soát qua API và sự kiện theo [kiến trúc](architecture.md). Không sửa trực tiếp lịch sử Flyway.

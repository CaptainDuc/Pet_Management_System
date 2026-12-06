# Pet Care Platform — Physical ERD (Từ Flyway Migrations Thực Tế)

> Đây là **physical ERD** phản ánh schema thực tế hiện tại từ các Flyway migrations của 3 services: Core Backend (`services/backend`), Payment Service (`services/payment-service`), Notification Service (`services/notification-service`). Multi-branch đã bị xóa hoàn toàn bởi V34.

---

## 1. Core Database (`petcare` — port 5432)

```mermaid
erDiagram
    %% ─── USERS & RBAC ─────────────────────────────────
    users {
        uuid id PK
        string email UK
        string password
        string full_name
        string phone
        string avatar_url
        string role "CUSTOMER|STAFF|OWNER|ADMIN"
        string status "ACTIVE|INACTIVE"
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    roles {
        uuid id PK
        string name UK "OWNER|STAFF|ADMIN|CUSTOMER"
        string description
        timestamp created_at
    }
    user_roles {
        uuid user_id PK, FK
        uuid role_id PK, FK
        timestamp created_at
    }
    permissions {
        uuid id PK
        string code UK
        string name
        string module
        timestamp created_at
    }
    role_permissions {
        uuid role_id PK, FK
        uuid permission_id PK, FK
        timestamp created_at
    }
    refresh_tokens {
        uuid id PK
        uuid user_id FK
        string token_hash UK
        uuid token_family_id
        uuid replaced_by_token_id FK
        timestamp issued_at
        timestamp expires_at
        timestamp last_used_at
        timestamp revoked_at
        string revoke_reason
        string device_id
    }

    %% ─── PETS ─────────────────────────────────────────
    pet_species {
        uuid id PK
        string name UK
        string description
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    breeds {
        uuid id PK
        uuid species_id FK
        string name
        string species "legacy denormalized"
        string description
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    pets {
        uuid id PK
        uuid owner_id FK
        uuid breed_id FK
        string name
        string species "legacy denormalized"
        string gender
        date date_of_birth
        decimal weight
        string photo_url
        string notes
        boolean is_active
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── STAFF & SKILLS ───────────────────────────────
    staff {
        uuid id PK
        uuid user_id FK UK
        string position
        string bio
        boolean is_active
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    staff_skills {
        uuid id PK
        uuid staff_id FK
        uuid service_id FK
        string proficiency_level
        timestamp created_at
        UK (staff_id, service_id)
    }
    services {
        uuid id PK
        uuid category_id FK
        string name
        string description
        decimal base_price
        int duration_minutes
        boolean is_active
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    service_categories {
        uuid id PK
        string name
        string description
        string icon
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── SCHEDULING (shifts + time_slots) ─────────────
    shifts {
        uuid id PK
        string name "SÁNG|CHIỀU|TOÀN NGÀY"
        time start_time
        time end_time
        int slot_duration_minutes
        boolean is_active
        timestamp created_at
        timestamp updated_at
    }
    schedules {
        uuid id PK
        uuid staff_id FK
        uuid shift_id FK
        date work_date
        boolean available
        timestamp created_at
        timestamp updated_at
        bigint version
        UK (staff_id, work_date, shift_id)
    }
    time_slots {
        uuid id PK
        uuid schedule_id FK
        timestamptz start_time
        timestamptz end_time
        boolean is_booked
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── BOOKINGS ─────────────────────────────────────
    bookings {
        uuid id PK
        uuid customer_id FK
        uuid pet_id FK
        uuid promotion_id FK
        string status "PENDING|CONFIRMED|IN_PROGRESS|COMPLETED|CANCELLED|NO_SHOW"
        string payment_status "UNPAID|PAID|REFUNDED"
        string payment_method "ONLINE|CASH"
        decimal total_amount
        decimal discount_amount
        timestamptz paid_at
        string payment_order_code
        string staff_note
        timestamptz staff_note_at
        string notes
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    booking_items {
        uuid id PK
        uuid booking_id FK
        uuid service_id FK
        uuid staff_id FK
        uuid time_slot_id FK
        uuid preferred_staff_id FK
        string status "PENDING|CONFIRMED|IN_PROGRESS|COMPLETED|CANCELLED"
        decimal unit_price
        int service_duration_minutes
        timestamptz started_at
        timestamptz completed_at
        timestamptz checked_in_at
        uuid checked_in_by FK
        string notes
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    booking_item_slots {
        uuid booking_item_id PK, FK
        uuid time_slot_id PK, FK
    }
    booking_status_history {
        uuid id PK
        uuid booking_id FK
        string from_status
        string to_status
        uuid changed_by FK
        string reason
        timestamp changed_at
    }

    %% ─── PROMOTIONS ───────────────────────────────────
    promotions {
        uuid id PK
        string code UK
        string name
        string discount_type "PERCENTAGE|FIXED_AMOUNT"
        decimal discount_value
        decimal min_order_amount
        int max_uses
        int used_count
        date start_date
        date end_date
        boolean is_active
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    promotion_redemptions {
        uuid id PK
        uuid promotion_id FK
        uuid booking_id FK UK
        string status "RESERVED|CONSUMED|RELEASED"
        timestamptz consumed_at
        timestamptz released_at
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── INVOICES ─────────────────────────────────────
    invoices {
        uuid id PK
        uuid booking_id FK
        uuid payment_id FK
        string invoice_number UK
        decimal total_amount
        timestamptz issued_at
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    invoice_items {
        uuid id PK
        uuid invoice_id FK
        string description
        int quantity
        decimal unit_price
        decimal subtotal
        timestamp created_at
    }

    %% ─── LOYALTY ──────────────────────────────────────
    loyalty_accounts {
        uuid id PK
        uuid user_id FK UK
        bigint points
        string tier "CHƯA CÓ HẠNG|ĐỒNG|BẠC|VÀNG|BẠCH KIM|KIM CƯƠNG"
        bigint lifetime_points
        timestamptz tier_achieved_at
        jsonb benefits_claimed
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    membership_transactions {
        uuid id PK
        uuid account_id FK
        uuid booking_id FK
        string type "EARN|REDEEM|ADJUST|EXPIRE"
        bigint points
        string description
        timestamp created_at
    }

    %% ─── MEDICAL (độc lập, KHÔNG gắn booking) ─────────
    medical_records {
        uuid id PK
        uuid pet_id FK
        uuid veterinarian_id FK "= staff.id có skill medical"
        string conclusion
        string symptoms
        string diagnosis
        string treatment
        date visit_date
        date next_visit_date
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    vaccinations {
        uuid id PK
        uuid pet_id FK
        uuid veterinarian_id FK
        string vaccine_name
        date administered_date
        date next_due_date
        string batch_number
        string manufacturer
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── REVIEWS ──────────────────────────────────────
    reviews {
        uuid id PK
        uuid booking_id FK UK
        uuid customer_id FK
        int rating 1-5
        string comment
        boolean is_published
        timestamp created_at
        timestamp updated_at
        bigint version
    }

    %% ─── AI / RAG ─────────────────────────────────────
    documents {
        uuid id PK
        string filename
        text content
        vector embedding
        jsonb metadata
        timestamp created_at
    }
    ai_conversations {
        uuid id PK
        uuid user_id FK
        string title
        timestamp created_at
        timestamp updated_at
    }
    ai_messages {
        uuid id PK
        uuid conversation_id FK
        string role "USER|ASSISTANT|SYSTEM"
        text content
        timestamp created_at
    }

    %% ─── OUTBOX & AUDIT ───────────────────────────────
    outbox_events {
        uuid id PK
        string aggregate_type
        uuid aggregate_id
        string event_type
        int event_version
        jsonb payload
        timestamp occurred_at
        timestamp published_at
        int retry_count
        string last_error
    }
    notification_outbox {
        uuid id PK
        string aggregate_type
        uuid aggregate_id
        string event_type
        int event_version
        jsonb payload
        timestamp occurred_at
        timestamp published_at
        int retry_count
        string last_error
    }
    audit_logs {
        uuid id PK
        uuid user_id FK
        string action
        string entity_type
        uuid entity_id
        jsonb old_value
        jsonb new_value
        string ip_address
        timestamp created_at
    }

    %% ─── RELATIONSHIPS ────────────────────────────────
    users ||--o{ user_roles : ""
    roles ||--o{ user_roles : ""
    roles ||--o{ role_permissions : ""
    permissions ||--o{ role_permissions : ""
    users ||--o{ refresh_tokens : ""

    users ||--o{ pets : ""
    pet_species ||--o{ breeds : ""
    breeds ||--o{ pets : ""

    users ||--o| staff : ""
    staff ||--o{ staff_skills : ""
    services ||--o{ staff_skills : ""
    service_categories ||--o{ services : ""

    shifts ||--o{ schedules : ""
    staff ||--o{ schedules : ""
    schedules ||--o{ time_slots : ""

    users ||--o{ bookings : "customer_id"
    pets ||--o{ bookings : ""
    promotions ||--o{ bookings : ""
    bookings ||--o{ booking_items : ""
    services ||--o{ booking_items : ""
    staff ||--o{ booking_items : "staff_id"
    staff ||--o{ booking_items : "preferred_staff_id"
    time_slots ||--o{ booking_items : ""
    booking_items ||--o{ booking_item_slots : ""
    time_slots ||--o{ booking_item_slots : ""
    bookings ||--o{ booking_status_history : ""

    promotions ||--o{ promotion_redemptions : ""
    bookings ||--o| promotion_redemptions : ""

    bookings ||--o| invoices : ""
    invoices ||--o{ invoice_items : ""

    users ||--o| loyalty_accounts : ""
    loyalty_accounts ||--o{ membership_transactions : ""
    bookings ||--o{ membership_transactions : ""

    pets ||--o{ medical_records : ""
    staff ||--o{ medical_records : "veterinarian_id"
    pets ||--o{ vaccinations : ""
    staff ||--o{ vaccinations : "veterinarian_id"

    bookings ||--o| reviews : ""
    users ||--o{ reviews : "customer_id"

    users ||--o{ ai_conversations : ""
    ai_conversations ||--o{ ai_messages : ""
```

---

## 2. Payment Database (`petcare_payment` — port 5433)

```mermaid
erDiagram
    payments {
        uuid id PK
        uuid invoice_id "external ref to Core DB"
        uuid owner_id "external ref to Core DB"
        uuid appointment_id "external ref to Core DB (legacy)"
        uuid booking_id "external ref to Core DB"
        string invoice_code
        decimal expected_amount
        decimal received_amount
        decimal refunded_amount
        string currency
        string provider
        string method
        string status "PENDING|PROCESSING|PAID|FAILED|PARTIALLY_REFUNDED|REFUNDED|CANCELLED"
        timestamptz paid_at
        timestamp created_at
        timestamp updated_at
        bigint version
        UK (invoice_id)
    }
    payment_transactions {
        uuid id PK
        uuid payment_id FK "nullable"
        uuid order_id FK "nullable"
        string transaction_type "AUTHORIZE|CAPTURE|PAYMENT|REFUND|VOID|FAILURE"
        string provider
        string provider_transaction_id
        string provider_event_id
        string idempotency_key UK
        decimal amount
        string currency
        string status "PENDING|SUCCESS|FAILED"
        jsonb request_payload
        jsonb response_payload
        string failure_code
        string failure_message
        timestamptz processed_at
        timestamp created_at
        bigint sepay_transaction_id "SePay specific"
        decimal amount_in "SePay specific"
        string content "SePay specific"
        jsonb raw_payload "SePay specific"
        UK (provider, provider_transaction_id) WHERE provider_transaction_id IS NOT NULL
        UK (provider, provider_event_id) WHERE provider_event_id IS NOT NULL
        UK (sepay_transaction_id) WHERE sepay_transaction_id IS NOT NULL
    }
    orders {
        uuid id PK
        string order_code UK
        uuid invoice_id "external ref"
        string invoice_code
        text description
        decimal total_amount
        string status "PENDING|PAID|PARTIALLY_PAID|CANCELLED|EXPIRED|UNMATCHED"
        uuid booking_id "external ref to Core DB"
        timestamptz paid_at
        timestamp created_at
        timestamp updated_at
        bigint version
    }
    inbox_events {
        uuid event_id PK
        string event_type
        jsonb payload
        timestamp received_at
        timestamp processed_at
        string failure_reason
    }
    outbox_events {
        uuid id PK
        string aggregate_type
        uuid aggregate_id
        string event_type
        int event_version
        jsonb payload
        timestamp occurred_at
        timestamp published_at
        int retry_count
        string last_error
    }
    payment_events {
        uuid id PK
        uuid aggregate_id
        string event_type
        string exchange_name
        string routing_key
        jsonb payload
        timestamp occurred_at
        timestamp published_at
    }

    orders ||--o{ payment_transactions : "order_id"
    payments ||--o{ payment_transactions : "payment_id"
```

---

## 3. Notification Database (`petcare_notification` — port 5434)

```mermaid
erDiagram
    notification_templates {
        uuid id PK
        string code
        int version
        string channel "EMAIL|SMS|PUSH|IN_APP"
        string subject
        text body_template
        boolean active
        timestamp created_at
        UK (code, version, channel)
    }
    notifications {
        uuid id PK
        uuid user_id "external ref to Core DB"
        uuid appointment_id "external ref (legacy)"
        uuid invoice_id "external ref to Core DB"
        uuid payment_id "external ref to Payment DB"
        uuid booking_id "external ref to Core DB"
        string template_code
        int template_version
        string type
        string title
        text body
        jsonb data
        string status "PENDING|PROCESSING|SENT|PARTIALLY_SENT|FAILED|CANCELLED"
        boolean is_read
        timestamptz read_at
        timestamptz scheduled_at
        timestamp created_at
        timestamp updated_at
    }
    notification_deliveries {
        uuid id PK
        uuid notification_id FK
        string channel "EMAIL|SMS|PUSH|IN_APP"
        string recipient
        string provider
        string provider_message_id
        string status "PENDING|PROCESSING|SENT|FAILED|DEAD_LETTERED"
        int attempt_count
        timestamptz next_attempt_at
        timestamptz sent_at
        string last_error
        timestamp created_at
        timestamp updated_at
        UK (provider, provider_message_id) WHERE provider_message_id IS NOT NULL
    }
    inbox_events {
        uuid event_id PK
        string event_type
        jsonb payload
        timestamp received_at
        timestamp processed_at
        string failure_reason
    }
    outbox_events {
        uuid id PK
        string aggregate_type
        uuid aggregate_id
        string event_type
        int event_version
        jsonb payload
        timestamp occurred_at
        timestamp published_at
        int retry_count
        string last_error
    }

    notifications ||--o{ notification_deliveries : ""
```

---

## 4. Key Differences từ ERD Cũ (Logical)

| Aspect | ERD Cũ (Logical) | ERD Mới (Physical - Thực Tế) |
|---|---|---|
| **Branch/Location** | `branches` table, `branch_id` trên staff/bookings/resources | **Đã xóa hoàn toàn** (V34) — single location |
| **Veterinarian** | Bảng `veterinarians` riêng, `veterinarian_schedules` với exclusion constraint | **Không có bảng veterinarians** — bác sĩ là `staff` có `staff_skills` linking dịch vụ y tế |
| **Appointment** | Bảng `appointments` riêng, `appointment_services` | **Thay bằng `bookings` + `booking_items` + `booking_item_slots`** |
| **Schedule Model** | `veterinarian_schedules` range `[start,end)` GiST exclusion | `shifts` (ca cố định) + `schedules` (staff+date+shift unique) + `time_slots` (30p fixed) |
| **Double Booking Protection** | Exclusion constraint trên appointment range | Unique index trên `booking_items(time_slot_id)` + `booking_item_slots` many-to-many |
| **MedicalRecord** | Có `appointment_id` FK | **KHÔNG có booking_id/appointment_id** — độc lập chỉ `pet_id` + `veterinarian_id(staff)` |
| **Vaccination** | FK `medical_record_id` | **KHÔNG có medical_record_id** — độc lập `pet_id` + `veterinarian_id(staff)` |
| **Loyalty Tiers** | `membership_tiers` table (BRONZE/SILVER/GOLD/PLATINUM) | **Enum trong code** `LoyaltyService.TIER_CONFIG` (CHƯA CÓ HẠNG/ĐỒNG/BẠC/VÀNG/BẠCH KIM/KIM CƯƠNG), `loyalty_accounts.tier` là VARCHAR |
| **Promotion/Coupon** | `promotions` + `coupons` + `coupon_usages` | Chỉ `promotions` + `promotion_redemptions` (không có bảng coupons riêng) |
| **Payment Provider** | VNPay/MoMo/Stripe generic | **SePay webhook + VietQR** (payment-service port 8082) |
| **API Gateway** | Không có | **Spring Cloud Gateway port 8000** route đến 3 services |

---

## 5. Cross-Service References (Không có FK vật lý)

| Core DB Entity | Referenced by | Service |
|---|---|---|
| `users.id` | `payments.owner_id`, `notifications.user_id` | Payment, Notification |
| `bookings.id` | `payments.booking_id`, `orders.booking_id`, `notifications.booking_id` | Payment, Notification |
| `invoices.id` | `payments.invoice_id`, `orders.invoice_id`, `notifications.invoice_id` | Payment, Notification |
| `payments.id` | `notifications.payment_id` | Notification |

Tất cả cross-service IDs là UUID columns thông thường, validated qua events/API snapshots. PostgreSQL FK **chỉ** dùng внутри database của từng service.

---

## 6. Indexes Quan Trọng (Performance)

```sql
-- Core DB
CREATE INDEX idx_pets_owner_id ON pets(owner_id);
CREATE INDEX idx_bookings_customer ON bookings(customer_id);
CREATE INDEX idx_bookings_status ON bookings(status);
CREATE INDEX idx_bookings_pet_id ON bookings(pet_id);
CREATE INDEX idx_bookings_payment_status ON bookings(payment_status);
CREATE UNIQUE INDEX uq_booking_items_active_slot ON booking_items(time_slot_id) WHERE status <> 'CANCELLED';
CREATE UNIQUE INDEX uq_booking_items_staff_slot ON booking_items(staff_id, time_slot_id) WHERE status <> 'CANCELLED';
CREATE INDEX idx_staff_skills_staff_service ON staff_skills(staff_id, service_id);
CREATE INDEX idx_schedules_staff_date ON schedules(staff_id, work_date);
CREATE INDEX idx_time_slots_schedule ON time_slots(schedule_id);
CREATE INDEX idx_promotion_redemptions_promotion ON promotion_redemptions(promotion_id, status);
CREATE INDEX idx_medical_records_pet ON medical_records(pet_id);
CREATE INDEX idx_vaccinations_pet ON vaccinations(pet_id);

-- Payment DB
CREATE INDEX idx_payments_invoice ON payments(invoice_id);
CREATE INDEX idx_payments_booking ON payments(booking_id);
CREATE INDEX idx_payment_transactions_payment ON payment_transactions(payment_id, created_at DESC);
CREATE INDEX idx_payment_transactions_order ON payment_transactions(order_id) WHERE order_id IS NOT NULL;
CREATE INDEX idx_orders_status ON orders(status);
CREATE INDEX idx_orders_booking ON orders(booking_id) WHERE booking_id IS NOT NULL;

-- Notification DB
CREATE INDEX idx_notifications_user_created ON notifications(user_id, created_at DESC);
CREATE INDEX idx_notifications_pending ON notifications(scheduled_at, created_at) WHERE status = 'PENDING';
CREATE INDEX idx_notification_deliveries_retry ON notification_deliveries(next_attempt_at) WHERE status = 'FAILED';
```
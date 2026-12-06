# Pet Care Platform - Sequence Diagrams

> Các flow dưới đây phản ánh kiến trúc thực tế đã triển khai trong `services/backend`, `services/payment-service`, `services/notification-service`, và `services/api-gateway`.

## 1. Login And Refresh Rotation

```mermaid
sequenceDiagram
    actor C as Web/Mobile Client
    participant A as AuthController
    participant AS as AuthService
    participant JWT as JwtService
    participant DB as PostgreSQL

    C->>A: POST /api/v1/auth/login
    A->>AS: authenticate(email, password)
    AS->>JWT: generate access typ=access
    AS->>JWT: generate refresh typ=refresh, jti, familyId
    AS->>DB: store refresh token hash and expiry
    DB-->>AS: session created
    AS-->>C: accessToken and refreshToken

    C->>A: POST /api/v1/auth/refresh
    A->>AS: rotate(refreshToken)
    AS->>JWT: validate typ=refresh
    AS->>DB: lock active token by hash
    alt token is active
        AS->>DB: revoke old token and insert replacement atomically
        AS-->>C: rotated token pair
    else token was already used or revoked
        AS->>DB: revoke token family
        AS-->>C: 401 Unauthorized
    end
```

The raw refresh token is never stored. Normal Bearer authentication accepts only `typ=access`; logout sets `revoked_at` for the selected session or token family.

## 2. Staff Schedule Management (Thực tế)

```mermaid
sequenceDiagram
    actor M as Manager / Staff
    participant SC as ScheduleController
    participant SS as ScheduleService
    participant SR as StaffRepository
    participant DB as PostgreSQL

    M->>SC: POST /api/v1/schedules (CreateScheduleRequest: staffId, date, shiftId, available)
    SC->>SS: createSchedule(request)
    SS->>SR: findById(staffId) → verify staff exists & active
    SS->>DB: INSERT INTO schedules (staff_id, work_date, shift_id, available)
    alt no conflict
        DB-->>SS: schedule created
        SS-->>M: 201 Created (ScheduleResponse)
    else conflict (unique constraint on staff_id, work_date, shift_id)
        DB-->>SS: duplicate key rejected
        SS-->>M: 409 Conflict
    end
```

**Khác biệt so với docs cũ:**
- Không dùng `veterinarian_schedule` hay exclusion constraint range `[start, end)`
- Dùng bảng `schedules` (staff_id, work_date, shift_id, available) – khóa chính tổ hợp unique trên (staff_id, work_date, shift_id)
- `shift_id` tham chiếu bảng `shifts` (V20: standard_shifts) định nghĩa ca cố định (SÁNG/CHIỀU/TOÀN NGÀY)
- Staff được phân công dịch vụ qua `staff_skills` (skill_id liên kết `services`), không dùng role VETERINARIAN riêng
- Staff tự check-in/out qua `GET/PUT /api/v1/schedules/attendance/me` (ScheduleController lines 47-58)

## 3. Create Booking Without Double Booking (Thực tế)

```mermaid
sequenceDiagram
    actor C as Customer
    participant BC as BookingController
    participant BS as BookingService
    participant SC as ScheduleService
    participant DB as PostgreSQL
    participant O as NotificationOutbox

    C->>BC: POST /api/v1/bookings (CreateBookingRequest: petId, items[{serviceId, preferredDate, preferredSlotId}], promotionCode?)
    BC->>BS: create(ownerId, request)
    BS->>DB: verify pet ownership
    BS->>SC: availableSlots(date, serviceId) → kiểm tra khung giờ trống
    BS->>DB: lock time_slots (SELECT ... FOR UPDATE) & check booking_item_slots
    BS->>DB: INSERT booking + booking_items + booking_item_slots (multiple slots per item)
    alt slots available
        DB-->>BS: booking created with reserved slots
        BS->>O: enqueue booking.created in same transaction
        BS-->>C: 201 Created (BookingResponse)
    else slots already booked
        DB-->>BS: booking_item_slots conflict
        BS-->>C: 409 Time slot not available
    end
```

**Khác biệt so với docs cũ:**
- **BookingController** tại `/api/v1/bookings` (không phải AppointmentController)
- **Không dùng exclusion constraint** trên appointment range
- **Locking**: `booking_item_slots` (V13) là bảng nối many-to-many giữa `booking_items` và `time_slots` – một booking item có thể chiếm nhiều slot liên tiếp
- `time_slots` (V1/V20/V24) là khung giờ cố định 30 phút/15 phút định nghĩa trong `shifts`
- Staff được assign tự động theo `staff_skills` khớp `service_id` khi booking confirm/start

## 4. Payment: VietQR / SePay Webhook (Thực tế)

```mermaid
sequenceDiagram
    actor C as Customer
    participant GW as API Gateway (port 8000)
    participant PC as PaymentController (payment-service:8082)
    participant OC as OrderController
    participant SWC as SepayWebhookController
    participant PS as PaymentService / OrderService
    participant DB as PostgreSQL (petcare_payment)
    participant CSB as Core Backend (port 8080)

    C->>GW: POST /api/v1/payments/create (Idempotency-Key, amount, orderInfo, bookingId)
    GW->>PC: forward to payment-service:8082
    PC->>PS: createPayment(request, authHeader)
    PS->>DB: INSERT payment_order (status=PENDING, provider=SEPAY/VIETQR)
    PS->>PS: generate VietQR payload / SePay order code
    PS-->>C: 201 Created (checkoutUrl, orderCode, qrCodeData)

    C->>CSB: (User quét QR / chuyển khoản ngân hàng)

    Note over CSB: Ngân hàng → SePay callback

    CSB->>GW: POST /api/v1/webhooks/sepay (SePayWebhookPayload)
    GW->>SWC: forward to payment-service:8082
    SWC->>PS: handleWebhook(payload)
    PS->>PS: verify signature, amount, orderCode
    PS->>DB: INSERT payment_transaction (unique provider_event_id)
    alt event is new & valid
        PS->>DB: UPDATE payment_order status=PAID
        PS->>CSB: (async via RabbitMQ) booking.markPaid / loyalty.pointsEarned
        PS-->>SWC: 200 WebhookResponse
    else duplicate / invalid
        PS-->>SWC: 200 (idempotent)
    end

    C->>GW: GET /api/v1/orders/{orderCode}/status
    GW->>OC: forward
    OC->>PS: getStatus(orderCode)
    PS-->>C: OrderStatusResponse (PAID/PENDING/FAILED)
```

**Khác biệt so với docs cũ:**
- **Payment Service riêng biệt** chạy port **8082** (không trong core backend)
- **Provider**: **SePay** (webhook `/api/v1/webhooks/sepay`) + **VietQR** (tạo QR code thanh toán) – KHÔNG dùng VNPay/MoMo/Stripe
- **API Gateway (port 8000)** route: `/api/v1/payments/**`, `/api/v1/orders/**`, `/api/v1/webhooks/**` → payment-service
- Idempotency: `Idempotency-Key` header + `provider_event_id` unique constraint trong `payment_transactions`
- Refund: chỉ ghi nhận manual qua `POST /api/v1/bookings/{id}/record-refund` (core backend), không qua gateway thanh toán

## 5. Promotion Validation & Redemption (Thực tế)

```mermaid
sequenceDiagram
    actor C as Customer
    participant GW as API Gateway (8000)
    participant PC as PromotionController (core:8080)
    participant PS as PromotionService
    participant DB as PostgreSQL (petcare)

    C->>GW: POST /api/v1/promotions/validate (code, bookingTotal, customerId?)
    GW->>PC: forward to core-backend:8080
    PC->>PS: validate(code, bookingTotal, customerId)
    PS->>DB: SELECT * FROM promotions WHERE code = ? AND active = true
    PS->>PS: check: date range, global usage_limit, per_user_limit, min_booking_value
    alt valid
        PS-->>C: 200 PromotionValidationResponse (discountAmount, promotionId)
    else invalid
        PS-->>C: 200 PromotionValidationResponse (valid=false, reason)
    end

    Note over C,DB: Khi tạo booking, promotionCode được truyền trong CreateBookingRequest
    C->>GW: POST /api/v1/bookings (..., promotionCode: "SUMMER20")
    GW->>BC: BookingController.create
    BC->>BS: create(..., promotionCode)
    BS->>PC: applyPromotion(promotionCode, bookingTotal, customerId)
    PC->>PS: redeem(promotionCode, customerId, bookingId)
    PS->>DB: lock promotion row
    PS->>DB: check usage_count < limits, insert promotion_usage
    PS->>DB: UPDATE promotions SET usage_count = usage_count + 1
    PS-->>BS: discount snapshot
    BS->>DB: INSERT booking with promotion_id, discount_amount
```

**Khác biệt so với docs cũ:**
- Module **Promotion** (không phải CouponService)
- `promotions` table: `code`, `discount_type` (PERCENT/FIXED), `discount_value`, `usage_limit`, `per_user_limit`, `min_booking_value`, `valid_from/to`
- `promotion_usage` table: `(promotion_id, customer_id, booking_id)` unique
- Endpoint kiểm tra: `POST /api/v1/promotions/validate` (advisory, không consume usage)
- Áp dụng thực tế: truyền `promotionCode` trong `CreateBookingRequest` → BookingService gọi PromotionService.redeem()

## 6. AI Hỗ Trợ Đặt Lịch (Giữ nguyên)

AI chỉ thuộc phạm vi tìm dịch vụ, trả lời thông tin cơ sở đã công bố và gợi ý khung giờ. Không phân tích ảnh để chẩn đoán, kết luận bệnh hay đề xuất điều trị. Trạng thái triển khai thực tế của AI được ghi trong README và hợp đồng API.

## 7. Visit Summary & Vaccination – Medical Record Độc Lập (Thực tế)

```mermaid
sequenceDiagram
    actor V as Veterinarian / Staff (VET role)
    participant MC as MedicalController (core:8080)
    participant MS as MedicalService
    participant DB as PostgreSQL (petcare)
    actor C as Customer

    V->>MC: GET /api/v1/medical/records/pet/{petId} (xem lịch sử)
    MC->>MS: getRecordsByPet(vetId, petId)
    MS->>DB: SELECT * FROM medical_records WHERE pet_id = ?
    DB-->>V: List<MedicalRecord>

    V->>MC: POST /api/v1/medical/records (CreateMedicalRecordRequest: petId, conclusion, symptoms, diagnosis, treatment, nextVisitDate)
    MC->>MS: createRecord(vetPrincipal, request)
    MS->>DB: INSERT medical_records (pet_id, veterinarian_id, conclusion, symptoms, diagnosis, treatment, next_visit_date, created_at)
    MS-->>V: 201 Created MedicalRecord

    opt Có tiêm chủng trong buổi khám
        V->>MC: POST /api/v1/medical/vaccinations (CreateVaccinationRequest: petId, vaccineName, administeredDate, nextDueDate, batchNumber, manufacturer)
        MC->>MS: createVaccination(vetPrincipal, request)
        MS->>DB: INSERT vaccinations (pet_id, veterinarian_id, vaccine_name, administered_date, next_due_date, batch_number, manufacturer)
        MS-->>V: 201 Created Vaccination
    end

    C->>MC: GET /api/v1/medical/records/pet/{petId} (xem lịch sử khám & tiêm)
    MC->>MS: getRecordsByPet + getVaccinationsByPet
    MS->>DB: SELECT * FROM medical_records WHERE pet_id = ?; SELECT * FROM vaccinations WHERE pet_id = ?
    DB-->>C: Lịch sử khám + sổ tiêm chủng
```

**Khác biệt so với docs cũ:**
- **MedicalRecord KHÔNG có `booking_id`** – là entity độc lập chỉ liên kết `pet_id` + `veterinarian_id`
- **Vaccination** cũng độc lập, không gắn với booking/appointment
- Full CRUD đã triển khai: `MedicalController` tại `/api/v1/medical` (records & vaccinations GET/POST/PUT)
- Role yêu cầu: `medical:read`, `medical:create`, `medical:update` (Staff/VET có authority này)
- `dueVaccinations` endpoint: `GET /api/v1/medical/vaccinations/due?days=30` để nhắc tiêm sắp đến hạn
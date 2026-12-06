# Hướng dẫn cập nhật Báo cáo đồ án PetCare.docx

> File Word gốc không thể sửa tự động. Dưới đây là danh sách thay đổi **bắt buộc** để báo cáo khớp với implementation thực tế. Mở file Word, tìm từng mục và cập nhật.

---

## 1. Chương 1: Tổng quan / Giới thiệu

| Mục cũ | Mục mới (cập nhật) |
|---|---|
| "Hệ thống đặt lịch khám thú y đa chi nhánh" | **"Hệ thống đặt lịch dịch vụ Grooming/Spa (tắm, cắt, chải, combo) cho chó/mèo tại một địa điểm duy nhất"** |
| "Bác sĩ thú y (VETERINARIAN) là role riêng" | **"Không có role VETERINARIAN riêng. Bác sĩ thú y là STAFF có skill dịch vụ y tế. Phân công dựa trên staff_skills."** |
| "Medical record gắn với lịch hẹn (appointment)" | **"MedicalRecord & Vaccination ĐỘC LẬP — chỉ liên kết pet_id + staff_id, KHÔNG có booking_id/appointment_id"** |
| "Hệ thống quản lý Pet Hotel, dịch vụ tại nhà" | **"Pet Hotel & Home Service: KHÔNG trong MVP. Chỉ là hướng phát triển tương lai (future direction), chưa có SLA 30 phút."** |
| "3000+ khách hàng, 5000+ dịch vụ/năm, phản hồi 30 phút" | **"Đây là KPIs mong muốn (aspirational), KHÔNG phải metric đã verify. Cần ghi rõ: 'Mục tiêu định hướng, chưa đo lường thực tế'."** |
| "Multi-branch / chi nhánh" | **"Đã xóa hoàn toàn (Flyway V34). Hệ thống single-location."** |

---

## 2. Chương 2: Phân tích yêu cầu / Use Cases

### Use Case Diagram
- Xóa actor "Receptionist" — thay bằng **Staff** (nhân viên thực hiện dịch vụ theo skill)
- Xóa use case "Quản lý chi nhánh", "Đặt lịch tại nhà", "Pet Hotel"
- Thêm use case: **"Quản lý ca làm việc (Shift/Schedule)"**, **"Phân công tự động theo skill"**, **"Thanh toán VietQR/SePay"**, **"Tích điểm Loyalty 5 hạng"**

### User Stories
| Cũ | Mới |
|---|---|
| "Khách đặt lịch khám với bác sĩ" | "Khách đặt lịch **dịch vụ grooming/spa** (tắm/cắt/chải/combo) chọn khung giờ 30p" |
| "Bác sĩ ghi hồ sơ khám vào lịch hẹn" | "Staff (có skill medical) ghi **MedicalRecord độc lập** (không gắn booking)" |
| "Hệ thống hỗ trợ đa chi nhánh" | **XÓA** — single location |
| "Khách dùng voucher đổi điểm" | "Schema hỗ trợ `REDEEM` type trong MembershipTransaction, **chưa triển khai UI/flow**" |

---

## 3. Chương 3: Thiết kế hệ thống / Kiến trúc

### 3.1 Sơ đồ Container (C4 Level 2)
**Cập nhật theo `docs/architecture.md`:**
- Thêm **API Gateway (Spring Cloud Gateway :8000)** giữa Client và 3 services
- 3 databases riêng biệt: `petcare` (5432), `petcare_payment` (5433), `petcare_notification` (5434)
- Payment Service port **8082** (VietQR/SePay), Notification Service port **8083**
- RabbitMQ connect 3 services (Outbox pattern)
- Xóa mọi reference đến "Branch Service" hoặc "Multi-branch"

### 3.2 Sơ đồ ERD
**Thay thế bằng `docs/erd.md` (Physical ERD từ Flyway):**
- Không có bảng `branches`, `veterinarians`, `appointments`, `coupons`
- Có: `shifts`, `schedules`, `time_slots`, `booking_item_slots`, `staff_skills`
- `medical_records` & `vaccinations` **KHÔNG có FK đến booking**
- Loyalty: `loyalty_accounts.tier` là VARCHAR (6 giá trị tiếng Việt), KHÔNG FK đến `membership_tiers`
- Promotion: chỉ `promotions` + `promotion_redemptions`, không có `coupons`

### 3.3 Sequence Diagrams
**Tham khảo `docs/sequence-diagrams.md`:**
- Diagram 2: Veterinarian Schedule → **Staff Schedule (shifts + schedules + time_slots)**
- Diagram 3: AppointmentController → **BookingController /api/v1/bookings**, exclusion constraint → **booking_item_slots locking**
- Diagram 4: VNPay/MoMo/Stripe → **VietQR/SePay webhook + Payment Service 8082**
- Diagram 5: CouponService → **Promotion module (promotions + promotion_redemptions)**
- Diagram 7: MedicalRecord gắn appointment → **MedicalRecord độc lập, Vaccination độc lập**

---

## 4. Chương 4: Triển khai / Implementation

### 4.1 Backend Modules (Core)
| Module cũ | Module mới |
|---|---|
| `appointment` | **`booking`** (Booking, BookingItem, BookingItemSlot, BookingStatusHistory) |
| `veterinary` | **`staff` + `schedule` + `medical`** (tách 3 module) |
| `search` (pg_trgm) | **Chưa triển khai** (ghi chú: planned) |
| `inventory` | **Đã xóa V10** (không trong MVP) |

### 4.2 API Endpoints chính
| Chức năng | Endpoint thực tế |
|---|---|
| Tạo booking | `POST /api/v1/bookings` (BookingController) |
| Xem khung giờ trống | `GET /api/v1/schedules/slots/available` (ScheduleController) |
| Tạo payment VietQR | `POST /api/v1/payments/create` (PaymentController @ payment-service:8082) |
| Webhook SePay | `POST /api/v1/webhooks/sepay` (SepayWebhookController) |
| Validate promotion | `POST /api/v1/promotions/validate` (PromotionController) |
| Medical CRUD | `GET/POST/PUT /api/v1/medical/records`, `/api/v1/medical/vaccinations` |
| Loyalty tiers | `GET /api/v1/loyalty/tiers`, `/discount`, `/next-tier`, `/adjust` |

### 4.3 Database Migrations quan trọng
- **V1**: Schema khởi tạo (có branches, staff, schedules, bookings, medical, loyalty, inventory)
- **V10**: Thêm pet_species, veterinarians, veterinarian_schedules (exclusion constraint), membership_tiers, xóa inventory
- **V13**: `booking_item_slots` (many-to-many booking_items ↔ time_slots)
- **V20**: `shifts` (ca chuẩn Sáng/Chiều/Tối) + time_slots 30p
- **V24**: Doctor day shift (upsert schedules + regenerate time_slots)
- **V25-V27**: Loyalty tier columns, migrate tiers, reconcile từ completed bookings
- **V34**: **XÓA multi-branch hoàn toàn** (drop branches table, branch_id columns, FKs)

---

## 5. Chương 5: Kết quả / Đánh giá

### 5.1 Chức năng đã hoàn thành
- ✅ Đặt lịch grooming/spa (multi-slot, multi-item)
- ✅ Staff schedule (shift-based) + auto-assign by skill
- ✅ Thanh toán VietQR/SePay webhook + tiền mặt
- ✅ Loyalty 5 hạng VN (ĐỒNG→KIM CƯƠNG), earn 1pt/10k từ COMPLETED+PAID
- ✅ Promotion validate + redeem
- ✅ MedicalRecord/Vaccination độc lập full CRUD
- ✅ API Gateway route 3 services
- ✅ RBAC 4 roles (OWNER, STAFF, ADMIN, CUSTOMER)

### 5.2 Chức năng CHƯA làm / Future Work
- ❌ Pet Hotel / Boarding
- ❌ Home Service (dịch vụ tại nhà) — chỉ future direction
- ❌ Voucher redeem UI/flow (schema ready)
- ❌ Multi-branch (đã xóa, không kế hoạch thêm lại)
- ❌ Inventory management
- ❌ Search (pg_trgm) — planned
- ❌ AI chẩn đoán/tư vấn — KHÔNG trong scope

### 5.3 Metrics cần sửa
| Metric báo cáo cũ | Trạng thái thực |
|---|---|
| "3000+ khách hàng" | **Aspirational KPI** — chưa verify |
| "5000+ dịch vụ/năm" | **Aspirational KPI** — chưa verify |
| "Phản hồi 30 phút" | **Future direction (Home Service SLA)** — chưa triển khai |
| "Hỗ trợ đa chi nhánh" | **ĐÃ XÓA (V34)** |

---

## 6. Checklist nhanh trước khi nộp

- [ ] Chương 1: Đổi "đa chi nhánh" → "single-location", xóa Pet Hotel/Home Service khỏi MVP
- [ ] Chương 1: Ghi rõ MedicalRecord độc lập, Loyalty 5 hạng tiếng Việt, earn rate 1pt/10k
- [ ] Chương 2: Use case diagram xóa Receptionist, Branch, Home Service, Pet Hotel
- [ ] Chương 3: Container diagram thêm API Gateway, 3 DB riêng, RabbitMQ, xóa Branch
- [ ] Chương 3: ERD thay bằng physical ERD (docs/erd.md) — không có branches/veterinarians/appointments/coupons
- [ ] Chương 3: Sequence diagrams cập nhật 5 diagram theo docs/sequence-diagrams.md
- [ ] Chương 4: Module list: booking, staff, schedule, medical (không appointment/veterinary/search)
- [ ] Chương 4: API endpoints đúng như implementation (BookingController, ScheduleController, PaymentController, PromotionController, MedicalController, LoyaltyController)
- [ ] Chương 4: Flyway V34 xóa branch — giải thích lý do single-location
- [ ] Chương 5: Danh sách future work đúng (Pet Hotel, Home Service, Voucher UI, Search)
- [ ] Chương 5: Metrics 3000/5000/30p ghi chú "aspirational/unverified"

---

## 7. Mapping tài liệu tham chiếu

| Cần xem | File |
|---|---|
| Architecture & Container | `docs/architecture.md` |
| API Contracts đầy đủ | `docs/api-contracts.md` |
| Physical ERD (3 DB) | `docs/erd.md` |
| Sequence Diagrams | `docs/sequence-diagrams.md` |
| Product Scope & Principles | `PRODUCT.md` |
| Danh mục dịch vụ | `docs/care-services.md` |
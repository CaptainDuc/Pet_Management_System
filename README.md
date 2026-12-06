# PetCare — Nền tảng đặt lịch dịch vụ chăm sóc thú cưng (Grooming/Spa)

PetCare là hệ thống **đặt lịch & quản lý dịch vụ grooming/spa** (tắm, cắt, chải, combo) cho chó/mèo tại **một địa điểm duy nhất**. Y tế (hồ sơ khám, tiêm chủng) là tính năng **bổ sung**, không phải cốt lõi.

## Phạm vi sản phẩm (MVP hiện tại)

### ✅ ĐÃ TRIỂN KHAI
- **Đặt lịch dịch vụ (Booking)**: Khách chọn thú cưng → chọn dịch vụ (tắm/cắt/chải/combo) → chọn khung giờ 30p → tạo booking
- **Quản lý ca làm việc**: Staff có shift (Sáng/Chiều/Tối), time_slots 30 phút, booking_item_slots khóa nhiều slot cho 1 dịch vụ
- **Phân công tự động**: Staff được assign theo `staff_skills` khớp `service_id` (grooming/medical)
- **Thanh toán**: VietQR (tạo QR) + SePay webhook + tiền mặt tại quầy (Payment Service port 8082 riêng biệt)
- **Hóa đơn & Loyalty**: Invoice tự động khi booking COMPLETED+PAID → tích điểm 1đ/10k VNĐ, 5 hạng (ĐỒNG→KIM CƯƠNG) giảm 2-10%
- **Khuyến mãi**: Promotion code validate + redeem khi tạo booking
- **Hồ sơ y tế độc lập**: MedicalRecord & Vaccination chỉ liên kết `pet_id` + `staff_id` (KHÔNG có booking_id)
- **AI hỗ trợ**: Tìm dịch vụ, gợi ý khung giờ, trả lời FAQ (KHÔNG chẩn đoán)

### ❌ NGOÀI PHẠM VI MVP
- Pet hotel / lưu trú thú cưng
- Dịch vụ tại nhà (home service) — chỉ là hướng phát triển tương lai, chưa có SLA 30 phút
- Voucher đổi điểm (schema hỗ trợ `REDEEM` type nhưng chưa có UI/flow)
- Đa chi nhánh (multi-branch) — **đã xóa hoàn toàn V34**
- Quản lý kho/Inventory
- Đơn thuốc, phác đồ điều trị, theo dõi lâm sàng chuyên sâu

## Kiến trúc hệ thống

```
┌─────────────┐     ┌──────────────┐     ┌──────────────────┐     ┌─────────────────────┐
│   Web/Mob   │────▶│ API Gateway  │────▶│  Core Backend    │     │  Payment Service    │
│  (React)    │:80  │  (Spring GW) │:8000│   (Spring Boot)  │:8080│  (Spring Boot)      │:8082
└─────────────┘     └──────────────┘     └────────┬─────────┘     └──────────┬────────┘
                                                   │                      │
                                    ┌──────────────┴──────────┐            │
                                    ▼                         ▼            ▼
                            ┌─────────────┐           ┌──────────────┐ ┌─────────────┐
                            │  PostgreSQL │           │ PostgreSQL   │ │ PostgreSQL  │
                            │   (core)    │           │ (payment)    │ │(notification)│
                            │   :5432     │           │   :5433      │ │   :5434     │
                            └─────────────┘           └──────────────┘ └─────────────┘
                                    │                                            │
                                    └──────────────── RabbitMQ :5672 ────────────┘
```

### Các Service & Database

| Service | Port | Database | Chức năng chính |
|---|---:|---|---|
| **API Gateway** | 8000 | — | Route `/api/v1/**` → core, `/api/v1/payments/**` → payment, `/api/v1/notifications/**` → notification |
| **Core Backend** | 8080 | `petcare` (5432) | Users, Pets, Staff, Schedule, Booking, Invoice, Promotion, Loyalty, Medical, AI |
| **Payment Service** | 8082 | `petcare_payment` (5433) | VietQR order, SePay webhook, PaymentOrder, Transaction |
| **Notification Service** | 8083 | `petcare_notification` (5434) | Email/SMS/Push, Template, Delivery, Inbox/Outbox |

### Tech Stack
- **Backend**: Spring Boot 3.3, Java 21, Spring Data JPA, Flyway, Spring Security 6 + JWT (HS256)
- **Gateway**: Spring Cloud Gateway 4.x
- **Message Broker**: RabbitMQ 3.13 (Transactional Outbox pattern)
- **Cache**: Redis 7
- **Database**: PostgreSQL 16 (3 instances), pgvector trên Core DB cho RAG
- **Frontend**: React 18 + Vite 5 + TailwindCSS 3 (Web), React Native 0.74 + Expo SDK 51 (Mobile)
- **AI**: Python 3.11 + FastAPI (RAG có code, cần API key; agent/vision/recommendation là stub)

## RBAC & Roles

| Role | Mô tả | Quyền chính |
|---|---|---|
| **OWNER** | Chủ cơ sở | Quản lý dịch vụ, lịch, nhân viên, báo cáo |
| **STAFF** | Nhân viên (groomer/vet/tiếp nhận) | Thực hiện dịch vụ theo skill, confirm/start/complete booking, ghi medical record |
| **ADMIN** | Quản trị hệ thống | Quản lý user, role, permission, vận hành |
| **CUSTOMER** | Chủ nuôi | Đặt booking, thanh toán, xem lịch sử, hồ sơ thú cưng |

> **Lưu ý:** Không có role `VETERINARIAN` riêng. Bác sĩ thú y là **STAFF** có `skill_id` liên kết dịch vụ y tế. Phân công dựa trên `staff_skills.service_id`.

## Luồng Booking chính

```mermaid
sequenceDiagram
    Customer->>API Gateway: POST /api/v1/bookings (petId, items[{serviceId, date, slotId}], promotionCode?)
    API Gateway->>Core: BookingController.create()
    Core->>Core: Lock time_slots + check booking_item_slots
    Core->>Core: INSERT booking + booking_items + booking_item_slots
    Core-->>Customer: 201 BookingResponse
    Customer->>API Gateway: POST /api/v1/payments/create (bookingId, amount)
    API Gateway->>Payment: PaymentController.create()
    Payment-->>Customer: VietQR checkoutUrl / orderCode
    Customer->>Bank: Quét QR / Chuyển khoản
    Bank->>Payment: SePay webhook /api/v1/webhooks/sepay
    Payment->>Core: (RabbitMQ) payment.completed → booking.markPaid + loyalty.earnPoints
    Core->>Core: Booking COMPLETED + PAID → earn 1pt/10k VNĐ
    Customer->>Core: POST /api/v1/bookings/{id}/items/{itemId}/review
```

## Cấu trúc dự án

```
Pet_Management_System/
├── web/                    # React + Vite (Customer + Staff/Owner UI)
├── mobile/                 # Expo React Native (Customer only)
├── services/
│   ├── backend/            # Core Spring Boot (port 8080)
│   ├── payment-service/    # Payment Spring Boot (port 8082)
│   ├── notification-service/ # Notification Spring Boot (port 8083)
│   └── api-gateway/        # Spring Cloud Gateway (port 8000)
├── ai/                     # FastAPI services (RAG, agent, vision, recommendation)
├── infrastructure/         # Docker Compose, K8s, Terraform
├── scripts/                # Utility scripts (check-services, seed data, etc.)
└── docs/                   # Architecture, API contracts, ERD, guides
```

## Chạy Local (Docker Desktop)

```powershell
# 1. Copy env template
Copy-Item .env.example .env

# 2. Chỉnh .env: DB passwords, JWT_SECRET, INTERNAL_API_KEY, MAIL_USERNAME/PASSWORD (Gmail App Password), SEPAY_API_KEY
#    Webhook SePay cần URL công khai -> /api/v1/webhooks/sepay (ngrok/cloudflare tunnel)

# 3. Khởi động
docker compose up -d --build --wait
```

| Địa chỉ | Mục đích |
|---|---|
| `http://localhost:3000` | Web App (cũng có cổng 80) |
| `http://localhost:8000` | API Gateway (entry point duy nhất) |
| `http://localhost:8080/swagger-ui.html` | Core API Docs |
| `http://localhost:8082/swagger-ui.html` | Payment API Docs |
| `http://localhost:8083/swagger-ui.html` | Notification API Docs |
| `http://localhost:15672` | RabbitMQ Management |
| `localhost:5432/5433/5434` | PostgreSQL Core/Payment/Notification |

> Dữ liệu nằm trong Docker volumes. `docker compose down` **không** xóa DB. Tránh `down -v` nếu muốn giữ dữ liệu.

## Tài khoản & Kiểm thử

- Khách hàng đăng ký trên web → xác thực email (cần SMTP config trong `.env`)
- Vai trò vận hành (`STAFF`, `OWNER`, `ADMIN`) **không** tự đăng ký — Admin gán qua DB/panel
- Dữ liệu demo: xem [docs/try-booking-demo.md](docs/try-booking-demo.md)
- File `TAI_KHOAN_KIEM_THU.local.txt` và `.env` bị `.gitignore` — mỗi máy tự chuẩn bị

## Build & Test (không Docker)

```powershell
# Web
npm.cmd --prefix web ci
npm.cmd --prefix web run build

# Backend (Java 21 + Maven)
cd services/backend
.\mvnw.cmd -DskipTests test-compile
# Chạy test tích hợp (cần Docker Desktop cho Testcontainers):
.\mvnw.cmd test
```

## Phát triển Web (Hot Reload)

```powershell
# Chạy Vite dev server cổng 3001 (tránh xung đột cổng 3000 của Docker)
npm.cmd --prefix web run dev -- --port 3001
# Xem tại http://localhost:3001

# Cập nhật bản web trong Docker:
docker compose up -d --build --no-deps web
```

Tham khảo quy chuẩn UI tại [web/DESIGN.md](web/DESIGN.md).

## Chạy Mobile (Expo)

```powershell
cd mobile
npm.cmd ci
npm.cmd run android          # Emulator Android
# hoặc
npm.cmd run web -- --clear   # Chạy bản web của mobile
```

- Android Emulator gọi API qua `http://10.0.2.2:8000/api/v1`
- Điện thoại thật: set `EXPO_PUBLIC_API_URL=http://<IP-máy-tính>:8000/api/v1`, cùng Wi-Fi
- iOS: cần EAS build (Expo SDK 51 cũ, có thể cần upgrade SDK)

## Trạng thái AI

| Service | Trạng thái |
|---|---|
| `ai/rag` | Có code truy xuất pgvector + gọi LLM, **cần API key + dữ liệu embedding** |
| `ai/agent` | Stub |
| `ai/vision` | Stub |
| `ai/recommendation` | Stub |
| Core `/api/v1/ai/tips` | Nhận câu hỏi, gợi ý dịch vụ/khung giờ (demo) |

**KHÔNG** phân tích ảnh chẩn đoán, KHÔNG kết luận bệnh, KHÔNG đề xuất điều trị.

## Tài liệu tham khảo

- [Kiến trúc](docs/architecture.md) — Container diagram, service boundaries, loyalty, multi-branch removal
- [Hợp đồng API](docs/api-contracts.md) — Tất cả endpoint, request/response, error codes
- [Sơ đồ dữ liệu (ERD)](docs/erd.md) — Physical schema từ Flyway migrations (3 databases)
- [Sequence Diagrams](docs/sequence-diagrams.md) — Login, Schedule, Booking, Payment, Promotion, Medical
- [Danh mục dịch vụ](docs/care-services.md) — Grooming/medical service catalog
- [Email verification](docs/email-verification.txt) — Flow đăng ký
- [Thanh toán & AI](docs/merge-ai-payment.md) — Integration notes
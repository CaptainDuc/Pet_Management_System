# Pet Care Platform — Architecture Documentation

> Mỗi Spring Boot service sở hữu code, Flyway migration và PostgreSQL database riêng. Không service nào được đọc trực tiếp database của service khác.

## 1. System Context (C4 Level 1)

```
┌─────────────────────────────────────────────────────────────────────┐
│                        PetCare Platform                              │
│                                                                      │
│  Customer / Staff ──► Web (React) / Mobile (Expo)                    │
│                           │                                          │
│                           ▼ REST API / JWT                           │
│                    API Gateway (Spring Cloud Gateway :8000)          │
│                           │                                          │
│             ┌─────────────┼─────────────┐                           │
│             ▼             ▼             ▼                            │
│      Core Backend    Payment Service  Notification Service           │
│         :8080            :8082            :8083                       │
│             │             │              │                            │
│             ▼             ▼              ▼                            │
│      Core PostgreSQL  Payment DB    Notification DB                  │
│          :5432            :5433          :5434                        │
│             └───────────── RabbitMQ :5672 ─────────────┘              │
│                         Redis + Python AI Services                    │
└─────────────────────────────────────────────────────────────────────┘
```

### External Actors & RBAC Roles

| Role Code | Description | Key Permissions Scope |
|---|---|---|
| **OWNER** | Cơ sở cung cấp dịch vụ | Quản lý cơ sở, dịch vụ, lịch làm việc và nhân viên |
| **STAFF** | Nhân viên (kỹ thuật/thú y/tiếp nhận) | Thực hiện dịch vụ theo skill (grooming/medical), xác nhận/đổi/hủy booking, ghi hồ sơ y tế |
| **ADMIN** | Quản trị nền tảng | Quản lý tài khoản, vai trò và vận hành hệ thống |
| **CUSTOMER** | Chủ nuôi | Hồ sơ thú cưng, đặt lịch (booking), thanh toán, xem lịch sử khám/tiêm |

**Lưu ý:** Không có role `VETERINARIAN` riêng biệt. Bác sĩ thú y là **STAFF** có `skill_id` liên kết dịch vụ y tế (medical). Phân công dựa trên `staff_skills` khớp `service_id`, không dùng role.

Phạm vi y tế được giữ gọn: kết luận khám & tiêm chủng độc lập (không gắn booking). Hệ thống là nền tảng đặt lịch & dịch vụ, không thay thế phần mềm bệnh án chuyên nghiệp.

---

## 2. Container Diagram (C4 Level 2)

```
┌────────── PetCare Platform ─────────────────────────────────────────┐
│                                                                      │
│  ┌──────────────────────┐  ┌─────────────────────┐                   │
│  │   Web (React+Vite)   │  │ Mobile (React Native│                   │
│  │   Port: 80           │  │ Expo SDK 51)        │                   │
│  └──────────┬───────────┘  └──────────┬──────────┘                   │
│             │                         │                              │
│             └───────────────┬──────────┘                              │
│                             ▼                                          │
│                  ┌────────────────────┐                               │
│                  │  API Gateway       │                               │
│                  │  (Spring Cloud GW) │                               │
│                  │  Port: 8000        │                               │
│                  └─────────┬──────────┘                               │
│                            │                                           │
│         ┌──────────────────┼──────────────────┐                       │
│         ▼                  ▼                  ▼                       │
│ ┌───────────────┐  ┌───────────────┐  ┌─────────────────┐            │
│ │ Core Backend  │  │Payment Service│  │Notification Svc │            │
│ │    :8080      │  │    :8082      │  │     :8083       │            │
│ └───────┬───────┘  └───────┬───────┘  └───────┬─────────┘            │
│         │                  │                  │                      │
│         ▼                  ▼                  ▼                      │
│ ┌───────────────┐  ┌───────────────┐  ┌─────────────────┐            │
│ │Core PostgreSQL│  │Payment PGSQL  │  │Notif. PostgreSQL│            │
│ │    :5432      │  │    :5433      │  │     :5434       │            │
│ └───────────────┘  └───────────────┘  └─────────────────┘            │
│         └───────────────── RabbitMQ :5672 ────────────────────┘       │
│                                                                      │
│   ┌──── AI Microservices (FastAPI Python) ──────────────────────┐    │
│   │  agent:8001  rag:8002  vision:8003                          │    │
│   │  recommendation:8004                                      │    │
│   └─────────────────────────────────────────────────────────────┘    │
└─────────────────────────────────────────────────────────────────────┘
```

---

## 3. Service Boundaries

Core backend tổ chức theo modular-monolith. Payment và Notification là hai Spring Boot service độc lập.

### Core Backend Modules (services/backend)

| Package Module | Responsibility | Key Domain Entities |
|---|---|---|
| `auth` | JWT issuance, validation, refresh rotation/revocation | RefreshToken, JwtService |
| `rbac` | RBAC Management (Roles & Permissions) | Role, Permission, UserRole, RolePermission |
| `user` | Quản lý tài khoản người dùng | User |
| `pet` | Hồ sơ thú cưng cơ bản phục vụ đặt lịch | Pet, PetSpecies, PetBreed |
| `staff` | Nhân viên, kỹ năng, phân quyền | Staff, StaffSkill |
| `schedule` | Ca làm việc, shift, khung giờ (time_slots) | Schedule, Shift, TimeSlot |
| `servicecatalog` | Dịch vụ & bảng giá | PetService |
| `booking` | Vòng đời booking, booking_items, booking_item_slots | Booking, BookingItem, BookingItemSlot, BookingStatusHistory |
| `invoice` | Hóa đơn và chi tiết các khoản dịch vụ | Invoice, InvoiceItem |
| `promotion` | Mã giảm giá, khuyến mãi, lượt sử dụng | Promotion, PromotionUsage |
| `loyalty` | 5 hạng thành viên, tích/đổi/điều chỉnh điểm | MembershipTier (enum), UserMembership, MembershipTransaction |
| `medical` | Hồ sơ khám & sổ tiêm chủng (độc lập) | MedicalRecord, Vaccination |
| `review` | Đánh giá booking hoàn thành | Review |
| `analytics` | Báo cáo doanh thu & dashboard metrics | — |
| `audit` | Lịch sử tác động dữ liệu | AuditLog |
| `ai` | Hỗ trợ tìm dịch vụ và đặt lịch bằng dữ liệu đã công bố | Document, DocumentChunk, Conversation, Message, AIRequest, AIToolCall |

**Đã loại bỏ module cũ:** `appointment` → thay bằng `booking`; `veterinary` → tách thành `staff` + `schedule` + `medical`; `search` (pg_trgm) chưa triển khai.

Inventory không thuộc phạm vi MVP. Các bảng `inventory_items`, `stock_movements` sẽ được loại bỏ bằng migration riêng.

### Independent Services

| Independent Service | Port | Database ownership | Main entities |
|---|---:|---|---|
| `payment-service` | 8082 | `petcare_payment` on PostgreSQL 5433 | PaymentOrder, PaymentTransaction, InboxEvent, OutboxEvent |
| `notification-service` | 8083 | `petcare_notification` on PostgreSQL 5434 | Notification, NotificationDelivery, NotificationTemplate, InboxEvent, OutboxEvent |

Core backend owns invoices. Payment stores `invoice_id`, `owner_id`, `booking_id` as external UUID references without cross-database foreign keys. Notification applies the same rule to user, booking, invoice, and payment IDs.

---

## 4. Technology Stack

| Layer | Technology | Version |
|---|---|---|
| Backend | Spring Boot | 3.3.x |
| Language | Java | 21 (LTS) |
| ORM | Spring Data JPA + Hibernate | 6.x |
| Database | 3 PostgreSQL instances; pgvector only on Core DB | 16 |
| DB Migration | Flyway | Latest |
| Cache | Redis | 7 |
| Message Broker | RabbitMQ | 3.13 |
| API Gateway | Spring Cloud Gateway | 4.x |
| API Docs | SpringDoc OpenAPI | 2.x |
| Security | Spring Security 6 + JWT | HS256, Stateless |
| AI Microservices | Python 3.11 + FastAPI | Agent dùng LLM chọn công cụ, RAG chọn tài liệu có nguồn, Recommendation tính điểm các phương án. Vision chưa có mô hình, `GET /health` báo `disabled` và `POST /analyze` trả 503. |
| Gợi ý dịch vụ | Core Backend → ai-recommendation:8004 | Java xác thực, lấy dữ liệu và kiểm tra kết quả; Python so sánh dịch vụ lẻ/combo và xếp hạng. Xem [thuật toán và API](recommendations.md) |
| Web Frontend | React 18 + Vite 5 + TailwindCSS 3 | Port 80 |
| Mobile | React Native 0.74 + Expo SDK 51 | Expo Router |
| Observability | Prometheus + Grafana | 9090 / 3001 |

---

## 5. Security & RBAC Model

```
User ──► UserRole ──► Role ──► RolePermission ──► Permission ──► Method Security (@PreAuthorize)
```

- Authentication: Bearer JWT (`JwtAuthenticationFilter`).
- Authorization: Spring Security 6 với `@PreAuthorize("hasAuthority('medical:create')")`.
- Access token và refresh token có claim `typ` khác nhau; security filter chỉ chấp nhận `typ=access`.
- Refresh token được rotate khi làm mới và chỉ lưu hash trong PostgreSQL. Logout/reuse sẽ revoke token hoặc cả token family.

---

## 6. Event Flow & Transactional Outbox (RabbitMQ)

```
Core DB ──outbox──► invoice.issued.v1 ──► Payment inbox/DB
Payment DB ──outbox──► payment.completed.v1 ──► Core inbox + Notification inbox
Core DB ──outbox──► booking.completed.v1 ──► Loyalty points earned
Notification DB ──delivery──► Email/SMS/Push provider
```

Mỗi producer ghi outbox trong transaction local của chính nó. Mỗi consumer ghi `event_id` vào inbox local để xử lý idempotent. RabbitMQ là at-least-once; không dùng distributed transaction và không join xuyên database.

---

## 7. Loyalty Program Implementation (Thực tế)

| Tier (Vietnamese) | Min Points | Discount % | Earn Rate |
|---|---:|---:|---|
| CHƯA CÓ HẠNG | 0 | 0% | — |
| ĐỒNG | 100 | 2% | 1 pt / 10,000 VNĐ |
| BẠC | 500 | 3% | 1 pt / 10,000 VNĐ |
| VÀNG | 2,000 | 5% | 1 pt / 10,000 VNĐ |
| BẠCH KIM | 5,000 | 7% | 1 pt / 10,000 VNĐ |
| KIM CƯƠNG | 10,000 | 10% | 1 pt / 10,000 VNĐ |

- **Tích điểm**: Chỉ khi booking ở trạng thái **COMPLETED** VÀ đã thanh toán (**PAID** hoặc **PARTIALLY_PAID**). Logic trong `LoyaltyService.TIER_CONFIG` và `LoyaltyService.earnPointsForBooking()`.
- **Đổi điểm**: 1 điểm = 1,000 VNĐ (schema hỗ trợ qua `MembershipTransaction.type=REDEEM`, chưa triển khai full UI/flow).
- **API**: `GET /api/v1/loyalty/tiers`, `GET /api/v1/loyalty/discount`, `GET /api/v1/loyalty/next-tier`, `POST /api/v1/loyalty/adjust` (admin).

---

## 8. Multi-Branch: Đã Loại Bỏ (V34)

Flyway migration `V34__drop_branch_tables_and_columns.sql` đã xóa hoàn toàn:
- Bảng `branches`
- Column `branch_id` khỏi tất cả bảng liên quan
- Tất cả FK, index, constraint liên quan đến branch

Hệ thống hiện tại là **single-location**. Các tài liệu cũ còn nhắc `branchId` cần cập nhật.

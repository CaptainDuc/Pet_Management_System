# Tra cứu API PetCare Studio

Ứng dụng dùng `http://localhost:8000/api/v1`. Web qua Nginx có thể dùng đường dẫn tương đối `/api/v1`. Các bảng dưới bỏ tiền tố này. Đối chiếu tham số, kiểu dữ liệu và cấu trúc phản hồi của Core trong [Swagger UI](http://localhost:8000/swagger-ui.html) hoặc [OpenAPI dạng JSON](http://localhost:8000/api-docs).

## Cách gọi

1. Xem danh mục bằng `GET /services`. Đăng ký qua [xác nhận email](tai-khoan.md) hoặc dùng `POST /auth/login` với `email` và `password`.
2. Với API cần đăng nhập, gửi `Authorization: Bearer <accessToken>`. Khi làm mới, lưu cả hai mã vừa nhận. Vai trò, quyền và chủ sở hữu được kiểm tra trên máy chủ.
3. Khi phản hồi dùng `ApiResponse`, đọc `success`, `message` và `data`. Một số API trả trực tiếp đối tượng hoặc mảng. Kiểm tra mã HTTP trước khi đọc nội dung. Đối chiếu kiểu phản hồi riêng của từng dịch vụ.
4. Dùng `GET /pets` và `GET /schedules/slots/available` để lấy định danh hiện hành. Với `POST /bookings`, truyền `petId` và danh sách `items` có `serviceId`, `timeSlotId`. Chế độ `SEQUENTIAL` dùng chung ô đầu và người mong muốn cho các dịch vụ liên tiếp. Có thể gửi `promotionCode` và `notes`. Xem [quy tắc đặt lịch](care-services.md).
5. Khi gặp 401, kiểm tra phiên. Với 403, kiểm tra quyền. Hồ sơ của khách khác có thể trả 404. Nếu giờ vừa bị giữ, tải lại giờ trống. Với hội thoại, gửi lại cùng `requestId` để tránh tạo trùng.

```powershell
$api = 'http://localhost:8000/api/v1'
(Invoke-RestMethod "$api/services").data
(Invoke-RestMethod 'http://localhost:8000/api-docs').paths.PSObject.Properties.Name
```

## Core

Bảng tra theo nhóm nghiệp vụ, đối chiếu với OpenAPI khi Core đã áp dụng Flyway V49. Các tên như `CreateBookingRequest` dẫn tới cấu trúc dữ liệu trong phần `Schemas` của Swagger UI. Các đường dẫn `internal` dành cho giao tiếp giữa các dịch vụ và cần khóa nội bộ.

### Trợ lý và gợi ý

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/ai/booking-chat` | POST | `Request` |
| `/ai/booking-chat/{id}` | GET | — |
| `/ai/recommendations` | POST | `Request` |
| `/ai/recommendations/options` | GET | — |
| `/ai/recommendations/products` | POST | `Request` |
| `/ai/recommendations/{recommendationId}/events` | POST | `EventRequest` |
| `/ai/recommendations/{recommendationId}/feedback` | POST | `FeedbackRequest` |
| `/ai/recommendations/{recommendationId}/explanation` | GET | — |
| `/ai/recommendations/preferences/{petId}` | GET | Tham số `before` tùy chọn |
| `/ai/recommendations/preferences/{petId}` | POST | `PreferenceUpdate` |
| `/ai/recommendations/study` | GET, DELETE | — |
| `/ai/recommendations/study` | POST | `StudyResponse` |
| `/ai/recommendations/study/summary` | GET | Chỉ OWNER, ADMIN |
| `/ai/tips` | POST | `ChatRequest` |

Xem [bộ lọc, điều khiển sở thích và khảo sát](recommendation-6.1-6.5.md) để biết quy tắc cập nhật và phân quyền.

`GET /api/v1/ai/operations?days=7` dành cho `OWNER` và `ADMIN`. Chấp nhận 7 ngày mặc định hoặc 30 ngày. Phản hồi gồm `daily` theo ngày tạo gợi ý tại Việt Nam, `recommendationEngine` và `backendHttp` từ đầu phiên máy chủ, `monitoringSince` và `measuredAt`. API chỉ trả các số liệu tổng hợp. [Quy tắc đếm và mẫu số](recommendation-phase-2.md).

Trong [OpenAPI cục bộ](http://localhost:8000/api-docs), `BookingChatRequest` và `BookingChatResponse` mô tả hội thoại. `RecommendationRequest` và `RecommendationResponse` mô tả gợi ý trực tiếp. Tên các trường JSON hiện có được giữ nguyên.

Với gợi ý dịch vụ theo ngày, mỗi lựa chọn `PLAN` có thể kèm `availability` với `date`, `earliest`, `staffName` và `staffCount`. Trường này chỉ dùng để hiển thị. Khi chọn, ứng dụng vẫn gửi các mã của phương án như trước. Xem [hợp đồng và trường hợp thiếu giờ](recommendation-phase-1.md).

### Thống kê

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/analytics/dashboard` | GET | — |

### Nhật ký

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/audit` | GET | — |

### Xác thực

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/auth/login` | POST | `LoginRequest` |
| `/auth/logout` | POST | `LogoutRequest` |
| `/auth/password/forgot` | POST | `EmailRequest` |
| `/auth/password/reset` | POST | `ResetPasswordRequest` |
| `/auth/refresh` | POST | `RefreshTokenRequest` |
| `/auth/register` | POST | `RegisterRequest` |
| `/auth/register/resend` | POST | `EmailRequest` |
| `/auth/register/verify` | POST | `VerifyEmailRequest` |

### Lịch hẹn và tiếp đón

Với các dịch vụ liên tiếp trong cùng lịch hẹn và cùng nguyện vọng nhân viên, `candidates` chỉ trả về người nhận được toàn bộ lượt. Chọn một `itemId` trong lượt và gọi `assign` một lần. `expectedSlotId` và `targetSlotId` là ô đầu của riêng mục đó trước và sau khi phân công. Web gửi thêm `expectedSlotIds` (danh sách ô đầu của từng dịch vụ đang chờ theo thứ tự thời gian) để phát hiện thay đổi trước khi lưu. Nếu danh sách đã thay đổi, API trả 409 và không phân công dịch vụ nào.

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/bookings` | GET, POST | `CreateBookingRequest` |
| `/bookings/by-shift/{shiftId}` | GET | — |
| `/bookings/payment-reviews` | GET | — |
| `/bookings/queue` | GET | — |
| `/bookings/queue/client-pets` | POST | `Contact` |
| `/bookings/queue/clients` | GET | — |
| `/bookings/queue/messages` | GET | — |
| `/bookings/queue/mine` | GET | — |
| `/bookings/queue/mine/history` | GET | Các dịch vụ đã hoàn tất của người đăng nhập, mới nhất trước |
| `/bookings/queue/pending` | GET | — |
| `/bookings/queue/walk-in/{customerId}` | POST | `CreateBookingRequest` |
| `/bookings/queue/{id}/messages` | GET | — |
| `/bookings/queue/{id}/messages/{throughId}/read` | POST | — |
| `/bookings/queue/{id}/no-show` | POST | — |
| `/bookings/queue/{id}/{itemId}/assign` | POST | `Assignment` |
| `/bookings/queue/{id}/{itemId}/candidates` | GET | — |
| `/bookings/queue/{id}/{itemId}/check-in` | POST | `Slot` |
| `/bookings/queue/{id}/{itemId}/complete` | POST | `Completion` |
| `/bookings/queue/{id}/{itemId}/previous-care` | GET | — |
| `/bookings/queue/{id}/{itemId}/start` | POST | — |
| `/bookings/{id}` | GET | — |
| `/bookings/{id}/cancel` | POST | `CancelRequest` |
| `/bookings/{id}/complete` | POST | — |
| `/bookings/{id}/confirm` | POST | — |
| `/bookings/{id}/items/{itemId}/reschedule` | POST | `MoveRequest` |
| `/bookings/{id}/items/{itemId}/slots` | GET | — |
| `/bookings/{id}/check-cash` | POST | — |
| `/bookings/{id}/mark-paid` | POST | — |
| `/bookings/{id}/record-refund` | POST | `RefundRequest` |
| `/bookings/{id}/report` | POST | `ReportIssueRequest` |
| `/bookings/{id}/start` | POST | — |

### Tra cứu nội bộ

Các API dưới đây yêu cầu header `X-Internal-Key` trùng khớp với khóa của backend.
API trả HTTP 401 khi khóa cấu hình trống hoặc khi header thiếu, rỗng hay sai giá trị.

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/internal/bookings/{id}/payable` | GET | — |
| `/internal/bookings/{id}/reminder-state` | GET | — |
| `/internal/invoices/{id}/payable` | GET | — |
| `/internal/loyalty/discount/{userId}` | GET | — |
| `/internal/orders/{id}/payable` | GET | — |

### Hóa đơn

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/invoices` | GET, POST | `IssueInvoiceRequest` |
| `/invoices/by-booking/{bookingId}` | GET | — |
| `/invoices/{id}` | GET | — |

`POST /invoices` nhận header tùy chọn `Idempotency-Key`. Backend bỏ khoảng trắng ở hai đầu
trước khi kiểm tra độ dài 1–128 ký tự và đối chiếu khóa. Khóa chỉ chứa khoảng trắng bị từ chối.
Web dùng `invoice-<bookingId>`. Cùng người lập gửi lại cùng khóa cho cùng lịch nhận HTTP 201
và hóa đơn hiện có, không phát thêm sự kiện. Dùng lại khóa cho lịch khác, đổi khóa hoặc
để người khác lập lại hóa đơn đã có đều trả 409. Nếu bỏ header, lần lập trùng vẫn trả 409.

Tên và đơn giá trên từng dòng dịch vụ được lưu khi đặt. Khi nâng cấp, các mục lịch cũ
chưa có tên dùng tên trong danh mục ở thời điểm nâng cấp. Các dòng hóa đơn đã xuất giữ nguyên.

### Điểm và hạng thành viên

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/loyalty/adjust` | POST | `AdjustPointsRequest` |
| `/loyalty/customer/{customerId}` | GET | — |
| `/loyalty/customer/{customerId}/discount` | GET | — |
| `/loyalty/discount` | GET | — |
| `/loyalty/me` | GET | — |
| `/loyalty/next-tier` | GET | — |
| `/loyalty/tiers` | GET | — |

### Ghi nhận và tiêm phòng

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/medical/records` | POST | `CreateMedicalRecordRequest` |
| `/medical/records/pet/{petId}` | GET | — |
| `/medical/records/{id}` | GET, PUT | `UpdateMedicalRecordRequest` |
| `/medical/vaccinations` | POST | `CreateVaccinationRequest` |
| `/medical/vaccinations/due` | GET | — |
| `/medical/vaccinations/pet/{petId}` | GET | — |
| `/medical/vaccinations/{id}` | PUT | `UpdateVaccinationRequest` |

### Hồ sơ thú cưng

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/pets` | GET, POST | `CreatePetRequest` |
| `/pets/{id}` | GET, PUT, DELETE | `CreatePetRequest` |
| `/pets/{id}/care-history` | GET | — |

### Khuyến mãi

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/promotions` | GET, POST | `CreatePromotionRequest` |
| `/promotions/mine` | GET | — |
| `/promotions/validate` | POST | `PromotionValidationRequest` |
| `/promotions/{id}` | GET, PUT, DELETE | `UpdatePromotionRequest` |
| `/promotions/{id}/toggle` | PATCH | — |

### Vai trò và quyền

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/rbac/permissions` | GET, POST | `CreatePermissionRequest` |
| `/rbac/permissions/{id}` | GET | — |
| `/rbac/roles` | GET, POST | `CreateRoleRequest` |
| `/rbac/roles/{id}` | GET, PUT, DELETE | `CreateRoleRequest` |
| `/rbac/roles/{roleId}/permissions` | POST | `AssignPermissionsRequest` |
| `/rbac/roles/{roleId}/permissions/{permissionId}` | DELETE | — |

### Đánh giá

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/reviews/public` | GET | — |
| `/reviews/{booking}` | GET, POST | `Review` |

### Ca làm và giờ trống

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/schedules` | GET, POST | `CreateScheduleRequest` |
| `/schedules/attendance/me` | GET, PUT | `ClockRequest` |
| `/schedules/doctors/available` | GET | — |
| `/schedules/slots/available` | GET | — |
| `/schedules/staff` | GET | — |
| `/schedules/{id}` | PUT, DELETE | `UpdateScheduleRequest` |
| `/schedules/{id}/availability` | PATCH | `Availability` |

### Danh mục dịch vụ

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/services` | GET, POST | `CreateServiceRequest` |
| `/services/categories` | GET, POST | `CreateCategoryRequest` |
| `/services/hours` | GET | — |
| `/services/{id}` | GET, PUT, DELETE | `CreateServiceRequest` |

### Cửa hàng

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/shop/addons` | GET | — |
| `/shop/catalog` | GET | — |
| `/shop/orders` | GET, POST | `Request` |
| `/shop/orders/{id}` | GET | — |
| `/shop/orders/{id}/cancel` | POST | — |
| `/shop/orders/{id}/complete` | POST | — |
| `/shop/orders/{id}/confirm` | POST | — |
| `/shop/products` | POST | `Product` |
| `/shop/products/{id}` | PUT | `Product` |
| `/shop/variants` | POST | `Variant` |
| `/shop/variants/{id}` | PUT | `Variant` |

### Nhân sự

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/staff` | GET, POST | `CreateStaffRequest` |
| `/staff/doctors` | GET | — |
| `/staff/roster` | GET | — |
| `/staff/{id}` | GET | — |
| `/staff/{id}/active` | PATCH | `SetActiveRequest` |
| `/staff/{id}/skills` | GET, POST | `AssignSkillsRequest` |
| `/staff/{staffId}/skills/{skillId}` | PUT, DELETE | `UpdateSkillRequest` |

### Tài khoản

| Đường dẫn | Phương thức | Kiểu nội dung gửi lên |
|---|---|---|
| `/users` | GET | — |
| `/users/me` | GET, PUT | `UpdateUserRequest` |
| `/users/me/password` | POST | `ChangePasswordRequest` |
| `/users/{id}` | GET | — |
| `/users/{id}/roles` | POST | `AssignRolesRequest` |
| `/users/{id}/status` | PATCH | `UserStatusUpdateRequest` |

## Thanh toán và thông báo

| Phương thức và đường dẫn | Mục đích |
|---|---|
| `POST /payments/create` | Tạo yêu cầu thanh toán theo `bookingId`, `invoiceId` hoặc `orderId`. Đối chiếu số tiền từ Core. |
| `GET /orders/{orderCode}/status` | Tra trạng thái theo mã đơn thanh toán. |
| `POST /webhooks/sepay` | Nhận sự kiện từ SePay. Dùng dữ liệu mô phỏng trong kiểm thử. |
| `GET /notifications` | Đọc danh sách của người đăng nhập. |
| `GET /notifications/unread-count` | Đếm số chưa đọc. |
| `GET /notifications/{id}` | Xem một thông báo. |
| `PATCH /notifications/{id}` | Đánh dấu đã đọc. |
| `PATCH /notifications/read-all` | Đánh dấu tất cả đã đọc. |

`POST /internal/auth-email` được Core gọi trực tiếp tới dịch vụ thông báo, nằm ngoài tiền tố `/api/v1`. Xem [đối soát](payments.md) và [nhắc lịch](notifications.md).

## Dịch vụ AI

Ứng dụng dùng nhóm `/ai` của Core. Các dịch vụ Python có `GET /health`. [Agent](booking-agent.md) dùng `POST /step`, [RAG](ai-triage-release.md) dùng `POST /query`, [gợi ý](recommendations.md) dùng `POST /recommend` và `POST /recommend-products`.

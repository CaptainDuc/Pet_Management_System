# 01 · Danh mục PetCare và trạng thái Adaptive V2

**Kết quả ngày 19/12/2026** · Nhánh `develop`, commit `8c6651a`. Danh mục local có **17 bản ghi, 10 dịch vụ lẻ và 5 combo đang bán, 2 bản ghi tắt**. Các quan hệ hiện có mô tả thành phần, đôi khi kiêm luôn dịch vụ tương đương. Đây là nguyên nhân một số thao tác xuất hiện hai lần trong cùng combo.

[Thiết kế mở rộng](02-expansion-design.md) · [Thuật toán và coverage](03-service-coverage-design.md) · [Tác động](04-impact-analysis.md) · [Thực nghiệm](05-catalog-simulation.md)

## Trạng thái có thể xác nhận

| Lớp | Bằng chứng | Kết luận |
|---|---|---|
| Mã nguồn | `services/backend/src/main/resources/application.yml` dòng 123, `RecommendationProperties.java` | `app.ai.recommendation.adaptive-enabled` lấy `AI_RECOMMENDATION_V2_ENABLED`, mặc định Spring là `false`. |
| Compose | `docker-compose.yml` dòng 139 dùng `${AI_RECOMMENDATION_V2_ENABLED:-true}`. Không tìm thấy dòng gán trong `.env` hoặc `.env.example` | Mặc định chạy qua Compose là bật. Mặc định trong tài liệu cũ chỉ mô tả Spring. |
| Runtime local | Docker Desktop `desktop-linux`, named pipe cục bộ, nhãn project `pet_management_system` chỉ về đúng workspace. Lần đầu các container dừng. Lần đối chiếu sau stack đã chạy, backend khởi động xong lúc 04:40:34 UTC. `docker compose exec -T backend printenv` trả `true`, profile `docker` và URL `http://ai-recommendation:8004` | Cờ đã vào container backend đang chạy. Backend, PostgreSQL và Recommendation đều healthy khi đối chiếu lại. Không thực hiện khởi động hay đổi cấu hình. |
| CSDL | `backend-postgres`, DB `petcare` qua socket trong container, PostgreSQL 16.15. `current_setting('transaction_read_only') = on` lúc 04:41:12 UTC. `flyway_schema_history` có `V47__adaptive_recommendation.sql`, `success=true`, `installed_on=2026-12-18 15:11:44.290493`, phiên bản cuối 47 | V47 đã áp dụng. Các số dưới là kết quả nhiều SELECT tại thời điểm kiểm tra, không phải bản sao production. [Câu truy vấn](experiment/audit-select.sql). |
| FastAPI đang chạy | GET nội bộ `/health` trả `ok` và `knowledge-based-v1`. GET `/openapi.json` của `RecommendRequest.modelVersion` liệt kê cả `knowledge-based-v1` và `adaptive-v2`. SHA-256 của `/app/main.py` và `/app/adaptive.py` trùng file trong repo, bắt đầu bằng `6ccf14e92507` và `ad2c836ae5c2` | Health hiển thị mặc định. Engine hỗ trợ V2 theo payload. Đã chạy hàm thật ngoại tuyến ở [05](05-catalog-simulation.md). |
| Nghiệm thu | Có `docs/experiments/adaptive-v2/README.md` của 3.0 và `docs/adaptive-recommendation/16-final-audit.md` ghi giới hạn nghiệm thu. Không tìm thấy biên bản mang tên Bước 3.2 trong tài liệu, logs hoặc tiêu đề commit đã tra | **Chưa xác minh được nghiệm thu 3.2**. Không suy ra PASS hay FAIL từ cờ hoặc từ thực nghiệm 3.0. |

**V2 được bật cho local Compose, nhưng chưa thấy lượt xếp hạng V2 lưu trong DB này.** 16 yêu cầu gồm DIRECT/COLD_START 8, CHAT_RULE/COLD_START 7, CHAT_RULE/MIXED_V1 1, tất cả `knowledge-based-v1`. Có 42 option, 42 được đề xuất, 10 có displayed_at và 2 có selected_at. Không có dòng feedback, preference hoặc request CHAT_AGENT. Các lượt COLD_START phù hợp với bật cờ và chưa học. Không suy nguồn thiết bị từ bảng request. Không gửi yêu cầu tới endpoint Java có ghi tracking.

DIRECT và Booking Chat (luật, Agent) cùng có thể gọi `RecommendationCore`. Agent chỉ gọi công cụ. Web Chat nhận thẻ và gửi sự kiện, phản hồi. Mobile dùng lựa chọn chat qua `choiceId`, chưa thấy giao diện học như Web. Products độc lập, mixed đi V1. Xem [04](04-impact-analysis.md) để phân biệt khả năng trong mã với sử dụng thực tế.

## Danh mục từ SELECT

`S01…S16` và `D` là ký hiệu đối chiếu trong báo cáo. DB **không có cột mã nghiệp vụ**. ID chính thức là UUID. L là lẻ, G là gói. Mặc định trong bảng là đang bật trừ dòng ghi tắt. Tất cả 17 dòng đều có `requires_veterinarian=false`. Mọi thành phần dưới đây là cạnh vật lý trong `service_components`, kể cả khi có chồng lặp.

|Ref|UUID|Tên trong DB|Loại|Đồng|Phút|Thành phần trực tiếp|
|---|---|---|---|---:|---:|---|
| D | `7f6cf8ab-2642-4f00-a35b-d76f47e60db4` | [DEMO] Kham thu cung - 30 phut | L · tắt | 150.000 | 30 | — |
| S01 | `ca4e1000-0000-4000-8000-000000000001` | Tắm vệ sinh | L | 200.000 | 60 | — |
| S02 | `ca4e1000-0000-4000-8000-000000000002` | Cắt tỉa tạo kiểu | L | 250.000 | 60 | — |
| S03 | `ca4e1000-0000-4000-8000-000000000003` | Vệ sinh tai | L · tắt | 50.000 | 30 | — |
| S04 | `ca4e1000-0000-4000-8000-000000000004` | Cắt móng | L | 50.000 | 30 | — |
| S05 | `ca4e1000-0000-4000-8000-000000000005` | Cạo lông vệ sinh | L | 100.000 | 30 | — |
| S06 | `ca4e1000-0000-4000-8000-000000000006` | Combo cơ bản | G | 200.000 | 90 | S01, S02, S04, S09, S10 |
| S07 | `ca4e1000-0000-4000-8000-000000000007` | Combo đầy đủ | G | 300.000 | 120 | S01, S02, S04, S05, S09, S10, S11 |
| S08 | `ca4e1000-0000-4000-8000-000000000008` | Combo cao cấp | G | 450.000 | 150 | S01, S02, S04, S05, S09, S10, S11, S14 |
| S09 | `ca4e1000-0000-4000-8000-000000000009` | Vệ sinh & nhổ lông tai | L | 50.000 | 15 | — |
| S10 | `ca4e1000-0000-4000-8000-000000000010` | Cắt & mài dũa móng | L | 40.000 | 15 | — |
| S11 | `ca4e1000-0000-4000-8000-000000000011` | Cạo vệ sinh bàn chân, bụng & hậu môn | L | 60.000 | 15 | — |
| S12 | `ca4e1000-0000-4000-8000-000000000012` | Vắt tuyến hôi chuyên sâu | L | 50.000 | 15 | — |
| S13 | `ca4e1000-0000-4000-8000-000000000013` | Vệ sinh răng miệng | L | 60.000 | 15 | — |
| S14 | `ca4e1000-0000-4000-8000-000000000014` | Chải lông & gỡ rối | L | 90.000 | 30 | — |
| S15 | `ca4e1000-0000-4000-8000-000000000015` | Combo vệ sinh toàn diện | G | 150.000 | 45 | S09, S10, S11, S12 |
| S16 | `ca4e1000-0000-4000-8000-000000000016` | Combo tắm & vệ sinh trọn gói | G | 280.000 | 75 | S01, S09, S10, S11, S12 |

Nhóm `Chăm sóc cơ bản` có ID `ca4e0000-0000-4000-8000-000000000001` cho các S lẻ. `Combo chăm sóc` có ID `ca4e0000-0000-4000-8000-000000000002` cho các G. D thuộc `[DEMO] Kiem thu dat lich`, ID `795035f3-5305-41ad-9507-23d402970c3c`. [JSON danh mục](experiment/catalog-a.json) giữ đủ 17 dòng và UUID con, không chứa giao dịch hoặc hồ sơ khách.

|Ref|Mô tả lưu trong DB và điều kiện ghi bằng lời|Gói chứa trực tiếp|Dòng đặt / hoàn tất|Dòng kỹ năng|Option chứa ID|
|---|---|---|---:|---:|---:|
| D | DEMO: gia mau de thu dat lich, khong phai bang gia thuc te. | — | 1 / 0 | 5 | 0 |
| S01 | Tắm, sấy khô và chải lông. | S06, S07, S08, S16 | 11 / 4 | 3 | 10 |
| S02 | Cắt tỉa theo giống và yêu cầu. | S06, S07, S08 | 2 / 2 | 3 | 1 |
| S03 | Vệ sinh tai ngoài. | — | 2 / 0 | 3 | 0 |
| S04 | Cắt và làm gọn móng. | S06, S07, S08 | 6 / 4 | 3 | 7 |
| S05 | Làm gọn lông vùng bụng, bàn chân và vùng vệ sinh. | S07, S08 | 14 / 2 | 3 | 0 |
| S06 | Tắm sấy, vệ sinh tai, cắt móng và tỉa gọn. | — | 1 / 0 | 3 | 13 |
| S07 | Tắm sấy, vệ sinh và cắt tỉa toàn thân. | — | 0 / 0 | 3 | 1 |
| S08 | Combo đầy đủ, tạo kiểu và chăm sóc lông. | — | 1 / 0 | 3 | 1 |
| S09 | Vệ sinh tai ngoài; chỉ nhổ lông tai khi phù hợp sau kiểm tra. | S06, S07, S08, S15, S16 | 5 / 0 | 3 | 0 |
| S10 | Cắt và mài dũa móng. | S06, S07, S08, S15, S16 | 3 / 0 | 3 | 0 |
| S11 | Làm gọn lông bàn chân, bụng và vùng hậu môn. | S07, S08, S15, S16 | 0 / 0 | 3 | 0 |
| S12 | Kiểm tra và thực hiện khi phù hợp; chuyển bác sĩ nếu có dấu hiệu bệnh lý. | S15, S16 | 0 / 0 | 0 | 0 |
| S13 | Chải răng và làm sạch bề mặt; không bao gồm lấy cao răng hoặc điều trị nha khoa. | — | 3 / 0 | 0 | 0 |
| S14 | Chải lông và gỡ rối nhẹ trong 30 phút; đánh giá riêng nếu lông rối nặng. | S08 | 2 / 2 | 0 | 1 |
| S15 | Vệ sinh tai, móng, cạo vệ sinh và kiểm tra/vắt tuyến hôi khi phù hợp. | — | 4 / 0 | 0 | 2 |
| S16 | Tắm sấy cùng vệ sinh tai, móng, cạo vệ sinh và kiểm tra/vắt tuyến hôi khi phù hợp. | — | 2 / 0 | 0 | 11 |

Đếm `booking_items` mọi trạng thái và riêng `COMPLETED`, `staff_skills`, `recommendation_options.service_ids` theo ID bán trực tiếp. Không bung gói khi đếm, không suy doanh thu hoặc quan tâm từ dữ liệu development. Kỹ năng bằng 0 vẫn có thể có bác sĩ hợp lệ theo `StaffRepository.PROVIDES_SERVICE`. Điều kiện ghi trong mô tả không được máy kiểm tra theo thú cưng.

## Từ migration tới dữ liệu đang chạy

Nguồn SQL ở `services/backend/src/main/resources/db/migration/`. `infrastructure/postgres/init.sql` khởi tạo hạ tầng, không định nghĩa danh mục bán. `scripts/setup-booking-demo.ps1` hiện tìm dịch vụ 30 phút sẵn có. Danh mục thử trong `scripts/data/recommendation_scenarios.json` và `scripts/tests/WorkflowBenchmark.java` thuộc Bước 3.0.

|Mốc|Tác động nếu khởi tạo sạch|
|---|---|
|V1, V10, V11|Tạo nhóm, services, staff_skills, booking_items, bổ sung trường nghiệp vụ và ràng buộc kỹ năng. `services.base_price` decimal(12,2), thời lượng phút nguyên, category có thể null, tên không unique.|
|V14|Hai nhóm và S01–S08, giá mẫu, bao gồm S03 đang bật. S06–08 có mô tả gói nhưng chưa có bảng thành phần.|
|V35|Thêm requires_veterinarian, S09–S16 và 38 cạnh ban đầu gồm cả mã cũ. PK cặp UUID, hai FK vào services, cấm tự tham chiếu. Sao kỹ năng S03→09, S04→10, S05→11. Không tự cấp kỹ năng gói mới.|
|V37, V38|Bỏ đầu mô tả giá mẫu. Tắt S03 và bỏ 5 cạnh tới S03 khi có S09, giữ lịch sử.|
|V39, V40|Đổi S16 từ 90 xuống 75 nếu còn 90. Chỉ bỏ S04 và S05 khi cùng có bản chi tiết trong S15, S16, tổng 4 cạnh.|
|V47|Tracking, options, preferences, feedback, định danh retry và ràng buộc chủ–thú cưng. Không seed lại dịch vụ.|

V14 và V35 dùng `ON CONFLICT ... DO NOTHING` cho ID đã có, nên phải đối chiếu bản thật. Đã so UUID, nhóm, tên, mô tả sau làm sạch, giá, phút, cờ và tập con. **16 dòng chuẩn và 29 cạnh cuối khớp**, runtime có thêm D và nhóm DEMO. Không khẳng định nguồn tạo D. Các dữ liệu về sử dụng chỉ lấy từ runtime.

```mermaid
erDiagram
  service_categories o|--o{ services : "category_id"
  services ||--o{ service_components : "combo_service_id"
  services ||--o{ service_components : "component_service_id"
  services ||--o{ staff_skills : "service_id"
  staff ||--o{ staff_skills : "staff_id"
  services ||--o{ booking_items : "service_id"
  bookings ||--o{ booking_items : "booking_id"
  pets ||--o{ bookings : "pet_id"
  breeds o|--o{ pets : "breed_id"
  pets ||--o{ recommendation_requests : "owner and pet"
  pets ||--o{ recommendation_preferences : "owner and pet"
  recommendation_requests ||--o{ recommendation_options : "generated"
  recommendation_options ||--o| recommendation_feedback : "selected"
  recommendation_preferences ||--o{ recommendation_feedback : "revision"
```

V47 lưu UUID[] và snapshot JSONB, không có FK trực tiếp từ mỗi phần tử mảng sang services. `CareService` dùng `@ElementCollection` cho các cạnh. `CareServiceRepository` hỗ trợ tra active và khóa các ID. `CatalogService` cùng `ServiceCatalogController` quản lý CRUD và kiểm tra lựa chọn, chi tiết ở [04](04-impact-analysis.md).

## Những điểm cần quyết định trước khi bán thêm

- **Không trùng tên** theo lower(trim(name)), không có hai gói trùng hẳn tập ID. S07 chứa S06 và thêm S05, S11. S08 thêm S14 vào S07. S16 là tập S15 cộng S01. Đây là các cạnh phẳng, không có gói lồng.
- **Trùng việc** ở S04/S10 và S05/S11. Bản chi tiết rẻ hơn lần lượt 10.000 và 40.000 đồng, cùng ngắn hơn 15 phút. S06 có cả hai ID móng. S07, S08 có cả hai cặp. Không cộng giá từng bước vào giá gói. Cần chủ cơ sở xác nhận S02 trong S06 có thực sự là tạo kiểu đầy đủ khi mô tả chỉ nói tỉa gọn.
- S03 và D đã ngừng bán nhưng có lịch sử. S07, S11, S12 không có dòng booking trực tiếp. S07 có một option. S11, S12 được dùng làm thành phần. Chưa có bằng chứng để xóa hay tuyên bố dịch vụ đang bán đã bị bỏ hẳn.
- **KEEP** các UUID hiện có và trạng thái hiện tại làm đối chứng. Đề nghị **MODIFY** nội dung/cạnh dư của S06–08 sau xác nhận, tách việc chuẩn hóa khỏi đo tăng danh mục. Không ghi lại đơn cũ. S04/S05 còn khách đặt trực tiếp, tránh tự động ẩn hoặc đổi sang S10/S11.

---
name: PetCare Studio
description: Khu vực làm việc sau đăng nhập trên web
colors:
  navy: "#273172"
  navy-hover: "#354490"
  sky: "#49b3f4"
  sky-soft: "#ebf7ff"
  peach: "#ffdfbf"
  warm-surface: "#fff4ea"
  warm-border: "#f4dfcb"
  canvas: "#f6f8fc"
  surface: "#fff"
  field-surface: "#f8fafc"
  divider: "#f1f5f9"
  border: "#e2e8f0"
  body: "#334155"
  secondary: "#475569"
  muted: "#64748b"
  nav-selected: "#ebedf4"
  pending-surface: "#fff1df"
  pending-text: "#8a5116"
  success-surface: "#e8f6ef"
  success-text: "#26704b"
typography:
  headline:
    fontFamily: "Plus Jakarta Sans, Fira Sans, sans-serif"
    fontSize: "28px"
    fontWeight: 700
    lineHeight: 1.35
    letterSpacing: "-.025em"
  title:
    fontFamily: "Plus Jakarta Sans, Fira Sans, sans-serif"
    fontSize: "18px"
    fontWeight: 700
    letterSpacing: "-.025em"
  body:
    fontFamily: "DM Sans, Nunito Sans, sans-serif"
    fontSize: "14px"
    lineHeight: 1.6
  label:
    fontFamily: "DM Sans, Nunito Sans, sans-serif"
    fontSize: "13px"
    fontWeight: 600
rounded:
  field: "11px"
  control: "12px"
  card: "16px"
  dialog: "20px"
  status: "100px"
spacing:
  compact: "8px"
  small: "12px"
  medium: "16px"
  comfortable: "20px"
  panel: "24px"
  gutter: "32px"
components:
  button-primary:
    backgroundColor: "{colors.navy}"
    textColor: "{colors.surface}"
    rounded: "{rounded.control}"
    padding: "10px 18px"
  button-primary-hover:
    backgroundColor: "{colors.navy-hover}"
  button-soft:
    backgroundColor: "{colors.sky-soft}"
    textColor: "{colors.navy}"
    rounded: "{rounded.control}"
    padding: "10px 18px"
  button-line:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.navy}"
    rounded: "{rounded.control}"
    padding: "10px 18px"
  field:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.body}"
    rounded: "{rounded.field}"
    padding: "11px 13px"
  card:
    backgroundColor: "{colors.surface}"
    rounded: "{rounded.card}"
    padding: "24px"
  status-confirmed:
    backgroundColor: "{colors.success-surface}"
    textColor: "{colors.success-text}"
    rounded: "{rounded.status}"
    padding: "6px 10px"
---

# Giao diện sau đăng nhập

Áp dụng cho `pc-workspace-app`, `pc-workspace-dialog` và các trang nội bộ có `pc-work-reference`. Đối chiếu với [tệp định kiểu](src/customer-workspace.css). Trang chủ, xác thực và ứng dụng di động theo [quy chuẩn chung](../DESIGN.md).

## Màu sắc và chữ

Dùng xanh đậm cho tiêu đề, nút chính và mục đang chọn. Xanh trời đánh dấu tiêu điểm, giờ hẹn và lựa chọn. Nền trắng, viền nhạt và khoảng cách phân tách các khối. Màu đào dành cho trợ giúp và ưu đãi. Trạng thái chờ, đã xác nhận và đã hủy có nhãn chữ, kể cả khi đã có màu riêng.

Tiêu đề dùng Plus Jakarta Sans, dự phòng Fira Sans. Nội dung dùng DM Sans, dự phòng Nunito Sans. Cỡ tiêu đề trang 28 px, trên điện thoại 24 px. Tiêu đề hộp thoại 21 px, số liệu phụ 12–13 px, trường nhập 16 px. Căn chữ số theo cột cho thời gian, số tiền và điểm.

## Bố cục theo chiều rộng

| Chiều rộng | Cách sắp xếp |
|---|---|
| Trên 1250 px | Thanh bên 280 px, đầu trang 80 px, nội dung tối đa 1280 px. Tổng quan có cột chính và cột phụ, thẻ thú cưng hai cột, dịch vụ ba cột. |
| Tối đa 1250 px | Tổng quan và hồ sơ chuyển thành một cột. Danh mục dịch vụ còn hai cột. |
| Tối đa 1023 px | Ẩn thanh bên, bỏ khoảng chừa bên trái và hiện nút mở trình đơn. |
| Tối đa 760 px | Đầu trang 72 px. Thanh dưới có năm mục, trình đơn đầy đủ mở trong hộp thoại. Chừa khoảng trống cuối trang để thao tác không bị che. |
| Tối đa 540 px | Thẻ thú cưng, dịch vụ, phần phụ và thẻ đặt lịch xếp dọc. |

Cho nội dung dài xuống dòng. Bảng hóa đơn cuộn ngang trong khung riêng. Giữ nguyên điều hướng theo quyền từng vai trò và chỉ hiển thị dữ liệu đã tải được. Dùng trạng thái đang tải, trống và lỗi riêng.

## Thành phần và thao tác

- Nút cao tối thiểu 44 px, viền tiêu điểm xanh trời 3 px cách nút 4 px. Trường nhập cao tối thiểu 47 px, viền tiêu điểm 2 px. Nút vô hiệu hóa giảm độ đậm còn một nửa.
- Thẻ bo 16 px, khung nội dung đệm 24 px, ảnh thu nhỏ 72 px. Dùng viền đứt cho thao tác thêm. Giữ chuyển động nhẹ khi rê chuột, tôn trọng tùy chọn giảm chuyển động.
- Mục điều hướng có chữ và biểu tượng Lucide. Đánh dấu trang hiện tại bằng `aria-current` và nút lựa chọn bằng `aria-pressed`. Hộp thoại giữ tiêu điểm, xử lý Escape và trả tiêu điểm về nút mở. Khi đang lưu, chặn gửi lặp và đóng nhầm.
- Ảnh hồ sơ thú cưng nhận một tệp JPG, PNG hoặc WebP tối đa 5 MB. Giữ tỉ lệ, thu cạnh dài về tối đa 640 px, phủ nền trắng trước khi lưu JPEG. Ảnh mới hoặc thao tác xóa chỉ có hiệu lực sau khi lưu. Báo lỗi tệp cạnh trường nhập và giữ ảnh cũ khi đọc lỗi.
- Đổi dịch vụ cần kiểm tra lại khuyến mãi. Với yêu cầu đang chờ đối soát, ẩn mã QR cũ và nêu trạng thái. Hiển thị kết quả chăm sóc do nhân viên ghi nhận, không tự suy diễn điểm sức khỏe.

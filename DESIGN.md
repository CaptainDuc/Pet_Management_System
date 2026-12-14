---
name: PetCare Studio
description: Trang chủ, xác thực và ứng dụng di động
colors:
  primary: "#273172"
  primary-hover: "#354490"
  sky: "#49B3F4"
  peach: "#FFBC7D"
  ground: "#F3F8FE"
  surface: "#FFFFFF"
  muted: "#62718B"
  secondary-text: "#51617D"
  border: "#DCE5F0"
  selected: "#EAF5FE"
typography:
  display:
    fontFamily: "Fira Sans, sans-serif"
    fontSize: "clamp(30px,3.5vw,48px)"
    fontWeight: 800
    lineHeight: 1.15
    letterSpacing: "-1.3px"
  headline:
    fontFamily: "Fira Sans, sans-serif"
    fontSize: "clamp(26px,2.4vw,34px)"
    fontWeight: 800
    lineHeight: 1.25
    letterSpacing: "-0.7px"
  title:
    fontFamily: "Fira Sans, sans-serif"
    fontSize: "20px"
    fontWeight: 800
    letterSpacing: "-0.3px"
  body:
    fontFamily: "Nunito Sans, sans-serif"
    fontSize: "14px"
    lineHeight: 1.7
  label:
    fontFamily: "Nunito Sans, sans-serif"
    fontSize: "13px"
    fontWeight: 800
rounded:
  field: "11px"
  navigation: "13px"
  card: "22px"
  dialog: "24px"
  pill: "100px"
spacing:
  compact: "8px"
  control-gap: "10px"
  field-gap: "16px"
  form-gap: "18px"
  panel: "25px"
  workspace-gap: "26px"
components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.surface}"
    rounded: "{rounded.pill}"
    padding: "11px 21px"
  button-primary-hover:
    backgroundColor: "{colors.primary-hover}"
  button-soft:
    backgroundColor: "#E9F5FF"
    textColor: "{colors.primary}"
    rounded: "{rounded.pill}"
    padding: "11px 21px"
  button-line:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.primary}"
    rounded: "{rounded.pill}"
    padding: "11px 21px"
  field:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.primary}"
    rounded: "{rounded.field}"
    padding: "11px 13px"
  navigation-active:
    backgroundColor: "{colors.selected}"
    textColor: "{colors.primary}"
    rounded: "{rounded.navigation}"
    padding: "12px 15px"
  panel:
    backgroundColor: "{colors.surface}"
    rounded: "{rounded.card}"
    padding: "{spacing.panel}"
---

# Quy chuẩn giao diện PetCare Studio

Phần đầu tệp khai báo màu, kiểu chữ, khoảng cách và kích thước dùng cho giao diện sáng. [Quy chuẩn sau đăng nhập](web/DESIGN.md) áp dụng riêng cho khu vực làm việc trên web. Xem thêm [nguyên tắc sản phẩm](PRODUCT.md).

## Nhận diện và khả năng sử dụng

- Dùng xanh đậm `#273172` cho tiêu đề và hành động chính, xanh trời `#49B3F4` để báo tiêu điểm, cam đào `#FFBC7D` để nhấn nhẹ. Nền xanh nhạt `#F3F8FE` bao quanh các khối trắng viền mảnh.
- Tiêu đề dùng Fira Sans, nội dung và trường nhập dùng Nunito Sans. Giữ kích thước chữ nhập liệu từ 16 px và nhãn luôn nhìn thấy. Thông báo lỗi cần nêu cách khắc phục.
- Nút chính nền xanh chữ trắng, nút phụ nền xanh nhạt hoặc viền. Khi rê chuột, dùng `#354490`. Giữ đường viền tiêu điểm, trạng thái đang xử lý và tùy chọn giảm chuyển động của hệ điều hành.
- Dùng ảnh có sẵn trong `web/public/images/`. Khi thiếu ảnh thú cưng, dùng biểu tượng dấu chân. Thẻ trạng thái luôn có chữ. Khi thiếu dữ liệu, nêu cách thêm hồ sơ hoặc đặt lịch.

## Trang chủ và xác thực

Trang chủ ở `/`. Đăng nhập, đăng ký và khôi phục mật khẩu có đường dẫn riêng. Khung xác thực kết hợp ảnh `hero.webp` với biểu mẫu rộng tối đa 390 px. Từ 760 px trở xuống, ẩn phần ảnh, xếp biểu mẫu thành một cột. Giữ đúng kiểu trường email, mật khẩu và mã xác nhận. Chặn gửi lặp khi đang chờ phản hồi.

## Ứng dụng di động

`mobile/src/theme.js` và `mobile/src/ui.js` dùng chung màu và kiểu chữ. Phông chữ đóng gói tại `mobile/assets/fonts/` kèm giấy phép OFL. Trang xác thực dùng `AuthPage`, thêm phần ảnh khi rộng từ 800 trở lên. Giữ khoảng an toàn quanh thanh điều hướng, vùng chạm từ 48 dp và nhãn dễ đọc.

- Trang tổng quan hiển thị buổi hẹn gần nhất, thú cưng, dịch vụ và ưu đãi của tài khoản. Cho phép đặt lịch từ hồ sơ hoặc từ danh mục, bỏ mục đã ngừng cung cấp khi tải lại.
- Thực hiện ba bước chọn bé và dịch vụ, chọn giờ và người phụ trách, rồi xác nhận. Nút quay lại giữ lựa chọn trước đó. Áp dụng [quy tắc phân nhóm lịch](docs/appointment-lifecycle.md) khi mở lại ứng dụng.
- Khi sửa hồ sơ, chỉ chọn Chó hoặc Mèo. Hồ sơ cũ có loài chưa xác định cần chủ xác nhận. Hiển thị giá, giảm giá, đã nhận, đã hoàn và còn thiếu theo cùng dữ liệu với web.
- Màn hình trò chuyện giữ ô nhập phía trên bàn phím. Hội thoại hỗ trợ gửi lại và xem nháp trước khi đặt. Xem [trợ lý trên di động](docs/mobile-ai-chat.md) và [kiểm thử di động](docs/mobile-qa.md).

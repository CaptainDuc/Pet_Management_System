# 03. Phân tích yêu cầu và trường hợp sử dụng

## Bối cảnh và chủ thể

Khách đã biết nhu cầu nhưng có thể không biết một gói đã bao gồm những dịch vụ nào. Việc tự cộng giá và thời lượng dễ dẫn đến tính trùng dịch vụ con. Một số khách muốn tiết kiệm tiền, một số cần xong sớm, số khác muốn dùng lại dịch vụ quen. Cùng tài khoản có thể quản lý nhiều thú cưng với lịch sử khác nhau. Vì thế hệ thống tách **điều kiện bắt buộc của lượt hỏi**, **ưu tiên tức thời** và **sở thích tích lũy theo thú cưng**.

Chủ thể chính là khách hàng đã xác thực. Ứng dụng Web, Mobile và API trực tiếp là các kênh tương tác. Danh mục, lịch sử, bộ xếp hạng và dịch vụ lịch hẹn cung cấp dữ liệu hoặc xử lý phía máy chủ. Không có vai trò nhân viên chấm điểm thay khách trong luồng học này.

## Yêu cầu chức năng và điều kiện nghiệm thu

| Mã | Hành vi cần có | Quan sát để nghiệm thu |
|---|---|---|
| CN01 | Kiểm tra danh tính, quyền và thú cưng | Thay UUID bằng dữ liệu khác chủ không nhận được phương án hoặc phản hồi của chủ kia |
| CN02 | Nhận dịch vụ lẻ, ngân sách tùy chọn, giới hạn phút | Từ chối nhu cầu trùng, không khả dụng hoặc là gói |
| CN03 | So sánh mua lẻ và từng gói kèm phần còn thiếu | Gói tính một lần, phương án không vượt giới hạn. Tập rỗng có thông báo |
| CN04 | Chọn V1/V2, chấm toàn tập, lấy tối đa ba phương án mỗi lần gọi | Kiểm tra thứ tự ổn định, điểm thành phần, số ứng viên và hai cực tiểu |
| CN05 | Ghi nhận kết quả sinh, đề xuất, hiển thị và lựa chọn | Có thể chọn phương án đã đề xuất dù chưa có báo hiển thị. Một yêu cầu chỉ có một lựa chọn chính thức |
| CN06 | Hỏi lý do tùy chọn sau lựa chọn đủ điều kiện | Bỏ qua hoặc chọn PLAN không tăng số lần học. Gửi lại tương đương không học lần hai |
| CN07 | Cá nhân hóa lần hỏi mới và hỗ trợ ưu tiên tức thời | Hồ sơ đúng cặp được đọc. Ưu tiên chỉ thay vector dùng cho lượt hỏi đủ điều kiện |
| CN08 | Dùng chung logic trong Chat theo luật và qua Agent | Backend dựng thẻ từ kết quả đã kiểm chứng và từ chối thẻ cũ sai ngữ cảnh |
| CN09 | Tiếp tục chọn ngày, giờ và xác nhận qua luồng Booking | Thao tác xem, chọn phương án hoặc gửi phản hồi riêng không tự tạo giao dịch đặt lịch |
| CN10 | Phục hồi khi mất phản hồi HTTP | Khóa trùng phải phân biệt nội dung trùng với nội dung xung đột. Chat cho phép lấy lại trạng thái phiên |

## Ràng buộc và yêu cầu phi chức năng

- **Khả thi.** Đầu vào dịch vụ gồm 1–6 ID lẻ phân biệt. Ngân sách nếu có từ 0 đến 1.000.000.000 đồng. Giới hạn 15–210 phút, mặc định 210. Giá đưa vào so sánh là giá niêm yết. Việc tìm giờ trống diễn ra ở bước đặt lịch.
- **Tin cậy.** Java đối chiếu đầu ra Python với danh mục và luật tính điểm. Khi kết quả sai hợp đồng, không hiển thị phương án vừa nhận như một kết quả đã xác thực. Số tiền và điểm cần quy tắc làm tròn rõ ràng.
- **Nhất quán.** Ảnh chụp giữ căn cứ tại thời điểm gợi ý. Khi khách chọn thẻ Chat, kiểm tra lại danh mục có thể phát hiện thay đổi. Cập nhật hồ sơ và ghi phản hồi thuộc cùng giao dịch.
- **Bảo mật.** API công khai dùng danh tính đã chứng thực và kiểm tra quyền. Client không được tự gán khách hàng, trọng số hay phiên bản mô hình. Kênh nội bộ tới Recommendation và Agent kiểm tra khóa riêng. Luồng Agent chỉ nhận bản rút gọn cần cho hội thoại.
- **Tương thích và khả dụng.** Khách có thể tiếp tục đặt lịch khi không gửi lý do. Client cũ dùng `choiceId`. Client có đủ metadata mới kiểm tra cặp ID. Trường hợp dữ liệu không nhất quán cần lấy lại phiên. Hỗ trợ hợp đồng cũ chưa chứng minh tương thích trên mọi thiết bị.
- **Khả năng đo.** Đếm vi phạm từng phương án, so sánh ghép cặp, đo phân vị thời gian riêng từng tầng. Chưa có ngưỡng cam kết thời gian đáp ứng production.

## Các luồng sử dụng chính

| Ca | Tiền điều kiện và thao tác | Kết quả thành công | Nhánh thay thế |
|---|---|---|---|
| UC01. Gợi ý trực tiếp | Khách sở hữu thú cưng đang hoạt động, gửi yêu cầu dịch vụ mới | Backend dựng danh mục, Python sinh và lọc, Java xác nhận thứ hạng và lưu các phương án đề xuất | Không có phương án thì trả danh sách rỗng và lý do. Trùng khóa khác nội dung trả 409 |
| UC02. Chọn trực tiếp | Có `recommendationId` và `optionId` đã đề xuất | Gửi `SELECTED`, nhận thời điểm chọn và điều kiện phản hồi | Chọn khác sau khi đã chọn bị từ chối. `DISPLAYED` đến muộn không mở lại thời hạn |
| UC03. Học | Đã chọn, đúng chủ, chế độ cho học, cờ bật và còn hạn | Chọn lý do, lưu trước/sau và tăng phiên bản đúng một lần | Bỏ qua giữ nguyên hồ sơ. Hết hạn từ chối phản hồi mới. Gửi trùng trả lại lần đã lưu |
| UC04. Hỏi lại | Gửi mã mới, cùng thú cưng và nhu cầu | Dùng hồ sơ hiện tại nếu đủ điều kiện, có thể đổi hạng | Mã cũ tương đương phát lại kết quả cũ. Thú cưng khác có hồ sơ riêng |
| UC05. Ưu tiên một lượt | Có hồ sơ dùng được, khách nêu rõ muốn rẻ hoặc nhanh | Chế độ `EXPLICIT_PRIORITY` dùng một tiêu chí, không ghi hồ sơ | Muốn dịch vụ quen nhưng thiếu lịch sử thì giữ hồ sơ và thông báo |
| UC06. Booking Chat | Khách nêu nhu cầu, có thể phải chọn thú cưng hoặc bổ sung thông tin | Luật hoặc Agent dẫn tới gợi ý. Khách chọn PLAN, tiếp tục bước ngày/giờ và bản nháp theo trạng thái phiên | Nếu phiên cũ hoặc dữ liệu thay đổi, tải lại. Đề nghị phản hồi có thể bỏ qua |
| UC07. Hỏi kèm sản phẩm | Cần dịch vụ và sản phẩm cùng ngân sách | Nhánh dịch vụ dùng `MIXED_V1`, nhánh sản phẩm xét ngân sách còn lại | Không dùng kết quả hỗn hợp làm phản hồi học V2 kể cả khi không tìm được sản phẩm phù hợp |

[Sơ đồ sử dụng và hoạt động](04-system-architecture.md) minh họa các luồng trên. [Hợp đồng API](13-api-reference.md) chỉ rõ trường nào do từng phía chịu trách nhiệm.

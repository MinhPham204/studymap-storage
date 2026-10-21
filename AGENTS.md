# Storage service — rules cho A

- Đọc `../AGENTS.md`, `../docs/codex/TEAM_A.md` và task/change liên quan khi có repo tổng.
- Theo các lớp lưu file, metadata và storage backend hiện hữu; không tự thay provider hay chính sách quota ngoài phạm vi.
- A phụ trách tài nguyên/file; B review file bài nộp, C review quyền người học theo lớp/lần giao.
- Phân biệt metadata MongoDB với file thật trong local storage/MinIO. Lỗi một phía không được báo toàn bộ thao tác đã thành công.
- Kiểm tra quyền read/download/info dựa trên nội dung/version/lớp liên quan; tên file hoặc URL khó đoán không thay cho kiểm tra quyền.
- Gỡ tài nguyên khỏi Draft là gỡ tham chiếu. Không xóa vật lý file còn dùng bởi Published, bản cũ hoặc bài nộp.
- File ID, loại, thứ tự, required/reference và nguồn phải giữ đúng qua DTO/mapper/reader/version; đọc tương thích dữ liệu title/url cũ.
- Preview theo khả năng thực tế. Định dạng không preview được cần thông báo và cho tải nếu có quyền; không hứa preview mọi định dạng.
- Kiểm tra upload/download fail, metadata/quota và file còn tham chiếu. Không dọn bucket/volume thật để chạy test.
- Trong service dùng `./mvnw.cmd test`, có thể chọn lớp test storage/repository phù hợp. Kiểm tra test profile, endpoint MinIO và DB thử trước integration test.

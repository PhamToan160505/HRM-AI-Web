# HƯỚNG DẪN SỬ DỤNG CHỨC NĂNG PHÒNG KINH DOANH (HRM AI)

Tài liệu này hướng dẫn chi tiết cách thao tác từng chức năng trong phân hệ **Phòng Kinh doanh** và các bước phối hợp liên phòng ban (**Công nghệ**, **Tài chính - Kế toán**, **Nhân sự / Tuyển dụng**, **CEO**).

---

## 1. Đường dẫn truy cập & Phân quyền theo vai trò

Đăng nhập hệ thống tại `/login` bằng **Mã nhân viên (8 chữ số)** và mật khẩu. Sau khi đăng nhập, truy cập mục **Phòng Kinh doanh** trên thanh menu trái (hoặc theo đường dẫn trực tiếp):

| Vai trò | Đường dẫn | Phạm vi truy cập |
| --- | --- | --- |
| **Nhân viên Kinh doanh** (`SDR` / `AE` / `AM` / `Team Lead`) | `/employee/sales` | Làm việc trên khách hàng, cơ hội, chăm sóc, việc được giao; quyền lập báo giá/HĐ/bàn giao phụ thuộc chức danh |
| **Trưởng phòng Kinh doanh** | `/manager/sales` | Quản trị toàn phòng: đội ngũ, phân quyền, cân bằng tải, duyệt báo giá/HĐ theo ngưỡng, bàn giao, CR, nhân sự KD |
| **Giám đốc Kinh doanh** | `/director/sales` | Toàn quyền điều hành Phòng Kinh doanh, duyệt báo giá ngưỡng Giám đốc, duyệt bước 1 yêu cầu tuyển dụng |
| **Tổng Giám đốc (CEO)** | `/ceo/sales` | Giám sát toàn phòng, duyệt báo giá vượt ngưỡng Giám đốc, **cấu hình & phát hành Chính sách giá** |
| **Trưởng phòng / Giám đốc Công nghệ** | `/manager/sales` hoặc `/director/sales` | Chế độ **Tech Sales Hub** (3 tab: *Thẩm định Công nghệ*, *Lịch sử thẩm định*, *Bàn giao*) — bị ẩn giá trị thương mại theo quy tắc B-10 |
| **Kế toán trưởng / Giám đốc Tài chính** | `/manager/sales` hoặc `/director/sales` | Chỉ hiển thị tab **Bàn giao** để kiểm tra, yêu cầu bổ sung hoặc tiếp nhận hợp đồng từ Kinh doanh |
| **Admin / Phòng Nhân sự (HR)** | *(Bị chặn)* | Không có quyền vào không gian Kinh doanh (tự động điều hướng về trang chính của vai trò) |

### Tài khoản demo kiểm thử nhanh (Mật khẩu mặc định: `Admin@123`)
- **CEO:** `99000002`
- **Giám đốc Kinh doanh:** `79000104`
- **Trưởng phòng Kinh doanh:** `79000101`
- **Nhân viên Kinh doanh:** `79000102` (Trưởng nhóm), `79000103` (Chuyên viên KD), `01000002`
- **Trưởng phòng Công nghệ:** `02000001`
- **Kế toán trưởng (Tài chính):** `03000001`
- **Giám đốc Nhân sự (HR):** `88000002`

---

## 2. Hướng dẫn sử dụng chi tiết 13 Tab chức năng

### Tab 1: Tổng quan (`overview`)
- Theo dõi nhanh các chỉ số vận hành: tổng khách hàng, cơ hội đang mở, doanh số hợp đồng đã xác nhận theo tháng, công việc chăm sóc quá hạn.
- Bộ lọc theo **Tháng** và **Nhân viên phụ trách** (dành cho Quản lý / Giám đốc / CEO).
- Danh sách **Hợp đồng cần theo dõi gia hạn**: bấm **Lập lịch** để tạo ngay lịch chăm sóc theo ngày kết thúc hợp đồng.

---

### Tab 2: Đội ngũ & Phân quyền (`organization`) — *Dành cho Quản lý / Giám đốc / CEO*
1. **Quản lý Nhóm Kinh doanh:**
   - Bấm **Tạo nhóm mới** → nhập Mã nhóm, Tên nhóm, chọn **Trưởng nhóm (Team Lead)** và ghi chú → **Lưu**.
   - Bấm **Sửa** trên dòng nhóm để cập nhật trưởng nhóm hoặc bật/tắt trạng thái hoạt động.
2. **Thiết lập Chức danh & Quyền tác nghiệp từng nhân sự:**
   - Chọn nhân sự cần cấu hình → bấm **Cấu hình chức danh & quyền**.
   - Hệ thống hỗ trợ 6 chức danh chuẩn, tự động áp bộ quyền gợi ý:
     - **SDR (Phát triển khách hàng):** tìm kiếm & chăm sóc khách mới; mặc định **không có quyền** lập báo giá, lập hợp đồng, gửi bàn giao hay giao việc.
     - **ACCOUNT_EXECUTIVE (Chuyên viên Kinh doanh):** quản lý cơ hội, lập báo giá, lập hợp đồng.
     - **ACCOUNT_MANAGER (Chăm sóc khách hàng):** quản lý khách hiện hữu, gia hạn, hợp đồng, bàn giao.
     - **SALES_TEAM_LEAD (Trưởng nhóm):** toàn quyền bán hàng + quyền giao việc & theo dõi nhóm.
     - **SALES_MANAGER / SALES_DIRECTOR:** quản trị toàn phòng.
   - Thiết lập **Hạn mức khách hàng tối đa (`maxActiveCustomers`)**: khi số khách hàng đang hoạt động của nhân viên vượt hạn mức này, hệ thống tự động gắn nhãn cảnh báo **`Quá tải`** (ví dụ `4 / 1`) để Quản lý cân bằng tải.

---

### Tab 3: Khách hàng (`customers`)
1. **Thêm khách hàng mới (Thủ công hoặc Tự động phân nhân viên):**
   - Bấm **Thêm mới** → nhập Tên khách hàng *(bắt buộc, hệ thống chặn trùng tên)*, Mã số thuế, Email, Điện thoại, Ngành nghề.
   - **Phân bổ tự động (dành cho Quản lý / Trưởng nhóm):**
     - Tích chọn **Tự động phân nhân viên theo tải thấp nhất** (có thể lọc thêm theo **Nhóm Kinh doanh**).
     - Hệ thống hiển thị xem trước (**Preview**) nhân viên sẽ nhận khách kèm số tải hiện tại.
     - Bấm **Lưu** → hệ thống tự gán người phụ trách, gửi thông báo và ghi nhật ký `CUSTOMER · AUTO_ASSIGNED`.
2. **Quản lý Người liên hệ & Lịch sử làm việc:**
   - Bấm vào tên khách hàng để mở bảng chi tiết → thêm/sửa nhiều **Người liên hệ** (Họ tên, Chức vụ, Email, SĐT) và xem toàn bộ lịch sử cơ hội/hoạt động/bàn giao.
3. **Cân bằng tải tự động (`Cân bằng tải tự động`) — *Dành cho Quản lý*:**
   - Khi có nhân viên bị **`Quá tải`**, bấm **Cân bằng tải tự động** trên thanh công cụ.
   - Hệ thống chạy thử (**Dry-run**) liệt kê danh sách khách hàng đề xuất chuyển từ nhân viên quá tải sang nhân viên có tải thấp nhất.
   - Kiểm tra danh sách và bấm **Xác nhận thực thi** để điều chuyển hàng loạt.

---

### Tab 4: Cơ hội (`opportunities`)
1. **Tạo cơ hội mới:** bấm **Thêm mới** → chọn Khách hàng, Tiêu đề cơ hội, Giá trị dự kiến (VNĐ), Ngày dự kiến chốt → **Lưu**.
2. **Chuyển chế độ xem:** bấm nút chuyển đổi giữa **Pipeline (6 cột)** và **Bảng**.
3. **Cập nhật giai đoạn:** di chuyển cơ hội qua các bước:
   `Mới (NEW) → Đủ điều kiện (QUALIFIED) → Đề xuất (PROPOSAL) → Đàm phán (NEGOTIATION) → Thắng (WON)` hoặc `Thất bại (LOST)`.
   - *Lưu ý:* Khi chuyển sang **Thất bại (LOST)** bắt buộc phải nhập **Lý do thất bại**.

---

### Tab 5: Chăm sóc (`activities`)
- Bấm **Thêm mới** để tạo lịch gọi điện, họp, demo, gửi email gắn với Khách hàng / Cơ hội và thời gian đến hạn.
- Các hoạt động trễ hạn được tự động đánh dấu cảnh báo quá hạn.
- Khi xong việc, bấm **Hoàn tất** để ghi nhận thời điểm hoàn thành.

---

### Tab 6: Giao việc (`tasks`)
1. **Tạo công việc:**
   - **Quản lý / Trưởng nhóm:** giao việc cho bất kỳ thành viên nào trong phạm vi quản lý, gắn khách hàng/cơ hội, độ ưu tiên và hạn hoàn thành.
   - **Nhân viên:** bấm **Tạo việc cá nhân** (chỉ tự gán cho chính mình).
2. **Quy trình thực hiện & duyệt việc:**
   - Nhân viên chuyển trạng thái: `Chờ làm (TODO) → Đang làm (IN_PROGRESS) → Chờ duyệt (IN_REVIEW)`.
   - Quản lý / người giao kiểm tra và chọn:
     - **Duyệt hoàn tất (`DONE`)** *(hệ thống chặn tuyệt đối việc tự duyệt công việc do chính mình làm)*.
     - **Yêu cầu làm lại (`REWORK`)** *(bắt buộc nhập ghi chú lý do sửa)* → nhân viên xử lý và nộp lại `IN_REVIEW`.

---

### Tab 7: Sản phẩm & dịch vụ (`products`) — *Dành cho Quản lý / Giám đốc / CEO*
- Bấm **Thêm mới** để khai báo gói sản phẩm/dịch vụ chuẩn gồm: Mã, Tên, Đơn vị tính, **Giá niêm yết**, **Giá sàn** và trạng thái hoạt động.
- *Quy tắc kiểm soát:* **Giá sàn không được cao hơn Giá niêm yết** (nếu nhập sai hệ thống sẽ chặn).

---

### Tab 8: Chính sách giá (`policy`) — *Cấu hình bởi CEO*
- CEO cấu hình và phát hành phiên bản chính sách giá mới (có lý do phát hành):
  - Ngưỡng giá trị đơn chuẩn (`standardMax`), ngưỡng Trưởng phòng (`managerMax`), ngưỡng Giám đốc (`directorMax`) — vượt mức này tự động lên **CEO duyệt**.
  - Tỷ lệ chiết khấu tối đa Trưởng phòng (`managerDiscount`) và Giám đốc (`directorDiscount`) *(phải nằm trong khoảng `0% - 100%`)*.
- Trưởng phòng & Giám đốc Kinh doanh xem chính sách hiện hành ở chế độ chỉ đọc để nắm thẩm quyền duyệt.

---

### Tab 9: Báo giá (`quotations`)
1. **Lập phiên bản báo giá mới:**
   - Bấm **Thêm mới** → chọn Cơ hội, Ngày hiệu lực *(không được nhỏ hơn ngày hôm nay)*, thêm các dòng sản phẩm/dịch vụ, mức chiết khấu *(không vượt tổng tiền hàng)* và điều khoản.
   - Nếu có yêu cầu phát triển riêng ngoài gói chuẩn, tích **Hạng mục tùy chỉnh (`customScope`)** và bắt buộc nhập **Ghi chú phạm vi / ngoại lệ**.
2. **Xác định tuyến duyệt (`Xác định tuyến duyệt`):**
   - Hệ thống tự tính cấp duyệt dựa trên Chính sách giá & hạng mục tùy chỉnh:
     - Nếu có `customScope` → tự động chuyển sang **Phòng Công nghệ thẩm định (`PENDING_TECHNICAL`)** trước khi Quản lý Kinh doanh duyệt thương mại.
3. **Thẩm định Công nghệ (tài khoản TP/GĐ Công nghệ `02000001`):**
   - Vào `/manager/sales` → tab **Thẩm định Công nghệ**: xem yêu cầu kỹ thuật (giá tiền được ẩn theo bảo mật B-10), kiểm tra bảng **Năng lực đội ngũ Pre-sales** (số kỹ sư sẵn sàng, công suất ngày công/tháng), nhập số ngày công dự kiến, kết luận (**Khả thi** / **Trả về bổ sung**) và gửi lại Kinh doanh.
4. **Duyệt, Xuất PDF & Chốt khách hàng (Phòng Kinh doanh):**
   - Xem chi tiết kết quả thẩm định Công nghệ → bấm **Tải PDF** để xuất báo giá tiếng Việt chuẩn.
   - Cấp có thẩm quyền bấm **Duyệt (`APPROVED`)** → bấm **Ghi nhận đã gửi (`SENT`)** khi đã gửi khách.
   - Khi khách đồng ý, bấm **Khách chấp thuận (`ACCEPTED`)** (bắt buộc nhập ghi chú xác nhận).

---

### Tab 10: Hợp đồng (`contracts`)
Chỉ tạo được hợp đồng từ báo giá đã ở trạng thái **Khách chấp thuận (`ACCEPTED`)**. Quy trình 5 bước khép kín:
1. **Tạo Nháp (`DRAFT`):** bấm **Thêm mới** → chọn Báo giá đã chấp thuận, ngày bắt đầu, ngày kết thúc *(không ở quá khứ)* → Lưu.
2. **Gửi rà soát (`PENDING_REVIEW`):** nhân viên bấm **Gửi rà soát**.
3. **Thông qua để ký (`READY_TO_SIGN`):** Trưởng phòng / Giám đốc Kinh doanh kiểm tra điều khoản và bấm **Thông qua để ký** (hoặc trả lại chỉnh sửa).
4. **Nộp bản đã ký (`SIGNED_PENDING_CONFIRMATION`):** sau khi khách ký, nhân viên bấm **Nộp bản đã ký** → nhập Ngày ký *(không ở tương lai)* và đường link file hợp đồng đã ký *(bắt buộc dùng chuẩn `https://...`)*.
5. **Đối chiếu & Xác nhận (`CONFIRMED`):** Quản lý mở chi tiết hợp đồng, tích xác nhận đầy đủ **3 tiêu chí đối chiếu** (đúng giá trị, đúng chữ ký/con dấu, đúng phạm vi) → bấm **Đối chiếu và xác nhận**. Hợp đồng chính thức có hiệu lực và được tính vào doanh số.

---

### Tab 11: Bàn giao (`handovers`)
Từ Hợp đồng đã **Xác nhận (`CONFIRMED`)**, Kinh doanh tạo phiếu bàn giao gửi đồng thời cho **Phòng Tài chính - Kế toán** và **Phòng Công nghệ**:
1. **Gửi bàn giao (Kinh doanh):** bấm **Thêm mới** → chọn Hợp đồng, Phòng nhận (**Tài chính - Kế toán** hoặc **Công nghệ**), nhập ghi chú bàn giao và đính kèm tệp tài liệu SOW/phạm vi công việc → **Lưu** (`PENDING`).
2. **Phản hồi từ Phòng nhận (Kế toán `03000001` hoặc Công nghệ `02000001`):**
   - Vào tab **Bàn giao**, tải xuống tệp đính kèm để kiểm tra.
   - Nếu thiếu thông tin: bấm **Yêu cầu bổ sung** *(bắt buộc nhập ghi chú)* → phiếu về trạng thái **`RETURNED`**. Kinh doanh bổ sung và bấm **Gửi lại** (`PENDING`).
   - Nếu hồ sơ đầy đủ: bấm **Tiếp nhận (`ACCEPTED`)**.
3. **Khởi tạo Dự án từ bàn giao (Phòng Công nghệ):**
   - Ngay trên phiếu bàn giao đã tiếp nhận, TP Công nghệ bấm **Khởi tạo Dự án (AI)** để sinh dự án mới kèm lộ trình Sprint & Mốc tiến độ và tự động liên kết với hợp đồng Kinh doanh.

---

### Tab 12: Nghiệm thu Sprint & CR (`delivery`)
Quản lý toàn bộ giai đoạn triển khai sau bàn giao giữa Kinh doanh, Công nghệ và Khách hàng:
1. **Nghiệm thu Sprint định kỳ:**
   - Khi Phòng Công nghệ hoàn tất 100% mốc trong Sprint và bấm **Bàn giao Sprint sang Kinh doanh**, Sprint xuất hiện ở tab này (`HANDED_OVER_TO_SALES`).
   - Kinh doanh bấm **Gửi khách hàng (`SUBMITTED_TO_CLIENT`)**.
   - Khi khách hàng duyệt: bấm **Khách hàng chấp nhận (`CLIENT_ACCEPTED`)** và nhập căn cứ xác nhận của khách *(tối thiểu 5 ký tự có nghĩa hoặc link tài liệu)*; nếu khách yêu cầu sửa, bấm yêu cầu Rework trả lại Công nghệ.
2. **Xử lý Yêu cầu thay đổi phạm vi — Change Request (CR):**
   - **Bước 1 (Kinh doanh):** bấm **Tạo Change Request** → chọn Dự án/Hợp đồng, nhập tiêu đề, phân loại, **đính kèm tài liệu yêu cầu** (`.docx`, `.pdf`, `.txt`, `.md`) → trạng thái `PENDING_TECH_ESTIMATE`.
   - **Bước 2 (Công nghệ — tại trang Chi tiết Dự án):** thẩm định và nhập số ngày công phát sinh (`> 0`), tác động tiến độ và ghi chú → `TECH_ESTIMATED`.
   - **Bước 3 (Kinh doanh):** bấm **Báo giá phụ lục** → nhập giá trị phụ lục phát sinh (VNĐ, nhập `0` nếu hỗ trợ miễn phí) → `PRICING_QUOTED`.
   - **Bước 4 (Kinh doanh):** khi khách đồng ý, bấm **Khách đồng ý → Gửi CN tạo Sprint**, nhập căn cứ xác nhận của khách → `CLIENT_APPROVED`.
   - **Bước 5 (Công nghệ):** tạo Sprint CR nối tiếp từ phiếu CR đã duyệt (`APPLIED_TO_SPRINT`). Doanh thu phụ lục CR được tự động cộng dồn vào giá trị hợp đồng và hiển thị minh bạch trên **Finance Tech Hub** (`/manager/finance-tech` và `/ceo/finance-tech`).

---

### Tab 13: Nhân sự & Tuyển dụng (`hr`)
1. **Đề xuất bổ sung nhân sự nội bộ (Nhân viên / Quản lý Kinh doanh):**
   - Bấm **Tạo đề xuất nhân sự** → chọn chức danh cần bổ sung, nhóm, số lượng, mức độ ưu tiên và lý do → phiếu ở trạng thái `Chờ duyệt`.
   - Quản lý Kinh doanh xử lý phiếu theo 1 trong 3 hướng:
     - **Duyệt điều phối nội bộ (`APPROVED`)**.
     - **Từ chối (`REJECTED`)** *(bắt buộc nhập lý do)*.
     - **Chuyển Tuyển dụng HR (`CONVERT_TO_REQUISITION`)**: tự động sinh Yêu cầu Tuyển dụng gửi sang quy trình duyệt 3 cấp (có thể chọn gửi duyệt ngay hoặc lưu nháp).
2. **Tạo trực tiếp Yêu cầu Tuyển dụng HR (Quản lý / Giám đốc Kinh doanh):**
   - Bấm **Tạo yêu cầu tuyển dụng HR** → nhập Tiêu đề, Số lượng, Mức lương/Ngân sách, Lý do, Yêu cầu và Mô tả công việc (JD tối thiểu 10 ký tự).
   - Bỏ tích **Gửi duyệt ngay sau khi tạo** để lưu **Bản nháp (`DRAFT`)**, sau đó bấm **Gửi duyệt 3 cấp** khi sẵn sàng; hoặc giữ tích để gửi duyệt ngay (`PENDING_APPROVAL`).
3. **Luồng phê duyệt Tuyển dụng 3 cấp liên phòng ban:**
   - **Bước 1:** Giám đốc Kinh doanh (`79000104`) vào `/director/recruitment/requisitions` → **Duyệt chuyên môn**.
   - **Bước 2:** Kế toán trưởng (`03000001`) vào `/manager/recruitment/requisitions` → **Duyệt ngân sách**.
   - **Bước 3:** CEO (`99000002`) vào `/ceo/recruitment/requisitions` → **Duyệt chốt** → trạng thái chuyển **Đã duyệt (`APPROVED`)**.
   - Phòng Nhân sự (`88000002`) thấy ngay yêu cầu đã duyệt tại `/director/recruitment/requisitions` để mở chiến dịch tuyển dụng, đồng thời tab **Nhân sự & Tuyển dụng** của Phòng Kinh doanh tự động đồng bộ trạng thái **Đã duyệt**.

---

## 3. Quy trình chuẩn khép kín (End-to-End)

```text
[1. Tiếp nhận Khách hàng] (Tab Khách hàng: tạo mới + Tự động phân nhân viên / Cân bằng tải)
        │
        ▼
[2. Tạo Cơ hội & Chăm sóc] (Tab Cơ hội & Chăm sóc: NEW -> QUALIFIED -> PROPOSAL)
        │
        ▼
[3. Lập Báo giá & Thẩm định] (Tab Báo giá -> TP Công nghệ thẩm định nếu có customScope
                              -> Duyệt theo Chính sách giá -> Xuất PDF -> Khách chấp thuận)
        │
        ▼
[4. Ký & Xác nhận Hợp đồng] (Tab Hợp đồng: Nháp -> Rà soát -> Thông qua -> Nộp bản ký HTTPS
                             -> Đối chiếu 3 mục & Xác nhận CONFIRMED)
        │
        ├──────────────────────────────┐
        ▼                              ▼
[5A. Bàn giao Tài chính - Kế toán]    [5B. Bàn giao Phòng Công nghệ]
(Kiểm tra / Yêu cầu bổ sung /         (Tiếp nhận -> Khởi tạo Dự án Agile Scrum
 Tiếp nhận -> Theo dõi biên lợi       -> Hoàn tất Sprint -> Bàn giao KD nghiệm thu
 nhuận tại Finance Tech Hub)          -> Xử lý Change Request nếu phát sinh)
```

---

## 4. Các quy tắc kiểm soát & xử lý nhanh khi gặp thông báo chặn

- **Không thấy nút lập báo giá / bị báo lỗi quyền (`HTTP 403`):** kiểm tra lại chức danh nhân sự ở tab **Đội ngũ & Phân quyền** (tài khoản `SDR` mặc định bị khóa quyền lập báo giá/HĐ).
- **Không lưu được Báo giá:** kiểm tra Ngày hiệu lực không ở quá khứ, Chiết khấu không lớn hơn tổng tiền hàng, và có nhập Lý do ngoại lệ nếu chọn hạng mục tùy chỉnh.
- **Không nộp được bản Hợp đồng đã ký:** đường link tài liệu bắt buộc bắt đầu bằng `https://` và Ngày ký không được lớn hơn ngày hiện tại.
- **Không xác nhận được Hợp đồng:** phải tích đủ cả **3 ô đối chiếu** trong hộp thoại xác nhận.
- **Nhận thông báo tức thời:** mọi bước phân khách, duyệt báo giá, bàn giao, nghiệm thu Sprint, CR và tuyển dụng 3 cấp đều đẩy thông báo thời gian thực lên **Biểu tượng Chuông (Notification Bell)** ở thanh trên cùng — bấm vào thông báo để xem chi tiết hoặc đi thẳng tới màn hình xử lý.

# FLOW CHI TIẾT: PHÒNG TÀI CHÍNH - KẾ TOÁN (sau khi gộp code các phòng)

> Cập nhật: 11/12/2026 · Code: `main` @ `7e8de5f`
> Phạm vi: toàn bộ việc phòng Tài chính - Kế toán (TC-KT) làm trong hệ thống, gồm luồng lương do phòng điều phối và các điểm nối với phòng Công nghệ (Tường), Kinh doanh (Mạnh) và Tuyển dụng / Nhân sự.

---

## 1. Bức tranh tổng thể

```mermaid
flowchart LR
    subgraph PB[Các phòng ban]
        TP[Trưởng phòng các phòng<br/>chốt công tháng]
        GD[Giám đốc phòng<br/>xác nhận lương phòng mình]
    end
    subgraph CN[Phòng Công nghệ]
        CN1[CEO duyệt tăng lương<br/>sau đánh giá hiệu suất]
        CN2[Kỹ sư xin hoàn ứng<br/>lệ phí chứng chỉ]
        CN3[TP/GĐ Công nghệ gửi<br/>bảng giờ công dự án]
    end
    subgraph KD[Phòng Kinh doanh]
        KD1[Bàn giao hợp đồng đã ký]
        KD2[Dự án mới từ hợp đồng]
    end
    subgraph TD[Tuyển dụng]
        TD1[Yêu cầu tuyển dụng<br/>bước 2/3]
    end

    TCKT((Phòng<br/>TÀI CHÍNH - KẾ TOÁN))

    TP --> TCKT
    TCKT --> GD
    CN1 -- đồng bộ lương --> TCKT
    CN2 -- duyệt chi --> TCKT
    CN3 -- đối soát hạch toán --> TCKT
    KD1 -- tiếp nhận / trả về --> TCKT
    KD2 -- đặt ngân sách dự án --> TCKT
    TD1 -- thẩm định ngân sách --> TCKT
    TCKT --> CEO[CEO chốt lương]
    CEO --> TCKT
    TCKT --> NV[Nhân viên nhận lương<br/>+ phiếu lương]
```

**Một câu tóm tắt:** phòng TC-KT là nơi **mọi khoản tiền liên quan đến người lao động và dự án** đi qua: tính và chi lương, áp dụng quyết định tăng lương, duyệt chi hoàn ứng, hạch toán giờ công dự án, thẩm định ngân sách tuyển dụng, tiếp nhận hợp đồng từ Kinh doanh.

---

## 2. Vai trò trong phòng TC-KT

Hệ thống nhận diện phòng TC-KT theo tên phòng "Tài chính - Kế toán" (`FinanceAccess`). Mọi phân hệ của nhóm đều dùng chung lớp này, riêng phân hệ Kinh doanh dùng `SalesAccess.kind`, cũng nhận đúng tên này.

| Vai trò | Ai | Được làm |
|---|---|---|
| **Kế toán viên** | Mọi thành viên phòng TC-KT | Tính lương, gửi duyệt, xuất file ngân hàng, xác nhận đã chi lương; áp dụng đồng bộ tăng lương; xác nhận đã chi hoàn ứng; tiếp nhận / trả về bàn giao hợp đồng; xem chi phí và biên lợi nhuận dự án |
| **Kế toán trưởng** | Trưởng phòng hoặc Giám đốc phòng TC-KT | Mọi việc của kế toán viên, cộng thêm: **kiểm tra lần cuối bảng lương** (bước 5), **duyệt chi hoàn ứng chứng chỉ**, **xác nhận / yêu cầu giải trình bảng giờ công dự án**, **thẩm định ngân sách tuyển dụng** |
| Giám đốc phòng TC-KT | Như kế toán trưởng | Đồng thời là "Giám đốc phòng" khi xác nhận bảng lương **của chính phòng TC-KT** (khi đó không được duyệt tiếp bước kế toán trưởng, xem 3.4) |

**Màn hình của phòng:**
- **Kế toán lương:** `/employee/finance-payroll` cho nhân viên, `/manager/payroll` cho Trưởng phòng, `/director/payroll` cho Giám đốc.
- **Tài chính ↔ Công nghệ:** `/…/finance-tech`, gồm hoàn ứng chứng chỉ, đồng bộ lương, đối soát giờ công và ngân sách dự án.
- **Bàn giao hợp đồng:** `/sales`, mục hộp thư bàn giao.
- **Yêu cầu tuyển dụng:** trong module Tuyển dụng, bước thẩm định ngân sách.
- **Phiếu lương của tôi:** dành cho TP và GĐ.

---

## 3. Luồng chính: LƯƠNG HẰNG THÁNG

### 3.1. Sơ đồ trạng thái kỳ lương (mỗi phòng × mỗi tháng)

```mermaid
stateDiagram-v2
    [*] --> OPEN: đầu tháng
    OPEN --> ATTENDANCE_CLOSED: TP chốt công (tháng đã kết thúc, không còn đơn chờ duyệt)
    ATTENDANCE_CLOSED --> DRAFT: Kế toán tính lương
    DRAFT --> DRAFT: Kế toán tính lại
    DRAFT --> PENDING_DIRECTOR: Kế toán gửi duyệt
    DRAFT --> PENDING_CHIEF_ACCOUNTANT: gửi duyệt (phòng không có GĐ)
    PENDING_DIRECTOR --> PENDING_CHIEF_ACCOUNTANT: GĐ phòng xác nhận
    PENDING_CHIEF_ACCOUNTANT --> PENDING_CEO: Kế toán trưởng kiểm tra
    PENDING_CEO --> APPROVED_BY_CEO: CEO chốt
    APPROVED_BY_CEO --> PAID: Kế toán xác nhận đã chi
    PENDING_DIRECTOR --> REJECTED: GĐ từ chối (bắt buộc lý do)
    PENDING_CHIEF_ACCOUNTANT --> REJECTED: KTT trả lại
    PENDING_CEO --> REJECTED: CEO từ chối
    REJECTED --> DRAFT: Kế toán tính lại
    ATTENDANCE_CLOSED --> ATTENDANCE_REOPENED: TP mở lại công
    DRAFT --> ATTENDANCE_REOPENED: TP mở lại công (hủy bản nháp)
    REJECTED --> ATTENDANCE_REOPENED: TP mở lại công
    ATTENDANCE_REOPENED --> ATTENDANCE_CLOSED: TP chốt lại
    PAID --> [*]
```

### 3.2. Từng bước, ai làm, hệ thống kiểm tra gì

| # | Người làm | Thao tác | Hệ thống kiểm tra / tự động làm |
|---|---|---|---|
| 0 | Kế toán | **Chuẩn bị kỳ lương:** xem banner "Liên kết Tài chính – Công nghệ" trên trang lương | Banner báo: số quyết định tăng lương chờ áp dụng, số khoản hoàn ứng gộp kỳ lương, số bảng giờ công chờ đối soát → **áp dụng đồng bộ lương trước khi tính** (mục 4.1) |
| 1 | Trưởng phòng (hoặc GĐ) mỗi phòng | **Chốt công** tháng | Chỉ chốt khi **tháng đã kết thúc**; chặn nếu còn **ngoại lệ chấm công** hoặc **đơn từ** (nghỉ phép, OT…) chờ duyệt; mỗi phòng mỗi tháng chỉ 1 kỳ lương (chống bấm trùng); báo cho toàn phòng TC-KT |
| 2 | Kế toán | **Tính lương** (một nút cho mọi phòng đã chốt, hoặc từng phòng) | Tính theo công thức ở 3.3; cảnh báo người **0 ngày công / lương = 0 / đã nghỉ việc**; liệt kê phòng chưa chốt công hoặc còn đơn chờ duyệt |
| 3 | Kế toán | **Gửi duyệt** | Phòng có GĐ → chờ GĐ; không có GĐ → thẳng kế toán trưởng; báo người duyệt kế tiếp |
| 4 | Giám đốc phòng đó | **Xác nhận** / **Từ chối** | GĐ phòng khác không thao tác được; người đã gửi (vai kế toán) không tự xác nhận |
| 5 | Kế toán trưởng | **Duyệt & gửi CEO** / **Trả lại** | Người đã gửi hoặc đã xác nhận ở bước 4 **không** được duyệt bước này |
| 6 | CEO | **Chốt lương** / **Từ chối** | |
| 7 | Kế toán | **Tải file ngân hàng (CSV)** → chuyển khoản → **Xác nhận đã chi** (nhập mã chứng từ ≤ 100 ký tự) | Số tiền mỗi người = **thực nhận + hoàn ứng chứng chỉ gộp kỳ lương**; khóa bảng lương; tự đánh dấu các khoản hoàn ứng gộp kỳ lương là "đã chi" (cùng mã chứng từ); gửi thông báo có tổng chuyển khoản + phiếu lương |

**Khóa bảng công:** kể từ bước 1, tháng đó của phòng **không tạo được đơn lùi ngày, không duyệt được đơn từ hay ngoại lệ chấm công**. Muốn sửa thì TP mở lại công, việc này chỉ làm được khi bảng lương chưa gửi duyệt.

### 3.3. Công thức một phiếu lương

```
Công chuẩn    = số ngày T2–T6 trong tháng − ngày lễ
Lương gộp     = (Lương CB + Phụ cấp) × Ngày công thực tế / Công chuẩn − Phạt đi trễ + Tiền OT
Tiền OT       = Σ lương 1 ngày × 150% (ngày thường) / 200% (cuối tuần) / 300% (ngày lễ)   ← từ đơn OT đã duyệt
Bảo hiểm NLĐ  = Lương CB × (8% BHXH + 1,5% BHYT + 1% BHTN)   (bằng 0 nếu công thực tế < 14 ngày)
TN chịu thuế  = Lương gộp − Bảo hiểm − phần OT trả thêm (miễn thuế)
TN tính thuế  = TN chịu thuế − 15,5tr − 6,2tr × số người phụ thuộc
Thuế TNCN     = biểu lũy tiến 5 bậc (5% → 35%)
Thực nhận     = Lương gộp − Bảo hiểm − Thuế TNCN
```

- Nhân viên **đã nghỉ việc giữa tháng** vẫn được tính lương những ngày đã làm.
- **Tổng chi trả** = Thực nhận + hoàn ứng chứng chỉ gộp kỳ lương (miễn thuế, không tính bảo hiểm). Con số này khớp với file chi lương, cột "Tổng chi trả" của kỳ lương và thông báo gửi nhân viên.

### 3.4. Riêng bảng lương của chính phòng TC-KT

```mermaid
sequenceDiagram
    participant TP as TP TC-KT (Kế toán trưởng)
    participant KT as Kế toán viên
    participant GD as GĐ TC-KT
    participant KTT2 as Kế toán trưởng khác
    participant CEO
    TP->>TP: Chốt công phòng TC-KT
    KT->>KT: Tính lương, gửi duyệt
    GD->>GD: Xác nhận (vai Giám đốc phòng)
    Note over GD: Không được duyệt tiếp bước KTT
    KTT2->>KTT2: Duyệt bước kế toán trưởng (TP TC-KT)
    KTT2->>CEO: Gửi CEO
    CEO->>KT: Chốt → kế toán chi trả
```

Nguyên tắc **mỗi người chỉ làm một bước trên một kỳ lương** đảm bảo không ai tự duyệt bảng lương có lương của chính mình qua hai bước liền nhau.

---

## 4. Các luồng nối với phòng Công nghệ (Tường)

Tất cả nằm ở màn hình **Tài chính ↔ Công nghệ**, API `/api/tech-finance/*`. Mỗi việc chuyển sang TC-KT đều có thông báo và một "việc liên phòng" (handoff task).

### 4.1. Đồng bộ quyết định tăng lương / phụ cấp

```mermaid
flowchart LR
    A[Đánh giá hiệu suất kỹ sư] --> B[CEO duyệt điều chỉnh đãi ngộ<br/>kỳ hiệu lực YYYY-MM]
    B -->|kỳ hiệu lực đang mở| C[APPLIED<br/>tự ghi lương mới]
    B -->|ngược lại| D[PENDING_FINANCE_APPLY<br/>báo phòng TC-KT]
    D --> E[Kế toán / CEO bấm Áp dụng]
    E -->|kỳ lương tháng đó đã gửi duyệt/đã chi| X[Bị chặn]
    E --> F[APPLIED: cập nhật lương CB + phụ cấp,<br/>ghi lịch sử lương]
    F --> G[Kế toán tính lương với mức mới]
```

- **Ai áp dụng:** thành viên phòng TC-KT hoặc CEO.
- **Lưu ý (OBS-03):** lương mới ghi thẳng vào hồ sơ. Bảng lương luôn tính theo **mức hiện tại**, nên tháng nào chưa tính lương cũng dùng mức mới. Vì vậy cần **tính lương tháng trước rồi mới áp dụng** quyết định có hiệu lực tháng sau.

### 4.2. Hoàn ứng lệ phí chứng chỉ quốc tế

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED: Kỹ sư (hoặc QL Công nghệ) đề xuất
    SUBMITTED --> TECH_APPROVED: TP/GĐ Công nghệ xác thực (không tự duyệt của mình)
    SUBMITTED --> REJECTED
    TECH_APPROVED --> FINANCE_APPROVED: Kế toán trưởng / GĐ TC duyệt chi + chọn cách chi
    TECH_APPROVED --> REJECTED
    FINANCE_APPROVED --> DISBURSED: Kế toán xác nhận đã chi (mã chứng từ)
    DISBURSED --> [*]
```

| Cách chi | Ý nghĩa | Hiện trạng |
|---|---|---|
| `BANK_TRANSFER` | Chuyển khoản riêng | Kế toán chuyển, rồi bấm "Đã chi" |
| `NEXT_PAYROLL` | Gộp vào kỳ lương YYYY-MM (chặn nếu kỳ đó đã gửi duyệt/đã chi) | Cộng vào tổng chi trả và file chi lương của kỳ đó; **không bấm "Đã chi" riêng được**; tự chuyển `DISBURSED` khi bảng lương kỳ đó được chi trả |

### 4.3. Đối soát giờ công / chi phí dự án tháng

```mermaid
flowchart LR
    A[TP/GĐ Công nghệ chốt gửi<br/>bảng giờ công dự án tháng] --> B[SUBMITTED]
    B --> C{Kế toán trưởng / GĐ TC}
    C -->|Xác nhận + số chứng từ| D[CONFIRMED<br/>khóa, không ghi đè]
    C -->|Yêu cầu giải trình, lý do ≥ 5 ký tự| E[DISPUTED]
    E --> A
    D --> F[Xuất Excel hạch toán giá vốn]
```

### 4.4. Ngân sách dự án

- **Ai cấu hình:** GĐ Công nghệ, phòng TC-KT hoặc CEO đặt **ngân sách nhân công** cho từng dự án.
- **Thông báo tự động:** khi Kinh doanh tạo dự án mới từ hợp đồng, hệ thống báo phòng TC-KT đặt ngân sách.
- **Báo cáo biên lợi nhuận dự án:** chỉ **CEO và phòng TC-KT** được xem (chính sách bảo mật B-10).

---

## 5. Luồng nối với phòng Kinh doanh (Mạnh): bàn giao hợp đồng

```mermaid
sequenceDiagram
    participant KD as Phòng Kinh doanh
    participant TC as Phòng TC-KT
    KD->>KD: Hợp đồng được quản lý xác nhận bản ký (CONFIRMED)
    KD->>TC: Gửi phiếu bàn giao (PENDING)
    alt Đủ hồ sơ
        TC->>KD: Tiếp nhận (ACCEPTED)
    else Thiếu
        TC->>KD: Trả về, ghi nội dung cần bổ sung (RETURNED)
        KD->>TC: Giải trình, gửi lại (PENDING)
    end
```

- Phiếu bàn giao gồm: số hợp đồng, ngày ký, phạm vi, mốc tiến độ, **điều khoản thanh toán**. Kế toán dùng thông tin này để theo dõi công nợ.
- Mọi thành viên phòng TC-KT đều nhận thông báo và được phản hồi phiếu.

---

## 6. Luồng nối với Tuyển dụng: thẩm định ngân sách

Yêu cầu tuyển dụng duyệt **3 cấp tuần tự** (policy `REQUISITION_DEFAULT` v2):

```mermaid
flowchart LR
    A[Phòng ban tạo yêu cầu tuyển dụng] --> B[1. GĐ phòng ban<br/>duyệt chuyên môn]
    B --> C[2. Phòng TC-KT<br/>thẩm định ngân sách quỹ lương]
    C --> D[3. CEO phê duyệt cuối]
    D --> E[Đăng tin tuyển dụng]
```

- **Ai thẩm định:** Kế toán trưởng hoặc GĐ phòng TC-KT. Họ ghi chú ngân sách; hệ thống lưu người và thời điểm thẩm định.
- **Yêu cầu do CEO tạo:** bỏ qua các bước trung gian.

---

## 7. Lịch làm việc gợi ý của phòng TC-KT trong một kỳ lương

| Thời điểm | Việc | Ở đâu |
|---|---|---|
| Trong tháng (liên tục) | Thẩm định ngân sách tuyển dụng; tiếp nhận bàn giao hợp đồng; duyệt chi hoàn ứng chứng chỉ; đặt ngân sách dự án mới | Tuyển dụng · `/sales` · Tài chính ↔ Công nghệ |
| Ngày 1–3 tháng sau | Nhắc các trưởng phòng **duyệt hết đơn từ** của tháng trước rồi **chốt công** | (trưởng phòng làm) |
| Khi có phòng chốt công | **Tính lương** → xem cảnh báo → **xem chi tiết** → **gửi duyệt** | Kế toán lương |
| Sau khi tính xong tháng trước | **Áp dụng đồng bộ tăng lương** có hiệu lực tháng mới | Tài chính ↔ Công nghệ |
| Song song | **Đối soát giờ công dự án** tháng trước (xác nhận / yêu cầu giải trình) | Tài chính ↔ Công nghệ |
| Sau khi CEO chốt | **Tải file ngân hàng** → chuyển khoản → **xác nhận đã chi**; chi các khoản hoàn ứng chuyển khoản riêng | Kế toán lương · Tài chính ↔ Công nghệ |

---

## 8. Ma trận quyền nhanh

| Việc | NV TC-KT | TP/GĐ TC-KT | TP phòng khác | GĐ phòng khác | CEO |
|---|:-:|:-:|:-:|:-:|:-:|
| Chốt / mở lại công phòng mình | – | ✓ (phòng TC-KT) | ✓ | ✓ | – |
| Tính lương, gửi duyệt, chi trả, file NH | ✓ | ✓ | – | – | file NH |
| Xác nhận lương phòng mình | – | GĐ TC-KT | – | ✓ | – |
| Kiểm tra lần cuối (KTT) | – | ✓ | – | – | – |
| Chốt lương | – | – | – | – | ✓ |
| Áp dụng đồng bộ tăng lương | ✓ | ✓ | – | – | ✓ |
| Duyệt chi hoàn ứng chứng chỉ | – | ✓ | – | – | – |
| Xác nhận đã chi hoàn ứng | ✓ | ✓ | – | – | – |
| Đối soát giờ công dự án | – | ✓ | – | – | – |
| Thẩm định ngân sách tuyển dụng | – | ✓ | – | – | (bước cuối) |
| Tiếp nhận bàn giao hợp đồng | ✓ | ✓ | – | – | xem |
| Xem biên lợi nhuận dự án | ✓ | ✓ | – | – | ✓ |

---

## 9. Điểm cần lưu ý (từ lần QC ngày 11/12/2026)

| Mã | Mức | Nội dung | Ảnh hưởng tới flow |
|---|---|---|---|
| BUG-09 | ✅ Đã sửa | Hoàn ứng chứng chỉ gộp kỳ lương trước đây không có trong file chi lương | Nay đã gộp vào file chi lương / tổng chi trả / thông báo, tự đánh dấu đã chi khi kỳ lương `PAID`, chặn chi riêng (QC 69/69) |
| OBS-03 | TB | Lương tính theo mức hiện tại, không theo ngày hiệu lực | Phải tính lương tháng trước rồi mới áp dụng tăng lương tháng sau (mục 4.1) |
| OBS-04 | Thông tin | Phòng Kinh doanh và TC-KT đang có 2 Giám đốc (tài khoản test) | Luồng vẫn đúng: GĐ nào xác nhận cũng được |
| (ngoài phạm vi) | – | `AiCriteriaSuggestionServiceTest` đang fail | Module AI tuyển dụng, không ảnh hưởng luồng TC-KT |

Chi tiết test và bằng chứng: [QC_BAO_CAO_LUONG_TAI_CHINH.md](QC_BAO_CAO_LUONG_TAI_CHINH.md). Mô tả kỹ thuật luồng lương: [BAO_CAO_LUONG_TAI_CHINH_KE_TOAN.md](BAO_CAO_LUONG_TAI_CHINH_KE_TOAN.md).

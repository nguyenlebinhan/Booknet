# Báo Cáo System Test — Booknet (7 Main Business Workflows)

> **Ngày thực hiện:** 15/12/2026  
> **Nhánh & Commit:** `main` @ `1d388fb` (`Merge pull request #106 from nguyenlebinhan/QuanVH-Librarian-Circulation`)  
> **Cơ sở tham chiếu:** [docs/project-context.md](project-context.md), [docs/main-business-processes.html](main-business-processes.html), [AGENTS.md](../AGENTS.md)  
> **Bộ System Test tự động:** [MainBusinessWorkflowsSystemTests.java](../src/test/java/grp3/java/booknet/MainBusinessWorkflowsSystemTests.java)

---

## 1. Môi trường & Phương pháp kiểm thử

| Hạng mục | Cấu hình thực tế |
| --- | --- |
| JDK / Build | Oracle JDK 21 (`C:\Program Files\Java\jdk-21`), Maven Wrapper (`.\mvnw.cmd`, Maven 3.10.0) |
| Framework | Spring Boot 4.1.2, Spring MVC, Thymeleaf, Spring Security 6, Spring Data JPA |
| Database kiểm thử | H2 in-memory cô lập (`jdbc:h2:mem:booknet_system_tests;MODE=MySQL`), `ddl-auto=create-drop`, `spring.jpa.open-in-view=false` |
| Templates | Nạp trực tiếp template production (`spring.thymeleaf.prefix=file:src/main/resources/templates/`) để tránh bị che bởi template stub trong `src/test/resources/templates/admin/books/` |
| Xác thực & CSRF | Đăng nhập thật qua `POST /login` với `MockHttpSession` riêng cho từng vai trò (`Guest`, `Member`, `Librarian`, `Admin`); trích xuất token `_csrf` thật từ HTML Thymeleaf và kiểm tra từ chối `403` khi thiếu CSRF hoặc sai quyền |
| Dịch vụ ngoài (Mock / Stand-in) | SMTP mock qua `@MockitoBean JavaMailSender` + `TestMail` (trích link xác thực thật từ multipart email); PayOS stand-in HTTP server nội bộ trên `127.0.0.1` + kiểm tra chữ ký HMAC-SHA256 thật |

> [!WARNING]
> Theo quy ước trong `AGENTS.md`: kết quả kiểm thử trên H2 với SMTP mock và PayOS stand-in **không chứng minh** kết nối thực tế tới Google OAuth2/OIDC, máy chủ SMTP thật, cổng PayOS thật, hay hành vi migration/concurrency trên MySQL production.

---

## 2. Tóm tắt kết quả thực thi

### 2.1 Bộ System Test mới (`MainBusinessWorkflowsSystemTests`)

| Nhóm Workflow | Tổng TC | PASS | FAIL / ERROR | Ghi chú |
| --- | :---: | :---: | :---: | --- |
| **01 — Member Onboarding & Card Activation** | 3 | 3 | 0 | Phủ Guest đăng ký, xác thực email, khóa đăng nhập trước xác thực, kích hoạt thẻ tại quầy Librarian & Admin, CSRF & validation |
| **02 — Catalog Publishing & Discovery** | 2 | 2 | 0 | Phủ tạo Author/Category/Draft, ẩn Draft khỏi Guest/Member (404), Publish, thêm/sửa bản sao, tra cứu tồn kho & phân quyền |
| **03 — Borrow Request & Checkout** | 3 | 3 | 0 | Phủ mượn nhiều sách, duyệt/từ chối kèm lý do, bàn giao theo barcode, kiểm tra điều khoản/phạt chưa trả/CSRF/phân quyền |
| **04 — Reservation & Pickup** | 3 | 3 | 0 | Phủ hàng đợi FIFO tự động khi trả sách + thông báo, giữ sách thủ công, hủy chuyển lượt FIFO, hết hạn nhả bản sao `AVAILABLE` |
| **05 — Loan Renewal** | 2 | 2 | 0 | Phủ yêu cầu gia hạn từ Member, gia hạn +7 ngày tại quầy, chặn gia hạn lần 2, chặn quá hạn & chặn khi có người đặt trước |
| **06 — Return, Condition Assessment & Receipt** | 2 | 2 | 0 | Phủ trả nhiều bản sao (`GOOD` + `DAMAGED` + quá hạn), chỉ đóng Loan khi xử lý hết bản sao, báo `LOST` (100k, không cấp hàng đợi), biên nhận Staff & Member |
| **07 — Fine Payment & Reconciliation** | 3 | 2 | **1 ERROR** | `ST-07-01a` (thu phạt tại quầy + mở lại quyền mượn) & `ST-07-02` (PayOS QR 2 bước + Webhook HMAC + Polling + Cancel) **PASS**; **`ST-07-01b` phát hiện lỗi thật `DEF-01` (HTTP 500 `LazyInitializationException` trên `GET /staff/fines`)** |
| **E2E — Chuỗi liên thông 7 Workflow** | 1 | 1 | 0 | `ST-E2E-01` chạy xuyên suốt từ Guest đăng ký → Admin xuất bản → Librarian kích hoạt/bàn giao/gia hạn/nhận trả/giao đặt trước → PayOS đối soát |
| **Tổng cộng** | **19** | **18** | **1** | **94.7% PASS** — 1 lỗi thật được cô lập (`DEF-01`) |

### 2.2 Bộ Test nền hiện có trên `main` (`.\mvnw.cmd test`)

- **Tổng số:** 295 tests — **280 PASS**, **3 FAIL**, **12 ERROR**, **0 SKIP** (thời gian: `2m 15s`).
- Chi tiết 4 lớp test nền đang lỗi sẵn trên `main` được ghi nhận tại Mục 5 (`DEF-02` đến `DEF-05`).

```mermaid
flowchart LR
    W1["01 Onboarding & Card<br/>3/3 PASS"] --> W2["02 Catalog & Copies<br/>2/2 PASS"]
    W2 --> W3["03 Borrow & Checkout<br/>3/3 PASS"]
    W3 --> W5["05 Loan Renewal<br/>2/2 PASS"]
    W5 --> W6["06 Return & Receipt<br/>2/2 PASS"]
    W6 -->|Auto FIFO hold| W4["04 Reservation & Pickup<br/>3/3 PASS"]
    W6 -->|UNPAID Fine| W7["07 Fine Payment<br/>2/3 PASS · DEF-01"]
```

---

## 3. Danh mục chi tiết 19 System Test Cases

### Workflow 01 — Member Onboarding and Card Activation

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-01-01** | `guestRegistersVerifiesEmailAndLibrarianActivatesCard` | Guest, Member, Librarian | 1. `GET/POST /register` (CSRF thật)<br/>2. Thử `POST /login` khi chưa xác thực<br/>3. Trích token từ email mock → `GET /verify-email?token=...` (và thử dùng lại token)<br/>4. `POST /login` Member → thử `GET /loans/confirm`<br/>5. `POST /login` Librarian → `GET /staff/members?keyword=...` → `GET/POST /staff/members/{id}/activate`<br/>6. Member mở `GET /account/profile` & `GET /loans/confirm` | User tạo với `emailVerified=false`, `MemberCard=Pending`; login bị chặn trước xác thực; token 1 lần có header `Referrer-Policy: no-referrer`; thẻ `Pending` chặn `/loans/confirm`; Librarian kích hoạt → badge `Active`; model `membership.cardStatus=Active`, mở khóa `/loans/confirm` | **PASS** | 2.072s |
| **ST-01-02** | `adminDeskCardActivationValidationAndSuccess` | Admin, Member | 1. `POST /login` Admin → `/admin/dashboard`<br/>2. `GET /admin/users?keyword=...` & `/admin/users/{id}`<br/>3. `POST /admin/users/{id}/activate` với `identityChecked=false`, `expiresOn` quá khứ<br/>4. `POST /admin/users/{id}/activate` hợp lệ | Lần 3 render lại `member/admin-details` với lỗi field `identityChecked`, `expiresOn`, thẻ vẫn `Pending`; lần 4 redirect `/admin/users/{id}` với `successMessage`, banner hiển thị `Active`, `isEligible=true` | **PASS** | 0.496s |
| **ST-01-03** | `registrationEnforcesCsrfAndValidation` | Guest | 1. `POST /register` không có `_csrf`<br/>2. `POST /register` sai `fullName`, `email`, `phone`, `password` yếu, `termsAccepted=false` | Lần 1 trả `403 Forbidden`; lần 2 trả `200` view `auth/register` kèm lỗi validation trên cả 5 field, không tạo user trong DB | **PASS** | 0.039s |

### Workflow 02 — Catalog Publishing and Discovery

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-02-01** | `fullCatalogPublishingAndDiscoveryFlow` | Admin, Librarian, Guest, Member | 1. Admin tạo Author (`POST /admin/authors/create`), Category (`POST /admin/categories/create`), sách Draft (`POST /admin/books/create`)<br/>2. Guest & Member truy cập `/catalog` và `/catalog/{id}` khi sách còn `DRAFT`<br/>3. Admin xuất bản (`POST /admin/books/{id}/publish`)<br/>4. Librarian thêm 2 bản sao (`POST /admin/books/{id}/copies/create`) và sửa kệ (`POST .../copies/{copyId}/edit`)<br/>5. Guest & Member mở `/catalog` và `/catalog/{id}` | Sách mới ở trạng thái `DRAFT`; Guest/Member không thấy trên `/catalog` và nhận `404` tại `/catalog/{id}`; sau publish & thêm bản sao, Guest thấy `"Available · 2/2 copies"`, kệ `F2-C09`, nút `"Sign in to borrow"`; Member thấy nút `"Borrow this book"` trỏ `/loans/confirm?bookId={id}` | **PASS** | 0.874s |
| **ST-02-02** | `catalogAdminValidationAndAuthorization` | Guest, Member, Admin | 1. Guest mở `GET /admin/books/create`<br/>2. Member mở `GET /admin/books/create` và `POST /admin/books/{id}/copies/create`<br/>3. Admin gửi `POST /admin/books/create` thiếu trường bắt buộc & sai định dạng | Guest redirect `/login`; Member bị chặn `403 Forbidden`; Admin nhận lại view `admin/books/create` kèm lỗi validation `title`, `bookCode`, `isbn`, `authorIds`, `categoryIds`, `pageCount` | **PASS** | 0.469s |

### Workflow 03 — Borrow Request and Checkout

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-03-01** | `borrowRequestApproveAndMultiCopyCheckoutFlow` | Member, Librarian | 1. Member mở `GET /loans/confirm?bookId=...` (2 sách) → `POST /loans/confirm` (`termsAccepted=true`)<br/>2. Member kiểm tra `GET /member/my-books`<br/>3. Librarian duyệt `POST /staff/loans/requests/{id}/approve`, kiểm tra tab `awaiting_handover`<br/>4. Librarian tra cứu hội viên & bàn giao `POST /staff/loans/checkout` với 2 barcode<br/>5. Member kiểm tra `GET /member/my-books` | Tạo `BorrowRequest(PENDING)` + 2 `Reservation(PENDING)`; sau duyệt chuyển `APPROVED`; sau checkout: `BorrowRequest=COMPLETED`, `Reservation=FULFILLED`, 2 `BookCopy=BORROWED`, tạo 1 `Loan(BORROWING, +14 ngày)` + 2 `LoanItem(BORROWING)`; My Books hiển thị đủ 2 sách, barcode và `"14 days left"` | **PASS** | 0.594s |
| **ST-03-02** | `rejectBorrowRequestWithReasonAndInvalidBarcodeCheckout` | Member, Librarian | 1. Member gửi 2 yêu cầu mượn<br/>2. Librarian từ chối yêu cầu 1 (`POST /staff/loans/requests/{id}/reject`, kèm `reason`)<br/>3. Librarian duyệt yêu cầu 2 rồi thử checkout bằng barcode của đầu sách khác | Yêu cầu 1 chuyển `REJECTED` và lưu đúng `rejectionReason`; checkout sai barcode redirect lại `/staff/loans/receive-return?requestId=...` kèm `errorMessage`, yêu cầu 2 giữ `APPROVED`, không tạo `Loan` | **PASS** | 0.648s |
| **ST-03-03** | `borrowValidationUnpaidFineAndSecurityChecks` | Member | 1. Member mở `/staff/loans`<br/>2. `POST /loans/confirm` thiếu `_csrf`<br/>3. `POST /loans/confirm` với `termsAccepted=false`<br/>4. Tạo khoản phạt `UNPAID` rồi mở & gửi `/loans/confirm` | `/staff/loans` → `403`; thiếu CSRF → `403`; chưa đồng ý điều khoản → lỗi field `termsAccepted`; có phạt `UNPAID` → `view.eligibleToBorrow() == false`, submit trả về `borrowing/confirm` kèm `errorMessage` và không tạo `BorrowRequest` | **PASS** | 0.313s |

### Workflow 04 — Reservation and Pickup

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-04-01** | `autoFifoHoldAndPickupFulfillmentFlow` | Member A, Member B, Member C, Librarian | 1. Bản sao duy nhất đang do A mượn; B rồi C đặt trước (`POST /member/reservations`)<br/>2. Librarian nhận trả bản sao của A (`POST /staff/loans/return`, `GOOD`)<br/>3. B kiểm tra `/member/reservations` & `/member/notifications?filter=reservations`<br/>4. Librarian xác nhận nhận sách (`POST /staff/reservations/{id}/fulfill`) + mở tab `queues`, `history` | C ở vị trí `"02 / 02 readers"`; khi A trả, bản sao tự động chuyển `RESERVED` cho B (`READY`, hạn giữ +2 ngày) và tạo thông báo `"Your reserved book is ready"` (C vẫn `PENDING`); khi fulfill: B chuyển `FULFILLED`, bản sao `BORROWED`, tạo `Loan` mới cho B; các tab quản lý render OK | **PASS** | 0.927s |
| **ST-04-02** | `manualHoldAndCancellationPromotesNextFifoReader` | Member B, Member C, Librarian | 1. B và C đang `PENDING` theo thứ tự FIFO, có 1 bản sao `AVAILABLE`<br/>2. Librarian giữ thủ công cho B (`POST /staff/reservations/{id}/assign-copy`)<br/>3. B mở `?cancelId=...` và hủy (`POST /member/reservations/{id}/cancel`) | Giữ thủ công chuyển B thành `READY`, copy thành `RESERVED`; khi B hủy (`CANCELLED`), hệ thống tự động đẩy lượt cho C thành `READY` (copy vẫn `RESERVED`) và tạo thông báo `RESERVATION_READY` cho C | **PASS** | 0.546s |
| **ST-04-03** | `expiredHoldReleasesCopyAndAvailableBookCannotBeReserved` | Member, Librarian | 1. Đặt trước `READY` đã quá `pickupUntil`, không có người chờ tiếp theo<br/>2. Librarian chạy `POST /staff/reservations/expire-holds`<br/>3. Member xem tab `canceled` & thử đặt trước lại khi bản sao đang `AVAILABLE` | Đặt trước chuyển `EXPIRED`, bản sao trả về `AVAILABLE`; tab `canceled` hiển thị `"Pickup window expired"`; thử đặt trước sách có bản sao sẵn trên kệ bị từ chối kèm `errorMessage` | **PASS** | 0.460s |

### Workflow 05 — Loan Renewal

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-05-01** | `renewalRequestExtendAndOneTimeLimitFlow` | Member, Librarian | 1. Member mở `/member/my-books` & gửi `POST /member/loans/{loanId}/renew`<br/>2. Librarian mở `/staff/loans?tab=active_loans` & gửi `POST /staff/loans/renew/{loanItemId}`<br/>3. Thử gia hạn lần 2 từ cả phía Member và Librarian | Yêu cầu chuyển `Loan` sang `RENEW_PENDING` (chưa đổi hạn trả); Librarian gia hạn thành công (+7 ngày, `renewCount=1`, `Loan` về `BORROWING`); My Books hiển thị `"Renew limit reached (1/1)"`; lần gia hạn thứ 2 bị từ chối ở cả 2 phía, hạn trả không đổi | **PASS** | 0.502s |
| **ST-05-02** | `overdueAndReservedLoansCannotBeRenewed` | Member, Waiter, Librarian | 1. Loan 1 đã quá hạn 2 ngày; Loan 2 còn hạn nhưng có Member khác đang `PENDING` reservation<br/>2. Kiểm tra UI My Books & thử gia hạn cả 2 Loan từ phía Member và Librarian | My Books hiển thị `"Cannot renew (Reserved by another reader)"`; cả 4 yêu cầu gia hạn (Member & Librarian cho cả 2 Loan) đều bị từ chối kèm `errorMessage` và giữ nguyên hạn trả ban đầu | **PASS** | 0.554s |

### Workflow 06 — Return, Condition Assessment, and Receipt

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-06-01** | `multiCopyOverdueGoodAndDamagedReturnFlow` | Member, Librarian | 1. Loan gồm 2 bản sao quá hạn 3 ngày; Member gửi thông báo trả trước (`POST /member/loans/{id}/return`)<br/>2. Librarian nhận trả bản sao 1 (`GOOD`) → mở biên nhận `GET /staff/loans/receipts/RR-*`<br/>3. Librarian nhận trả bản sao 2 (`DAMAGED`, ghi chú hư hỏng) → mở biên nhận & tab `history`<br/>4. Member mở `/member/loans/{id}/return-detail` & `/member/my-books?tab=history&receiptId=...` | Sau bản sao 1: bản sao 1 `AVAILABLE`, biên nhận `Official Return Receipt` render OK, **Loan cha vẫn chưa đóng**; sau bản sao 2: bản sao 2 `DAMAGED`, **Loan cha đóng (`RETURNED`)**, tổng phạt `UNPAID` = 15k + 15k + 50k = `80,000 VND`; cả trang biên nhận Staff, tab History và biên nhận Member đều hiển thị đúng | **PASS** | 0.730s |
| **ST-06-02** | `lostCopyCheckInAndInvalidBarcodeHandling` | Borrower, Waiter, Librarian | 1. Thử `POST /staff/loans/return` với barcode không tồn tại<br/>2. Nhận trả bản sao đang có người chờ reservation với `condition=LOST` | Barcode sai redirect `/staff/loans/receive-return?barcode=...` kèm `errorMessage`; `LOST` đánh dấu copy `LOST`, đóng Loan, tạo phạt `LOST` `100,000 VND` (`UNPAID`), **không** cấp bản sao cho hàng đợi (`PENDING` giữ nguyên) | **PASS** | 0.530s |

### Workflow 07 — Fine Payment and Reconciliation

| Mã TC | Method / Mô tả | Actors | Các bước chính & Endpoint kiểm thử | Kết quả mong đợi (HTML / HTTP / DB) | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-07-01a** | `deskFineCollectionAndEligibilityRestoration` | Member, Librarian | 1. Member có 1 khoản mượn quá hạn đang mở (`ESTIMATED`) + 1 phạt chốt `UNPAID` (15k) → mở `GET /member/fines` & thử `/loans/confirm`<br/>2. Librarian thử `POST /staff/fines/{id}/collect` thiếu CSRF rồi gửi kèm CSRF hợp lệ<br/>3. Member tải lại `/member/fines` & `/loans/confirm` | `/member/fines` phân biệt rõ `"Estimated · Not finalized"` và `"Finalized · Unpaid"`; quyền mượn bị chặn trước thu phạt; thiếu CSRF trả `403`; thu tại quầy chuyển `PAID` (`AT_DESK`), ghi `AuditLog(FINE_CONFIRMED)`, Member thấy `"Settled"` và `eligibleToBorrow()` khôi phục về `true` | **PASS** | 0.550s |
| **ST-07-01b** | `staffFinesPageRendersWithOpenInViewDisabled` | Librarian | 1. Seed 1 phạt `UNPAID` gắn với Member & Book<br/>2. Librarian đăng nhập mở `GET /staff/fines?status=UNPAID` (môi trường `spring.jpa.open-in-view=false`) | Mong đợi `200 OK` render `staff/fines/list.html` hiển thị tên hội viên, tên sách, mã phạt, nút `"Confirm Payment (At Desk)"`. **Thực tế:** HTTP 500 `LazyInitializationException` khi Thymeleaf truy cập `f.member.fullName` (**`DEF-01`**) | **ERROR** | 0.321s |
| **ST-07-02** | `payOsQrCheckoutWebhookPollingCancelAndSecurityFlow` | Member, Other Member, PayOS Webhook | 1. Member khác thử mở `/member/fines/{id}/pay`; Member thử `POST /staff/fines/{id}/collect`<br/>2. Mở Review `GET /member/fines/{id}/pay` → `POST .../pay/confirm` → `GET .../pay/checkout`<br/>3. Thử `pay/return` khi `PENDING` & `pay/cancel`<br/>4. Gửi `POST /api/webhooks/payos` sai chữ ký (không CSRF), rồi gửi chữ ký HMAC-SHA256 hợp lệ (2 lần kiểm tra idempotent)<br/>5. Phạt B: polling `GET /member/fines/{id}/payos/status` khi `PENDING` → chuyển `PAID` | Sai chủ sở hữu / sai quyền → `403`; tạo link PayOS 1 lần, render QR checkout; `return` khi pending về checkout kèm cảnh báo; `cancel` giữ `UNPAID`; webhook sai chữ ký trả `success=false` & giữ `UNPAID`; webhook hợp lệ miễn CSRF, cập nhật `PAID` (`PAYOS_QR`) và chỉ ghi **1** `AuditLog(FINE_PAID_PAYOS)` dù nhận trùng; polling chuyển `PAID` & trả `/member/fines?paid=true` | **PASS** | 0.570s |

### Chuỗi E2E Liên Thông Toàn Hệ Thống

| Mã TC | Method / Mô tả | Actors | Chuỗi hành trình kiểm thử | Kết quả mong đợi | Kết quả | Thời gian |
| --- | --- | --- | --- | --- | :---: | :---: |
| **ST-E2E-01** | `fullSevenWorkflowContinuousLifecycle` | Guest, Member A, Member B, Admin, Librarian, PayOS | `[WF01]` Guest đăng ký → xác thực email thật → Librarian kích hoạt thẻ A → `[WF02]` Admin tạo Author/Category/Draft → Publish → Librarian thêm copy `E2E-CP-01` → Guest tìm thấy trên catalog → `[WF03]` A gửi yêu cầu mượn → Librarian duyệt & checkout → `[WF05]` A xin gia hạn → Librarian gia hạn (+7d) → `[WF04-1]` B đặt trước sách hết bản sao → `[WF06]` Loan A quá hạn 2 ngày → A báo trả → Librarian nhận trả `GOOD` → biên nhận + phạt 10k cho A + tự động giữ bản sao `READY` cho B → `[WF04-2]` Librarian bàn giao đặt trước cho B (tạo Loan mới) → `[WF07]` A thanh toán phạt 10k qua PayOS QR + webhook HMAC → `PAID` & hết nợ phạt | Toàn bộ 7 điểm chuyển giao giữa 4 vai trò và 2 hệ thống phụ (Email & PayOS stand-in) chạy liền mạch, nhất quán trạng thái ở mọi bảng DB và giao diện HTML | **PASS** | 5.746s |

---

## 4. Danh sách Lỗi & Sai lệch phát hiện được (Defects & Discrepancies)

### 4.1 Lỗi thực thi phát hiện bởi Automated Tests (`DEF-01` – `DEF-05`)

| Mã lỗi | Mức độ | Nguồn phát hiện | Mô tả & Nguyên nhân gốc | Đề xuất khắc phục |
| --- | :---: | --- | --- | --- |
| **DEF-01** | **High** | `MainBusinessWorkflowsSystemTests` (`ST-07-01b`) | **`GET /staff/fines` lỗi HTTP 500 `LazyInitializationException`** khi `spring.jpa.open-in-view=false`: `FineRepository.searchFines(...)` ([FineRepository.java](../src/main/java/grp3/java/booknet/repository/book_service/FineRepository.java#L63-L73)) không `LEFT JOIN FETCH` các quan hệ lazy (`f.member`, `f.loan`, `f.loan.copy`, `f.loan.copy.book`, `f.confirmedByStaff`), trong khi [staff/fines/list.html](../src/main/resources/templates/staff/fines/list.html#L135-L188) truy cập trực tiếp toàn bộ các thuộc tính này. | Bổ sung `LEFT JOIN FETCH f.member`, `LEFT JOIN FETCH f.loan l`, `LEFT JOIN FETCH l.copy c`, `LEFT JOIN FETCH c.book`, `LEFT JOIN FETCH f.confirmedByStaff` vào `FineRepository.searchFines(...)` (tương tự `findWithDetailsById`) hoặc map sang DTO trong `@Transactional(readOnly = true)`. |
| **DEF-02** | **Medium** | Baseline `MemberManagementUiTests` (12 errors) | Lỗi cách ly dữ liệu test trên H2 dùng chung: các test trước để lại dòng `borrow_requests`, khiến `MemberManagementUiTests.prepare()` gọi `userRepository.deleteAll()` bị lỗi khóa ngoại `FKR122XUO8UVAT9SWRGOSKV601J`. | Dọn sạch bảng con (`borrow_requests`, `loans`, `fines`, `reservations`, `notifications`, ...) theo đúng thứ tự FK hoặc cô lập datasource H2 trong `MemberManagementUiTests` / các test lưu thông. |
| **DEF-03** | **Medium** | Baseline `PayOsFallbackTests` (1 failure) | `payPageShowsFallbackMessageWithoutErrorWhenPayOsUnconfigured` kỳ vọng `GET /member/fines/{id}/pay` trả view `member/fines/pay`, nhưng commit `a1020bb` đã đổi thành luồng 2 bước (`member/fines/confirm` → `/pay/checkout` mới render `member/fines/pay`). | Cập nhật `PayOsFallbackTests` kiểm tra đúng luồng 2 bước (`confirm` hiển thị thông báo chưa cấu hình PayOS và `/pay/checkout` hiển thị fallback `REF-...`). |
| **DEF-04** | **Low** | Baseline `ThymeleafAccountFlowTests` (1 failure) | `profileAndPasswordFormsSubmitRenderedCsrfAndShowFlashMessages` kỳ vọng input `name="avatarUrl"` trên `/account/profile`, nhưng commit `3b6a1b2` đã đổi sang upload file `avatarFile`. | Cập nhật test khớp với form upload ảnh đại diện mới hoặc quyết định giữ/bỏ `avatarUrl`. |
| **DEF-05** | **Low** | Baseline `AssistantPageTests` (1 failure) | `thePanelGreetsGuestsWithStartersAndTheirAllowance` kỳ vọng chuỗi `"Answers only about booknet"` đã bị sửa/xóa khỏi template AI Assistant. | Đồng bộ nội dung copy trên template `assistant` hoặc cập nhật assertion trong `AssistantPageTests`. |

### 4.2 Sai lệch nghiệp vụ & lỗi UI/logic phát hiện khi rà soát source thực tế (`GAP-01` – `GAP-12`)

| Mã | Workflow | Vị trí source | Mô tả vấn đề |
| --- | :---: | --- | --- |
| **GAP-01** | WF 01 | [account/profile.html](../src/main/resources/templates/account/profile.html), [AccountController.java](../src/main/java/grp3/java/booknet/controller/account/AccountController.java) | `AccountController` nạp `@ModelAttribute("membership")` chứa trạng thái thẻ thư viện thật, nhưng `profile.html` đã gỡ bỏ phần hiển thị thẻ (thay bằng `"Help & Support"`). Không khớp bước *"View active library card"* trong sơ đồ Workflow 01. |
| **GAP-02** | WF 01 | [member/admin-details.html](../src/main/resources/templates/member/admin-details.html), [MemberManagementController.java](../src/main/java/grp3/java/booknet/controller/member/MemberManagementController.java#L123) | Endpoint `POST /admin/users/{id}/activate` tồn tại và hoạt động, nhưng giao diện `/admin/users/{id}` không có form kích hoạt thẻ (Admin phải qua `/staff/members/{id}`). |
| **GAP-03** | WF 02 | [AdminBookCopyController.java](../src/main/java/grp3/java/booknet/controller/book/AdminBookCopyController.java) | Các route `GET /admin/books/{bookId}/copies`, `/create`, `/{copyId}/edit` trả tên view `admin/books/copies/*` **không tồn tại** trong `templates/`; `POST .../{copyId}/status` redirect tới `/admin/books/{bookId}/copies` sẽ gây lỗi 500. |
| **GAP-04** | WF 02 | [AdminCategoryController.java](../src/main/java/grp3/java/booknet/controller/catalog/AdminCategoryController.java#L43-L46) | Không có trang danh sách category: cả `GET /admin/categories` và `POST /admin/categories/create` đều redirect về `/catalog` (khác mô tả trong `docs/project-context.md`). Ngoài ra `BookCreateForm`/`BookEditForm` đặt `@NotNull` cho `pageCount` nhưng form HTML không gắn `required`. |
| **GAP-05** | WF 03 | [borrowing/confirm.html](../src/main/resources/templates/borrowing/confirm.html) | Thẻ `<form action="/loans/confirm/remove">` đang bị lồng bên trong `<form action="/loans/confirm">` (vi phạm HTML5, trình duyệt thật sẽ đóng sớm form ngoài). |
| **GAP-06** | WF 03 | [LoanServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/borrowing/LoanServiceImpl.java) | `rejectBorrowRequest` không hủy `Reservation(PENDING)` được tạo kèm lúc `submitBorrowRequest` → sách bị từ chối vẫn hiện `"Awaiting librarian"` ở My Books, chiếm quota và chặn mượn lại (409). |
| **GAP-07** | WF 06–07 | [LoanServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/borrowing/LoanServiceImpl.java#L482-L507) | `receiveReturn` tạo `Fine` nhưng không gán `fineCode` (để `null`) → flash message thu phạt in `"null"`, dialog xác nhận JS trống mã phạt, và tìm kiếm theo mã `FN-...` không ra. |
| **GAP-08** | WF 06–07 | [staff/fines/list.html](../src/main/resources/templates/staff/fines/list.html#L153-L155), [member/fines/confirm.html](../src/main/resources/templates/member/fines/confirm.html#L60), [member/fines/pay.html](../src/main/resources/templates/member/fines/pay.html#L89) | Phạt `DAMAGED` (50,000đ) và `LOST` (100,000đ) có `overdueDays=null`, `dailyRate=null`, nhưng template fallback về `1` và `5000` nên hiển thị sai thành `"1 days overdue × 5,000 ₫/day"`. |
| **GAP-09** | WF 05 | [librarian/loans.html](../src/main/resources/templates/librarian/loans.html), [LoanServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/borrowing/LoanServiceImpl.java) | Tab `active_loans` không hiển thị trạng thái `RENEW_PENDING` để thủ thư nhận biết yêu cầu gia hạn từ Member, và chưa có thao tác từ chối yêu cầu gia hạn (loan bị giữ ở `RENEW_PENDING` khi bị từ chối). |
| **GAP-10** | WF 06 | [MemberLoanServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/borrowing/MemberLoanServiceImpl.java), [LoanServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/borrowing/LoanServiceImpl.java) | Hai cơ chế Return/Receipt chưa thống nhất: `/staff/loans/return` tạo bảng `return_receipts` (`RR-...`), còn màn hình Member (`/member/loans/{id}/return-detail` & `?receiptId=`) sinh mã giả `TR-...`/`REC-...` từ `Loan` và chỉ đọc `loan.copy` đầu tiên; `getMemberLoansView` cũng chỉ lọc `LoanItemStatus.RETURNED` mà chưa loại `DAMAGED`/`LOST`. |
| **GAP-11** | WF 03 | [librarian/receive-return.html](../src/main/resources/templates/librarian/receive-return.html) | Kiểm tra `patron.cardStatus == 'ACTIVE'` (in hoa) trong khi `MemberCard.status()` trả `"Active"` → thẻ hợp lệ vẫn hiển thị badge đỏ `bn-badge-danger`. Tab `awaiting_handover` ở `librarian/loans.html` đặt cột `"Approved At"` nhưng in `req.requestDate`. |
| **GAP-12** | Cross-cutting | [StaffFinesController.java](../src/main/java/grp3/java/booknet/controller/staff/StaffFinesController.java), [ReservationServiceImpl.java](../src/main/java/grp3/java/booknet/service/impl/reservation/ReservationServiceImpl.java), [LibrarianCirculationController.java](../src/main/java/grp3/java/booknet/controller/librarian/LibrarianCirculationController.java) | `StaffFinesController` kiểm tra `hasAnyRole('LIBRARIAN','ADMIN')` thay vì authority `FINE_PAYMENT`; `fulfillReservation` đếm `Loan` trong khi `LoanServiceImpl` đếm `LoanItem` cho quota; một số flash message/nút còn hardcode `"14-day"` / `"+7d"` thay vì đọc từ `CirculationPolicy`. |

---

## 5. Cách chạy lại bộ System Test

Mở PowerShell tại thư mục gốc dự án và chạy với **JDK 21**:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# Chạy riêng bộ System Test 7 workflow (19 test cases)
.\mvnw.cmd test "-Dtest=MainBusinessWorkflowsSystemTests"

# Chạy toàn bộ test suite
.\mvnw.cmd test
```

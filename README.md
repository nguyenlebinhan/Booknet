# Booknet

Library Management and Reader Services Platform developed by **Group 3 (`HN26_CPL_FU.Java_03`)** on **Java 21**, **Spring Boot 4.1.2**, **Spring MVC**, **Thymeleaf**, **Spring Security**, **Spring Data JPA**, and **MySQL 8.x**.

- Project context & business rules: [docs/project-context.md](docs/project-context.md)
- Account flows, SMTP & security details: [docs/account-api.md](docs/account-api.md)
- System test report (7 main workflows): [docs/system-test-report.md](docs/system-test-report.md)
- End-to-end process diagrams: [docs/main-business-processes.html](docs/main-business-processes.html)

---

## Overview

**Booknet** connects four user roles — **Guest**, **Member**, **Librarian**, and **Admin** — across seven core library workflows:

1. Member onboarding, email verification, and desk card activation
2. Catalog publishing, physical copy inventory (barcode-level), and public discovery
3. Borrow request review and multi-barcode desk checkout
4. FIFO book reservations, automatic/manual holds, pickup, cancellation, and expiry
5. One-time loan renewal with overdue and reservation-queue guards
6. Per-copy return processing (`GOOD` / `DAMAGED` / `LOST`), return receipts, and fine generation
7. Fine collection at desk and PayOS VietQR payment reconciliation (with graceful desk fallback)

Additional reader & management services include favorites, ratings, notifications, Google OAuth2/OIDC login & account linking, admin reports/audit logs, and a catalog-grounded **Gemini AI Assistant** with PII redaction, guest quotas, and search fallback.

---

## Tech Stack

| Component | Technology | Version / Notes |
| :--- | :--- | :--- |
| **Language** | Java | JDK 21 |
| **Framework** | Spring Boot | 4.1.2 (Web MVC, Data JPA, Security, OAuth2 Client, Validation, Mail) |
| **Template Engine** | Thymeleaf | Server-rendered HTML5 + Spring Security 6 dialect + custom CSS3 & vanilla JS |
| **Database** | MySQL | MySQL 8.x (`mysql-connector-j`), 33 tables in `database/booknet_db.sql` |
| **Build & Test** | Maven Wrapper | Wrapper `3.3.4` / Maven `3.10.0`, JUnit 5, MockMvc, Mockito, H2 (`test` profile) |
| **Integrations** | External REST / SMTP | Gemini REST API (AI Assistant), PayOS VietQR, Google OAuth2/OIDC, SMTP |

---

## Project Structure

```text
Booknet/
├── .mvn/wrapper/                 # Maven Wrapper configuration
├── database/
│   ├── booknet_db.sql            # MySQL schema & sample data (33 tables)
│   └── migrations/               # Manual SQL index/migration scripts
├── docs/                         # Project context, diagrams (SRS/screen-flow/use-case), test reports
├── src/
│   ├── main/
│   │   ├── java/grp3/java/booknet/
│   │   │   ├── BooknetApplication.java
│   │   │   ├── config/           # Security, account rules, local seed initializer
│   │   │   ├── controller/       # 37 Spring MVC controllers
│   │   │   ├── dto/              # Form & view DTOs
│   │   │   ├── entity/           # 29 JPA entities (+ BaseEntity)
│   │   │   ├── repository/       # Spring Data JPA repositories
│   │   │   └── service/          # Business services & implementations
│   │   └── resources/
│   │       ├── static/           # CSS, JS, images
│   │       ├── templates/        # 53 Thymeleaf HTML templates
│   │       └── application*.properties
│   └── test/                     # Unit, MockMvc & 7-workflow system tests (H2 profile)
├── .env.example                  # Environment variables template (never commit .env)
├── pom.xml
└── mvnw / mvnw.cmd
```

---

## Getting Started

### 1. Prerequisites
- **JDK 21** (required by `pom.xml`)
- **MySQL Server 8.0+**
- **Git**

### 2. Environment & Database Setup
Copy `.env.example` to `.env` in the repository root (`.env` is gitignored and imported automatically via `spring.config.import`):

```powershell
Copy-Item .env.example .env
```

Update `.env` with your local MySQL credentials (`BOOKNET_DB_URL`, `BOOKNET_DB_USER`, `BOOKNET_DB_PASS`) and any optional keys (`GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `MAIL_*`, `CONTACT_TO`, `GEMINI_API_KEY`, `PAYOS_*`).

Optional: import the sample schema and data from `database/booknet_db.sql` into your local MySQL database.

### 3. Run Locally

**Windows (PowerShell):**
```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd spring-boot:run
```

**Linux / macOS:**
```bash
./mvnw spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080).

### 4. Run Automated Tests (Isolated H2 Profile)

```powershell
# Full test suite
.\mvnw.cmd test

# 7-workflow end-to-end system tests only
.\mvnw.cmd test "-Dtest=MainBusinessWorkflowsSystemTests"
```

### 5. Build Executable JAR

```powershell
.\mvnw.cmd clean package
java -jar target/Booknet-0.0.1-SNAPSHOT.jar
```

### 5. Chạy bằng Docker (Docker Compose)

Cách này không cần cài JDK/Maven/MySQL trên máy — chỉ cần Docker Desktop.

```powershell
# 1. Tạo file .env từ mẫu rồi điền Google OAuth / Gemini / ... (nếu chưa có)
copy .env.example .env

# 2. Build image và khởi động toàn bộ stack
docker compose up -d --build

# 3. Xem log ứng dụng
docker compose logs -f app
```

| Service | Mô tả | Địa chỉ |
| --- | --- | --- |
| `app` | Spring Boot (Java 21) | http://localhost:8080 |
| `mysql` | MySQL, tự nạp `database/booknet_db.sql` ở lần chạy đầu | `localhost:3307` |
| `mailpit` | SMTP giả lập, xem mọi email hệ thống gửi | http://localhost:8025 |

Lưu ý:

- Mọi email (xác thực tài khoản, đặt lại mật khẩu, thông báo) được Mailpit giữ lại — mở
  http://localhost:8025 để bấm vào link trong email. Muốn dùng SMTP thật thì comment 4 dòng
  `MAIL_*` trong `docker-compose.yml` để các giá trị trong `.env` được áp dụng.
- Ảnh bìa sách và avatar được lưu trong volume `uploads_data`, không mất khi container restart.
- Dữ liệu MySQL nằm trong volume `mysql_data`. `docker compose down` giữ dữ liệu,
  `docker compose down -v` xoá sạch để nạp lại file SQL từ đầu.
- Đổi port nếu bị trùng bằng biến trong `.env`: `APP_HOST_PORT`, `MYSQL_HOST_PORT`,
  `MAILPIT_UI_PORT`, `MAILPIT_SMTP_PORT`.
- **Quan trọng:** `.env` phải dùng tên biến môi trường (`PAYOS_CLIENT_ID=...`), không dùng
  dạng property có dấu chấm (`payos.client-id=...`), vì Docker Compose không đọc được
  cú pháp đó.

### 6. Triển khai lên AWS

Có hai bản triển khai, chọn theo mục đích:

| Bản | Kiến trúc | Chi phí | Dùng khi |
| --- | --- | --- | --- |
| **[deploy/aws-native/](deploy/aws-native/README.md)** | Thuần managed service: ALB + ACM + Route 53 + ECS Fargate + RDS + EFS + Secrets Manager + CloudWatch, VPC 2 AZ public/private | ~0,17 USD/**giờ** chạy; ~0,35 USD cho buổi demo 2 tiếng; ~4,5 USD/tháng khi đã `down.sh` | Demo/bảo vệ đồ án, học kiến trúc AWS thật. Bật bằng `up.sh`, **tắt ngay bằng `down.sh`** |
| **[deploy/aws/](deploy/aws/README.md)** | Một máy (Lightsail hoặc EC2) chạy Docker Compose: Caddy + app + MySQL | ~12–21 USD/**tháng**, chạy 24/7 | Cần web online liên tục nhiều tháng với ngân sách 160 USD |

Cả hai đều cần `server.forward-headers-strategy=framework` (đã có trong
`application-prod.properties`) vì app chạy sau reverse proxy / load balancer, và
đều cần domain thật + HTTPS để đăng nhập Google hoạt động.

---

## Contributors

- **Team:** Group 3 (`grp3.java` — `HN26_CPL_FU.Java_03`)
- **Repository:** [nguyenlebinhan/Booknet](https://github.com/nguyenlebinhan/Booknet)

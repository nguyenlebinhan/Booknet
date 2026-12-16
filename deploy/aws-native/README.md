# Booknet trên AWS — bản thuần managed services (để học + demo)

Bản này **không có gì tự dựng tay**: không Caddy, không MySQL trong container,
không Docker Compose trên EC2. Mỗi tầng là một dịch vụ AWS được quản lý, đúng
cách người ta làm production thật. Vì bạn chỉ chạy ~2 tiếng trong ngày demo nên
chi phí không còn là ràng buộc — ràng buộc duy nhất là **phải tắt sau khi demo**.

> Thư mục `deploy/aws/` (bản một máy, ~12 USD/tháng) vẫn giữ nguyên, dùng khi
> cần web online nhiều tháng liền. Hai bản độc lập, không dùng chung tài nguyên.

---

## 1. Chi phí thật của buổi demo

| Thành phần | USD/giờ | 2 giờ demo |
| --- | --- | --- |
| Application Load Balancer (+2 IPv4) | 0,035 | 0,07 |
| ECS Fargate 1 vCPU / 2 GB | 0,057 | 0,11 |
| RDS `db.t4g.micro` | 0,019 | 0,04 |
| NAT Gateway (+data) | 0,050 | 0,10 |
| CloudWatch, ECR, Secrets, S3 | ~0,01 | 0,02 |
| **Tổng** | **~0,17** | **~0,34 USD** |

Cộng thêm thời gian dựng và tập dượt (~4 giờ) thì cả quá trình ≈ **1 USD**.
Phần còn lại giữa các lần demo (RDS đã stop + S3 + Secrets + ECR) ≈ **4,5
USD/tháng**, và `nuke.sh` đưa về **0**.

Nguy hiểm duy nhất: **quên tắt**. Để nguyên 30 ngày ≈ **125 USD** — gần hết số
credit bạn có. Vì vậy `down.sh` xoá hẳn ALB và NAT chứ không chỉ scale về 0.

> Giá là ước tính cho `ap-southeast-1`, chưa thuế. Kiểm tra lại bằng
> [AWS Pricing Calculator](https://calculator.aws).

---

## 2. Kiến trúc

```
              Internet
                 │ HTTPS 443 (HTTP 80 -> 301 redirect)
     ┌───────────▼────────────┐
     │  Route 53 alias (A)    │  domain thật, miễn phí cho truy vấn alias
     │  ACM certificate       │  TLS tự xin + tự gia hạn, xác thực qua DNS
     └───────────┬────────────┘
                 ▼
  ┌──────────────────────────────── VPC 10.40.0.0/16, 2 AZ ─────────────────────┐
  │                                                                             │
  │  SUBNET PUBLIC (AZ-a, AZ-b)                                                 │
  │   ┌──────────────────────────────┐        ┌──────────────┐                   │
  │   │ Application Load Balancer    │        │ NAT Gateway  │◄── đường RA của   │
  │   │ sticky session, access logs  │        │ (bật/tắt)    │    task (OAuth,   │
  │   └───────────┬──────────────────┘        └──────▲───────┘    Gemini, SMTP)  │
  │               │ HTTP 8080 (chỉ SG của ALB được vào)  │                        │
  │  SUBNET PRIVATE (AZ-a, AZ-b)  ── không có IP public ─┤                        │
  │   ┌───────────▼──────────────────────────────┐       │                        │
  │   │ ECS Fargate service  (desired = 1)       │───────┘                        │
  │   │ Spring Boot, profile prod                │                                │
  │   │ ├─ Secrets Manager -> biến môi trường    │  (ECS inject lúc khởi động)    │
  │   │ ├─ S3 -> ảnh bìa + avatar (SDK, qua       │  (S3CoverImageStorage, prod)   │
  │   │ │  S3 Gateway Endpoint, không qua NAT)    │                                │
  │   │ └─ CloudWatch Logs  -> /ecs/booknet      │                                │
  │   └───────────┬──────────────────────────────┘                                │
  │               │ MySQL 3306 (TLS, chỉ SG của task được vào)                    │
  │   ┌───────────▼──────────────┐                        ┌──────────────────┐   │
  │   │ RDS MySQL 8.0            │                        │ S3 Gateway       │   │
  │   │ mật khẩu do RDS tự sinh  │                        │ Endpoint (free)  │   │
  │   │ + tự xoay trong Secrets  │                        └──────────────────┘   │
  │   │ PI + Enhanced Monitoring │                                                │
  │   └──────────────────────────┘                                                │
  └─────────────────────────────────────────────────────────────────────────────┘

   ECR (image)   S3 uploads bucket   CloudWatch alarms + dashboard   SNS -> email   ECS Exec (shell)
```

Ba stack CloudFormation, tách theo **tốc độ thay đổi** — đây là lý do thật sự
người ta chia stack, không phải để cho đẹp:

| Stack | Chứa gì | Đổi khi nào |
| --- | --- | --- |
| `booknet-foundation` | VPC, subnet, NAT (cờ bật/tắt), S3 endpoint, SG, ECR, Secrets, **ACM** | gần như không bao giờ |
| `booknet-data` | RDS, S3 uploads bucket | hiếm — và xoá là mất dữ liệu |
| `booknet-service` | ALB, listener, Route 53 record, ECS cluster/task/service, alarm, dashboard | **mỗi lần demo** (tạo rồi xoá) |

ACM nằm ở stack foundation có lý do: xác thực DNS mất vài phút, không nên làm
lại mỗi lần bật hệ thống trước giờ demo.

---

## 3. Những gì bạn học được ở đây

| Dịch vụ / kỹ thuật | Trong code này nó nằm ở đâu | Ý niệm cần nhớ |
| --- | --- | --- |
| VPC 3-tier | `10-foundation.yml` | Public chỉ chứa ALB/NAT; app và DB không bao giờ có IP public |
| Security group làm "firewall theo danh tính" | `DbIngressFromTask`, `TaskIngressFromAlb` | Mở theo *SG nguồn*, không theo dải IP |
| NAT Gateway vs VPC Endpoint | `NatGatewayEnabled`, `S3GatewayEndpoint` | Subnet private vẫn cần đường ra; endpoint S3 miễn phí, NAT tính tiền từng giờ |
| ALB | `30-service.yml` | Target group, health check, sticky session, HTTP→HTTPS redirect |
| ACM + Route 53 | `Certificate`, `DnsRecord` | TLS miễn phí, tự gia hạn, alias record không tính tiền truy vấn |
| ECS Fargate | `TaskDefinition`, `Service` | Không quản máy; CPU/RAM khai báo theo task; `awsvpc` mỗi task một ENI |
| Tách 2 IAM role | `ExecutionRole` vs `TaskRole` | Agent kéo image/đọc secret ≠ ứng dụng truy cập S3 |
| Secrets Manager | `Secrets:` trong task definition | Secret không nằm trong image, không nằm trong env file; RDS tự xoay mật khẩu |
| S3 cho ảnh bìa/avatar | `20-data.yml` (`UploadsBucket`), `S3CoverImageStorage`/`S3AvatarImageStorage` | Filesystem của Fargate mất khi task chết nên không lưu local; S3 bền vững, không cần mount, không cần NAT nhờ Gateway Endpoint |
| RDS được quản lý | `20-data.yml` | Multi-AZ, backup tự động, Performance Insights, slow query log |
| ECS Exec | `EnableExecuteCommand`, policy `ssmmessages` | Mở shell vào container không cần SSH, không cần bastion |
| Task chạy một lần | `SeederTaskDefinition` + `seed-db.sh` | Job khởi tạo dữ liệu chạy *trong* VPC, DB không cần public |
| Observability | alarm + dashboard trong `30-service.yml` | 4 tín hiệu vàng: lưu lượng, lỗi, độ trễ, bão hoà |
| Deployment an toàn | `DeploymentCircuitBreaker` | Bản mới không healthy thì tự rollback |
| Chi phí là quyết định kiến trúc | `up.sh` / `down.sh` | ALB và NAT tính tiền theo giờ tồn tại, không theo lượng dùng |

Mỗi template đều có comment giải thích **vì sao** chọn như vậy — đọc file là học
được, không chỉ copy.

---

## 4. Chuẩn bị (làm trước demo vài ngày, đừng để sát giờ)

1. **Hàng rào chi phí** (dùng lại template của bản kia, budget đầu tiên miễn phí):
   ```bash
   aws cloudformation deploy --region us-east-1 --stack-name booknet-budget \
     --template-file deploy/aws/cloudformation/budget-alarm.yml \
     --parameter-overrides NotifyEmail=you@example.com MonthlyLimitUsd=20 CreditBudgetUsd=160 \
     --capabilities CAPABILITY_IAM
   ```
2. **Domain + hosted zone Route 53.** Google OAuth không nhận IP hay tên DNS của
   ALB, nên phải có domain thật. Mua domain rẻ ở ngoài (~1–3 USD/năm), tạo hosted
   zone trong Route 53, rồi đổi NS ở nhà đăng ký sang 4 NS mà Route 53 cấp.
   Hosted zone: 0,50 USD/tháng.
3. **Công cụ**: AWS CLI v2 đã `aws configure`, Docker Desktop đang chạy, Git Bash
   hoặc WSL. (AWS CloudShell chạy được mọi script *trừ* `push-image.sh` vì
   CloudShell không có Docker.)
4. **Cấu hình**:
   ```bash
   cp deploy/aws-native/demo.env.example deploy/aws-native/demo.env
   # điền REGION, DOMAIN_NAME, HOSTED_ZONE_ID, ALERT_EMAIL
   ```
5. **Google OAuth**: thêm redirect URI `https://<domain>/login/oauth2/code/google`.
6. **SMTP**: Gmail App Password (16 ký tự liền) điền vào `.env` ở gốc repo.
   Muốn học thêm thì dùng Amazon SES — xem mục 8.

---

## 5. Dựng hệ thống (một lần, ~25 phút)

```bash
bash deploy/aws-native/scripts/provision.sh     # VPC + NAT + ECR + ACM + RDS + S3 uploads (~15')
bash deploy/aws-native/scripts/put-secrets.sh   # .env  -> Secrets Manager
bash deploy/aws-native/scripts/push-image.sh    # build + push app & seeder (~6')
bash deploy/aws-native/scripts/up.sh            # ALB + ECS service, chờ healthy (~6')
bash deploy/aws-native/scripts/seed-db.sh       # nạp database/booknet_db.sql
```

Kiểm tra bằng HTML thật, không chỉ xem log:

```bash
curl -I https://<domain>/                  # 200 + chứng chỉ hợp lệ
curl -s https://<domain>/login | head -40  # form login render được
```

Rồi tự tay thử hết luồng: đăng ký → nhận email xác thực → bấm link → đăng nhập
Google → upload ảnh bìa → **xoá task** (`aws ecs update-service --force-new-deployment`)
→ kiểm tra ảnh vẫn còn (chứng minh ảnh thật sự nằm trên S3 chứ không phải đĩa
tạm của task, đây là câu hỏi hay bị hỏi khi bảo vệ).

**Tập dượt xong thì chạy ngay:**

```bash
bash deploy/aws-native/scripts/down.sh
```

---

## 6. Ngày demo

| Thời điểm | Việc | Thời gian |
| --- | --- | --- |
| T-30 phút | `up.sh` | ~15 phút (chờ RDS + ALB + task healthy) |
| T-15 phút | `curl -I https://<domain>/` → 200; mở sẵn tab Dashboard | 2 phút |
| T-10 phút | Mở sẵn: trang chủ, CloudWatch dashboard, console ECS, console RDS | |
| Khi demo | Có thể trình diễn: `aws logs tail /ecs/booknet --follow`, ECS Exec vào container, bật Multi-AZ, xem Performance Insights | |
| Ngay sau demo | **`down.sh`** | ~5 phút |

Hai mẹo gây ấn tượng, chuẩn bị trước:

```bash
# Mở shell vào container đang chạy production - không SSH, không bastion
aws ecs execute-command --cluster booknet-cluster --service booknet-service \
  --container app --interactive --command /bin/bash

# Tự chữa lành: xoá task đang chạy, ECS tự dựng task mới, ALB tự chuyển lưu lượng
aws ecs list-tasks --cluster booknet-cluster --service-name booknet-service
aws ecs stop-task --cluster booknet-cluster --task <task-id>
```

---

## 7. Chi phí được điều khiển thế nào

`up.sh` và `down.sh` đụng đúng 3 thứ đắt tiền:

| Tài nguyên | Vì sao phải tắt | Cách tắt |
| --- | --- | --- |
| ALB | 0,025 USD/giờ **dù không ai truy cập** ≈ 18 USD/tháng | `down.sh` xoá hẳn stack service |
| NAT Gateway | 0,045 USD/giờ ≈ 32 USD/tháng | `down.sh` đổi `NatGatewayEnabled=false` (stack update) |
| Fargate + RDS compute | tính theo giờ chạy | `down.sh` xoá service, `stop-db-instance` |
| RDS storage, S3, Secrets, ECR | không tắt được nếu muốn giữ dữ liệu | ~4,5 USD/tháng; `nuke.sh` nếu muốn về 0 |

**RDS chỉ cho stop tối đa 7 ngày**, sau đó AWS tự start lại. Nếu lần demo sau
cách hơn một tuần: `nuke.sh` rồi `provision.sh` lại, hoặc đặt nhắc stop lại.

---

## 8. Mở rộng để học thêm (không bắt buộc)

- **Amazon SES thay Gmail**: verify domain trong SES (Route 53 tự thêm record
  DKIM), tạo SMTP credential, đổi `MAIL_HOST=email-smtp.ap-southeast-1.amazonaws.com`.
  Nhớ: SES sandbox chỉ gửi được tới địa chỉ đã verify — muốn gửi cho người lạ
  phải xin production access trước vài ngày.
- **Bỏ NAT Gateway bằng VPC Interface Endpoint** cho ECR api/dkr, Secrets
  Manager, CloudWatch Logs. Kiến trúc kín hoàn toàn, nhưng 4 endpoint × 2 AZ ×
  0,01 USD/giờ **đắt hơn** một NAT — bài học hay về "an toàn hơn không có nghĩa
  là rẻ hơn".
- **Session ra Redis (ElastiCache) rồi `DesiredCount=2`**: lúc đó mới scale
  ngang thật và mới dùng được autoscaling. Hiện Booknet giữ session trong RAM
  nên `DesiredCount` cố ý giới hạn ở 1.
- **CI/CD**: GitHub Actions + OIDC role (không cần access key dài hạn) →
  `push-image.sh` + `aws ecs update-service --force-new-deployment`.
- **CloudFront trước S3**: ảnh bìa/avatar hiện phục vụ thẳng từ `UploadsBucket`;
  thêm CloudFront phía trước để cache + HTTPS edge, giảm tải S3 và latency.
- **WAF trước ALB**, **RDS Proxy** — mỗi thứ là
  một bài học riêng, đừng làm cùng lúc trước ngày demo.

---

## 9. Sự cố hay gặp

| Hiện tượng | Nguyên nhân thường gặp |
| --- | --- |
| Task khởi động rồi chết ngay | `GOOGLE_CLIENT_ID`/`SECRET` còn là `replace-me` → chạy `put-secrets.sh` rồi `up.sh` |
| Target group mãi `unhealthy` | App chưa boot xong (grace 300s), hoặc không kết nối được RDS → xem `aws logs tail /ecs/booknet --follow` |
| `CannotPullContainerError` | NAT đang tắt → `up.sh`, hoặc chưa `push-image.sh` |
| Google trả lỗi `redirect_uri_mismatch` | Redirect URI trong Google Console phải đúng `https://<domain>/login/oauth2/code/google` |
| Link trong email vẫn là `http://` | Thiếu `server.forward-headers-strategy=framework` (đã thêm vào `application-prod.properties`) |
| Đăng nhập xong lại bị đăng xuất | `DesiredCount` > 1 với session trong RAM — giữ ở 1 |
| `up.sh` báo stack `ROLLBACK_COMPLETE` | Xoá stack service rồi chạy lại: `aws cloudformation delete-stack --stack-name booknet-service` |

---

## 10. Nội dung thư mục

```
deploy/aws-native/
├── README.md                      # file này
├── demo.env.example               # cấu hình cho script (copy thành demo.env)
├── cloudformation/
│   ├── 10-foundation.yml          # VPC 2AZ, NAT có cờ, S3 endpoint, SG, ECR, Secrets, ACM
│   ├── 20-data.yml                # RDS MySQL private + S3 uploads bucket
│   └── 30-service.yml             # ALB, ECS Fargate, seeder task, alarm, dashboard
├── seeder/
│   ├── Dockerfile                 # mysql client + file dump
│   └── seed.sh                    # chờ RDS, nạp dump (bỏ qua nếu đã có dữ liệu)
└── scripts/
    ├── _env.sh                    # cấu hình + helper dùng chung
    ├── provision.sh               # tạo stack 10 + 20 (một lần)
    ├── put-secrets.sh             # .env -> Secrets Manager
    ├── push-image.sh              # build + push app & seeder lên ECR
    ├── up.sh                      # TRƯỚC DEMO: NAT on, RDS start, deploy stack 30
    ├── seed-db.sh                 # chạy task seeder nạp dữ liệu mẫu
    ├── db-shell.sh                # mở mysql client vào RDS qua ECS Exec (DML/DDL thủ công)
    ├── apply-production-seed.sh   # nạp database/booknet-seed-production.sql, không cần dán tay
    ├── down.sh                    # SAU DEMO: xoá stack 30, RDS stop, NAT off
    └── nuke.sh                    # xoá sạch về 0 USD
```

---

## 11. Chạy DML/DDL thủ công trên RDS production

RDS luôn `PubliclyAccessible: false` (`20-data.yml`) và không có bastion/EC2 nào
trong VPC, nên không thể `mysql -h <endpoint>` thẳng từ máy bạn. Thay vào đó,
`DbShellTaskDefinition` (`30-service.yml`) chạy một task Fargate tạm bằng chính
image seeder (đã có sẵn mysql client), nhưng chỉ `sleep` thay vì nạp dữ liệu —
giữ container sống đủ lâu để mở shell qua ECS Exec, giống cách `ShellCommand`
(output của stack) mở shell vào container `app`, nhưng container này có mysql
client và biết sẵn `DB_HOST/DB_USER/DB_PASS/DB_NAME`.

Lần đầu dùng, cần cập nhật stack `service` để có `DbShellTaskDefinition` (các
lần sau không cần làm lại bước này nếu không đổi `30-service.yml`):

```bash
aws cloudformation deploy --region ap-southeast-1 --stack-name booknet-service \
  --template-file deploy/aws-native/cloudformation/30-service.yml \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides $(aws cloudformation describe-stacks --stack-name booknet-service \
    --query 'Stacks[0].Parameters[].[join(`=`,[ParameterKey,ParameterValue])]' --output text)
```

Rồi mỗi khi cần chạy DML/DDL thủ công:

```bash
bash deploy/aws-native/scripts/db-shell.sh
```

Script mở `mysql>` ngay trong terminal của bạn, gõ SQL bình thường, `exit` hoặc
Ctrl+D để thoát — task tạm tự dừng ngay sau đó (không tính thêm phí Fargate).
Không bao giờ expose RDS ra Internet trong suốt quá trình này.

### Nạp batch `database/booknet-seed-production.sql` không cần dán tay

File này tương đương `DevelopmentUserDataInitializer`/`DevelopmentBookDataInitializer`
(profile `local`), viết idempotent (`INSERT IGNORE`/`WHERE NOT EXISTS`) nên chạy
lại nhiều lần không tạo trùng. Thay vì mở `db-shell.sh` rồi copy-paste cả khối
vào prompt `mysql>`, dùng:

```bash
bash deploy/aws-native/scripts/apply-production-seed.sh
```

Script này chạy đúng task Fargate tạm như `db-shell.sh`, nhưng thay vì mở shell
tương tác thì chạy thẳng một lệnh `mysql ... < /seed/booknet-seed-production.sql`
rồi tự thoát và tự dừng task. File `.sql` đã được build sẵn vào image seeder
(`deploy/aws-native/seeder/Dockerfile`) — nếu image trên ECR chưa có bản mới
nhất, chạy `push-image.sh` trước.

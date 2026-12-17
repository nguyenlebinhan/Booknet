#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — BẬT hệ thống trước giờ demo  (chạy trước ~25 phút)
#
#   bash deploy/aws-native/scripts/up.sh
#
# Làm 3 việc theo đúng thứ tự:
#   1. Bật NAT Gateway  (task ở subnet private cần đường ra Internet để kéo
#      image, gọi Google OAuth / Gemini / PayOS / SMTP)
#   2. Start RDS        (RDS đã stop thì phải chờ ~5-8 phút mới available)
#   3. Deploy stack service: ALB + HTTPS listener + ECS service desired=1
#      rồi chờ tới khi target group báo healthy
#
# Vì sao tạo lại hẳn stack service mỗi lần: ALB tính tiền theo GIỜ TỒN TẠI
# (~0,025 USD/h ≈ 18 USD/tháng) dù không có ai truy cập. Xoá nó sau demo là
# khoản tiết kiệm lớn nhất. Chứng chỉ ACM nằm ở stack foundation nên không phải
# xác thực DNS lại, và alias record Route 53 tự trỏ sang ALB mới.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

START_TS="$(date +%s)"
stack_exists "$STACK_FOUNDATION" || { echo "Chua co $STACK_FOUNDATION. Chay provision.sh truoc." >&2; exit 1; }

echo "=== 1/3  Bat NAT Gateway ==="
update_param "$STACK_FOUNDATION" NatGatewayEnabled true

echo "=== 2/3  Start RDS ==="
DB_ID="$(stack_output "$STACK_DATA" DbInstanceId)"
[ -n "$DB_ID" ] || { echo "Chua co $STACK_DATA. Chay provision.sh truoc." >&2; exit 1; }
DB_STATE="$(aws rds describe-db-instances --db-instance-identifier "$DB_ID" \
            --query 'DBInstances[0].DBInstanceStatus' --output text)"
echo "    trang thai hien tai: $DB_STATE"
if [ "$DB_STATE" = "stopped" ]; then
  aws rds start-db-instance --db-instance-identifier "$DB_ID" >/dev/null
  echo "    dang khoi dong, cho available (5-8 phut)..."
fi
aws rds wait db-instance-available --db-instance-identifier "$DB_ID"
echo "    RDS available: $(stack_output "$STACK_DATA" DbEndpoint)"

echo "=== 3/3  Deploy $STACK_SERVICE (ALB + ECS service) ==="
CERT_ARN="$(stack_output "$STACK_FOUNDATION" CertificateArn)"
aws cloudformation deploy \
  --stack-name "$STACK_SERVICE" \
  --template-file "$CF_DIR/30-service.yml" \
  --capabilities CAPABILITY_NAMED_IAM \
  --no-fail-on-empty-changeset \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      ImageTag="${IMAGE_TAG:-latest}" \
      SeederImageTag="${SEEDER_IMAGE_TAG:-seeder}" \
      TaskCpu="${TASK_CPU:-1024}" \
      TaskMemory="${TASK_MEMORY:-2048}" \
      DesiredCount=1 \
      DomainName="${DOMAIN_NAME:-}" \
      CertificateArn="${CERT_ARN:-}" \
      HostedZoneId="${HOSTED_ZONE_ID:-}" \
      DdlAuto="${DDL_AUTO:-update}" \
      MailHost="${MAIL_HOST:-smtp.gmail.com}" \
      MailPort="${MAIL_PORT:-587}" \
      ContactToEmail="${CONTACT_TO:-}" \
      MailFrom="${MAIL_FROM:-}" \
      ContainerInsights="${CONTAINER_INSIGHTS:-enabled}" \
      AlertEmail="${ALERT_EMAIL:-}" \
      EnableAlbAccessLogs="${ENABLE_ALB_ACCESS_LOGS:-false}"

echo ">>> Cho ECS service on dinh (task pass health check)..."
aws ecs wait services-stable \
  --cluster "$(stack_output "$STACK_SERVICE" ClusterName)" \
  --services "$(stack_output "$STACK_SERVICE" ServiceName)" || true

URL="$(stack_output "$STACK_SERVICE" ApplicationUrl)"
CODE="$(curl -s -o /dev/null -w '%{http_code}' --max-time 20 "$URL/" || echo 000)"
MINS=$(( ($(date +%s) - START_TS) / 60 ))

cat <<DONE

================================================================================
HE THONG DANG CHAY  (mat $MINS phut)

  URL        : $URL      (HTTP $CODE  <- mong doi 200)
  Dashboard  : $(stack_output "$STACK_SERVICE" DashboardUrl)
  Log        : $(stack_output "$STACK_SERVICE" LogsCommand)
  Shell      : $(stack_output "$STACK_SERVICE" ShellCommand)

Lan dau tien: chay seed-db.sh de nap du lieu mau.
Chi phi dang chay ~0,15 USD/gio (ALB + Fargate + RDS + NAT).
SAU DEMO CHAY NGAY:  bash deploy/aws-native/scripts/down.sh
================================================================================
DONE

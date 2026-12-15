#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — tạo hạ tầng sống lâu dài (chạy MỘT LẦN, nên làm trước demo vài ngày)
#
#   bash deploy/aws-native/scripts/provision.sh
#
# Tạo 2 stack:
#   booknet-foundation : VPC 2 AZ, NAT (bật), S3 endpoint, SG, ECR, Secrets, ACM
#   booknet-data       : RDS MySQL (private), S3 bucket cho ảnh bìa/avatar
#
# Mất ~15 phút, phần lớn là chờ RDS. Sau script này hãy chạy:
#   put-secrets.sh → push-image.sh → up.sh → seed-db.sh
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

echo "=== 1/2  $STACK_FOUNDATION (VPC, NAT, ECR, Secrets, ACM) ==="
aws cloudformation deploy \
  --stack-name "$STACK_FOUNDATION" \
  --template-file "$CF_DIR/10-foundation.yml" \
  --capabilities CAPABILITY_NAMED_IAM \
  --no-fail-on-empty-changeset \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      NatGatewayEnabled=true \
      DomainName="${DOMAIN_NAME:-}" \
      HostedZoneId="${HOSTED_ZONE_ID:-}" \
      EnableAlbAccessLogs="${ENABLE_ALB_ACCESS_LOGS:-false}"

REPO_URI="$(stack_output "$STACK_FOUNDATION" RepositoryUri)"
CERT_ARN="$(stack_output "$STACK_FOUNDATION" CertificateArn)"
echo "    ECR : $REPO_URI"
echo "    ACM : ${CERT_ARN:-<chua co domain>}"

echo "=== 2/2  $STACK_DATA (RDS + S3 bucket) — buoc nay lau nhat, ~10-12 phut ==="
aws cloudformation deploy \
  --stack-name "$STACK_DATA" \
  --template-file "$CF_DIR/20-data.yml" \
  --capabilities CAPABILITY_IAM \
  --no-fail-on-empty-changeset \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      DBInstanceClass="${DB_INSTANCE_CLASS:-db.t4g.micro}" \
      DBAllocatedStorage="${DB_ALLOCATED_STORAGE:-20}" \
      MultiAZ="${MULTI_AZ:-false}" \
      EnablePerformanceInsights="${ENABLE_PERFORMANCE_INSIGHTS:-false}"

cat <<DONE

================================================================================
Ha tang nen da san sang.

  RDS endpoint : $(stack_output "$STACK_DATA" DbEndpoint)
  S3 uploads   : $(stack_output "$STACK_DATA" UploadsBucketName)
  ECR          : $REPO_URI

Buoc tiep theo:
  1. bash deploy/aws-native/scripts/put-secrets.sh      # Google OAuth, SMTP, ...
  2. bash deploy/aws-native/scripts/push-image.sh        # build + push image
  3. bash deploy/aws-native/scripts/up.sh                # bat ALB + ECS service
  4. bash deploy/aws-native/scripts/seed-db.sh           # nap du lieu mau

NGAY SAU KHI TEST XONG, chay down.sh de khong chay tien ngoai gio demo.
================================================================================
DONE

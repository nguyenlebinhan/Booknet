#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — TẮT hệ thống ngay sau demo (quan trọng nhất về tiền)
#
#   bash deploy/aws-native/scripts/down.sh
#
# Thứ tự ngược với up.sh:
#   1. Xoá stack service  -> hết tiền ALB (~18 USD/tháng nếu để quên) + Fargate
#   2. Stop RDS           -> hết tiền compute, chỉ còn tiền storage
#   3. Tắt NAT Gateway    -> hết tiền NAT (~32 USD/tháng nếu để quên)
#
# GIỮ LẠI: VPC, ECR, Secrets, ACM, RDS (đã stop), S3 bucket -> còn ~4 USD/tháng,
# và bật lại cho lần demo sau chỉ mất ~15 phút bằng up.sh.
# Muốn xoá sạch về 0 thì dùng nuke.sh.
#
# LƯU Ý: RDS chỉ cho stop tối đa 7 NGÀY, sau đó AWS tự start lại. Demo cách
# nhau hơn một tuần thì nên nuke.sh rồi provision lại, hoặc nhớ stop lại.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

echo "=== 1/3  Xoa $STACK_SERVICE (ALB + ECS) ==="
if stack_exists "$STACK_SERVICE"; then
  # Ha desired count truoc cho task thoat gon gang, roi xoa stack.
  CLUSTER="$(stack_output "$STACK_SERVICE" ClusterName)"
  SERVICE="$(stack_output "$STACK_SERVICE" ServiceName)"
  if [ -n "$CLUSTER" ] && [ -n "$SERVICE" ]; then
    aws ecs update-service --cluster "$CLUSTER" --service "$SERVICE" \
      --desired-count 0 >/dev/null 2>&1 || true
    aws ecs wait services-stable --cluster "$CLUSTER" --services "$SERVICE" 2>/dev/null || true
  fi
  aws cloudformation delete-stack --stack-name "$STACK_SERVICE"
  echo "    dang xoa, cho hoan tat (~3-5 phut)..."
  aws cloudformation wait stack-delete-complete --stack-name "$STACK_SERVICE"
  echo "    da xoa"
else
  echo "    khong ton tai, bo qua"
fi

echo "=== 2/3  Stop RDS ==="
DB_ID="$(stack_output "$STACK_DATA" DbInstanceId)"
if [ -n "$DB_ID" ]; then
  STATE="$(aws rds describe-db-instances --db-instance-identifier "$DB_ID" \
           --query 'DBInstances[0].DBInstanceStatus' --output text 2>/dev/null || echo absent)"
  case "$STATE" in
    available)
      aws rds stop-db-instance --db-instance-identifier "$DB_ID" >/dev/null
      echo "    dang stop (khong can cho, tu hoan tat sau vai phut)"
      ;;
    stopped|stopping) echo "    da stop" ;;
    *) echo "    trang thai '$STATE' - khong stop duoc luc nay" ;;
  esac
else
  echo "    khong tim thay RDS, bo qua"
fi

echo "=== 3/3  Tat NAT Gateway ==="
update_param "$STACK_FOUNDATION" NatGatewayEnabled false

cat <<DONE

================================================================================
DA TAT.

Con lai (khong tranh duoc neu muon giu du lieu):
  RDS storage 20 GiB        ~2,8 USD/thang
  Secrets Manager (2 secret) ~0,8 USD/thang
  S3 (anh bia) + ECR + hosted zone  ~0,9 USD/thang
  --------------------------------------------
  Tong                       ~4,5 USD/thang   (~0,006 USD/gio)

Bat lai cho buoi demo sau:  bash deploy/aws-native/scripts/up.sh   (~15 phut)
Xoa sach ve 0 USD:          bash deploy/aws-native/scripts/nuke.sh
Kiem tra lai bang mat:      Billing -> Cost Explorer (so lieu tre ~24h)
================================================================================
DONE

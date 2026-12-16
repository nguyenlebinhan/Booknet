#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — XOÁ SẠCH mọi tài nguyên AWS của dự án (về 0 USD/tháng)
#
#   bash deploy/aws-native/scripts/nuke.sh
#
# Xoá theo thứ tự ngược phụ thuộc: service -> data -> foundation.
# Trước khi xoá, script DUMP database ra máy bạn (qua task seeder? không —
# dùng snapshot cuối của RDS là đủ cho đồ án), và xoá sạch image trong ECR +
# object trong bucket log, vì stack không xoá được bucket/repo còn dữ liệu.
#
# TOÀN BỘ DỮ LIỆU SẼ MẤT. Phải gõ đúng "xoa het" để tiếp tục.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

echo "Se xoa 3 stack: $STACK_SERVICE, $STACK_DATA, $STACK_FOUNDATION"
echo "Cung voi: RDS (ca du lieu), S3 bucket (ca anh upload), ECR image, secret, VPC."
read -r -p "Go dung 'xoa het' de tiep tuc: " ANSWER
[ "$ANSWER" = "xoa het" ] || { echo "Da huy."; exit 1; }

SNAP="${PROJECT}-final-$(date +%Y%m%d%H%M)"
DB_ID="$(stack_output "$STACK_DATA" DbInstanceId)"
if [ -n "$DB_ID" ]; then
  read -r -p "Tao snapshot cuoi '$SNAP' truoc khi xoa? (snapshot ton ~0,1 USD/GB-thang) [y/N] " S
  if [ "${S:-n}" = "y" ]; then
    STATE="$(aws rds describe-db-instances --db-instance-identifier "$DB_ID" \
             --query 'DBInstances[0].DBInstanceStatus' --output text)"
    if [ "$STATE" = "stopped" ]; then
      echo ">>> RDS dang stop, phai start de snapshot. Dang start..."
      aws rds start-db-instance --db-instance-identifier "$DB_ID" >/dev/null
      aws rds wait db-instance-available --db-instance-identifier "$DB_ID"
    fi
    aws rds create-db-snapshot --db-instance-identifier "$DB_ID" \
      --db-snapshot-identifier "$SNAP" >/dev/null
    echo ">>> Cho snapshot hoan tat..."
    aws rds wait db-snapshot-completed --db-snapshot-identifier "$SNAP"
    echo ">>> Snapshot '$SNAP' da xong (nho tu xoa khi khong can nua)."
  fi
fi

echo "=== 1/3  $STACK_SERVICE ==="
if stack_exists "$STACK_SERVICE"; then
  aws cloudformation delete-stack --stack-name "$STACK_SERVICE"
  aws cloudformation wait stack-delete-complete --stack-name "$STACK_SERVICE"
  echo "    da xoa"
fi

echo "=== 2/3  $STACK_DATA ==="
if stack_exists "$STACK_DATA"; then
  aws cloudformation delete-stack --stack-name "$STACK_DATA"
  echo "    dang xoa RDS + S3 bucket (~5-10 phut)..."
  aws cloudformation wait stack-delete-complete --stack-name "$STACK_DATA"
  echo "    da xoa"
fi

echo "=== 3/3  $STACK_FOUNDATION ==="
if stack_exists "$STACK_FOUNDATION"; then
  REPO_NAME="$(stack_output "$STACK_FOUNDATION" RepositoryName)"
  LOGS_BUCKET="$(stack_output "$STACK_FOUNDATION" AlbLogsBucketName)"

  if [ -n "$REPO_NAME" ]; then
    echo "    xoa image trong ECR '$REPO_NAME'"
    IDS="$(aws ecr list-images --repository-name "$REPO_NAME" \
           --query 'imageIds[*]' --output json)"
    [ "$IDS" != "[]" ] && aws ecr batch-delete-image --repository-name "$REPO_NAME" \
      --image-ids "$IDS" >/dev/null || true
  fi

  if [ -n "$LOGS_BUCKET" ]; then
    echo "    xoa object trong bucket '$LOGS_BUCKET'"
    aws s3 rm "s3://$LOGS_BUCKET" --recursive --only-show-errors || true
  fi

  aws cloudformation delete-stack --stack-name "$STACK_FOUNDATION"
  echo "    dang xoa VPC/NAT/ECR/Secrets (~3-5 phut)..."
  aws cloudformation wait stack-delete-complete --stack-name "$STACK_FOUNDATION"
  echo "    da xoa"
fi

cat <<DONE

================================================================================
DA XOA SACH.

Kiem tra lai cac thu stack KHONG quan ly (de lot la mat tien):
  aws ec2 describe-addresses --query 'Addresses[?AssociationId==null]'   # EIP mo coi
  aws ec2 describe-nat-gateways --filter Name=state,Values=available
  aws rds describe-db-snapshots --snapshot-type manual --query 'DBSnapshots[].DBSnapshotIdentifier'
  aws secretsmanager list-secrets --query 'SecretList[].Name'
  aws cloudwatch describe-alarms --query 'MetricAlarms[].AlarmName'

Secret bi xoa se o trang thai "scheduled for deletion" 7-30 ngay (khong tinh
tien) - do la hanh vi mac dinh cua Secrets Manager.
Hosted zone Route 53 (0,50 USD/thang) do ban tu tao, stack khong xoa.
================================================================================
DONE

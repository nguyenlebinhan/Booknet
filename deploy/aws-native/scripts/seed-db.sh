#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — nạp dữ liệu mẫu vào RDS bằng MỘT Fargate task chạy một lần
#
#   bash deploy/aws-native/scripts/seed-db.sh           # bỏ qua nếu DB đã có bảng
#   bash deploy/aws-native/scripts/seed-db.sh --force   # GHI ĐÈ, nạp lại từ đầu
#
# Cách này "thuần AWS": task chạy trong subnet private, dùng đúng security group
# của app, đọc mật khẩu từ secret do RDS quản lý. Không cần mở RDS ra Internet,
# không cần EC2 bastion, không cần cài MySQL client trên máy bạn.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

FORCE=0
[ "${1:-}" = "--force" ] && FORCE=1

CLUSTER="$(stack_output "$STACK_SERVICE" ClusterName)"
TASK_DEF="$(stack_output "$STACK_SERVICE" SeederTaskDefinition)"
[ -n "$CLUSTER" ] && [ -n "$TASK_DEF" ] || { echo "Chua co $STACK_SERVICE. Chay up.sh truoc." >&2; exit 1; }

SUBNETS="$(stack_output "$STACK_FOUNDATION" PrivateSubnets)"
TASK_SG="$(stack_output "$STACK_FOUNDATION" TaskSecurityGroupId)"

echo ">>> Chay task seeder (force=$FORCE)"
TASK_ARN="$(aws ecs run-task \
  --cluster "$CLUSTER" \
  --task-definition "$TASK_DEF" \
  --launch-type FARGATE \
  --count 1 \
  --network-configuration "awsvpcConfiguration={subnets=[$SUBNETS],securityGroups=[$TASK_SG],assignPublicIp=DISABLED}" \
  --overrides "{\"containerOverrides\":[{\"name\":\"seeder\",\"environment\":[{\"name\":\"FORCE\",\"value\":\"$FORCE\"}]}]}" \
  --query 'tasks[0].taskArn' --output text)"

[ -n "$TASK_ARN" ] && [ "$TASK_ARN" != "None" ] || { echo "Khong tao duoc task" >&2; exit 1; }
TASK_ID="${TASK_ARN##*/}"
echo "    task: $TASK_ID"
echo ">>> Cho task chay xong..."
aws ecs wait tasks-stopped --cluster "$CLUSTER" --tasks "$TASK_ARN"

EXIT_CODE="$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK_ARN" \
             --query 'tasks[0].containers[0].exitCode' --output text)"
REASON="$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK_ARN" \
          --query 'tasks[0].stoppedReason' --output text)"

echo ">>> Log cua task:"
aws logs tail "/ecs/$PROJECT" --since 15m \
  --log-stream-name-prefix "seeder/seeder/$TASK_ID" 2>/dev/null \
  || aws logs tail "/ecs/$PROJECT" --since 15m 2>/dev/null | tail -40

echo
if [ "$EXIT_CODE" = "0" ]; then
  echo ">>> Seed THANH CONG. Mo lai trang chu de kiem tra danh sach sach."
  echo ">>> Neu app dang chay truoc khi seed, restart cho chac:"
  echo "    aws ecs update-service --cluster $CLUSTER --service ${PROJECT}-service --force-new-deployment"
else
  echo ">>> Seed THAT BAI (exitCode=$EXIT_CODE, reason=$REASON). Doc log o tren." >&2
  exit 1
fi

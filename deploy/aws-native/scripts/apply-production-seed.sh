#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — nạp database/booknet-seed-production.sql vào RDS, không cần tay gõ
#
#   bash deploy/aws-native/scripts/apply-production-seed.sh
#
# Giống db-shell.sh (task Fargate tạm qua ECS Exec, RDS vẫn không public), nhưng
# thay vì mở prompt mysql> để dán tay, chạy thẳng:
#   mysql ... < /seed/booknet-seed-production.sql
# là một lệnh một lần rồi tự thoát. File đã COPY sẵn vào image seeder
# (deploy/aws-native/seeder/Dockerfile) nên cần "push-image.sh" lại nếu image
# đang chạy trên ECR chưa có bản mới.
#
# An toàn chạy lại nhiều lần: file .sql dùng INSERT IGNORE / WHERE NOT EXISTS.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws

CLUSTER="$(stack_output "$STACK_SERVICE" ClusterName)"
TASK_DEF="$(stack_output "$STACK_SERVICE" DbShellTaskDefinition)"
[ -n "$CLUSTER" ] && [ -n "$TASK_DEF" ] || {
  echo "Chua co DbShellTaskDefinition trong stack $STACK_SERVICE." >&2
  echo "Chay lai: aws cloudformation deploy --region $REGION --stack-name $STACK_SERVICE \\" >&2
  echo "  --template-file $CF_DIR/30-service.yml --capabilities CAPABILITY_NAMED_IAM \\" >&2
  echo "  --parameter-overrides \$(aws cloudformation describe-stacks --stack-name $STACK_SERVICE \\" >&2
  echo "  --query 'Stacks[0].Parameters[].[join(\`=\`,[ParameterKey,ParameterValue])]' --output text)" >&2
  exit 1
}

SUBNETS="$(stack_output "$STACK_FOUNDATION" PrivateSubnets)"
TASK_SG="$(stack_output "$STACK_FOUNDATION" TaskSecurityGroupId)"

echo ">>> Chay task tam (apply-production-seed, tu dong dung sau 1 gio neu loi)"
TASK_ARN="$(aws ecs run-task \
  --cluster "$CLUSTER" \
  --task-definition "$TASK_DEF" \
  --launch-type FARGATE \
  --enable-execute-command \
  --count 1 \
  --network-configuration "awsvpcConfiguration={subnets=[$SUBNETS],securityGroups=[$TASK_SG],assignPublicIp=DISABLED}" \
  --query 'tasks[0].taskArn' --output text)"

[ -n "$TASK_ARN" ] && [ "$TASK_ARN" != "None" ] || { echo "Khong tao duoc task" >&2; exit 1; }
TASK_ID="${TASK_ARN##*/}"
echo "    task: $TASK_ID"

echo ">>> Cho task RUNNING..."
aws ecs wait tasks-running --cluster "$CLUSTER" --tasks "$TASK_ARN"

# ECS Exec Agent la mot managed agent rieng, khoi dong SAU khi container da
# RUNNING - co the mat them 30-90s. Cho den khi agent that su RUNNING, khong
# doan mo mot con so sleep co dinh (hay gay loi InvalidParameterException).
echo ">>> Cho ECS Exec agent san sang..."
AGENT_STATUS=""
for i in $(seq 1 24); do
  AGENT_STATUS="$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK_ARN" \
    --query 'tasks[0].containers[0].managedAgents[?name==`ExecuteCommandAgent`].lastStatus | [0]' \
    --output text 2>/dev/null)"
  [ "$AGENT_STATUS" = "RUNNING" ] && { echo "    agent RUNNING sau ${i}x5s"; break; }
  sleep 5
done
[ "$AGENT_STATUS" = "RUNNING" ] || echo "    canh bao: agent van la '$AGENT_STATUS', van thu execute-command..." >&2

cleanup() {
  echo ">>> Dung task tam ($TASK_ID)"
  aws ecs stop-task --cluster "$CLUSTER" --task "$TASK_ARN" --reason "apply-production-seed done" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo ">>> Nap /seed/booknet-seed-production.sql vao \$DB_NAME"
aws ecs execute-command --cluster "$CLUSTER" --task "$TASK_ARN" --container db-shell \
  --interactive --command \
  "sh -c 'MYSQL_PWD=\"\$DB_PASS\" mysql --host \"\$DB_HOST\" --port \"\$DB_PORT\" -u\"\$DB_USER\" --default-character-set=utf8mb4 \"\$DB_NAME\" < /seed/booknet-seed-production.sql && echo OK'"

echo ">>> Xong."

# BOOKNET — lệnh AWS CLI để kiểm tra thủ công

Copy từng khối lệnh vào terminal (bash/git-bash) khi cần kiểm tra. Luôn chạy
khối "Thiết lập" trước, trong cùng 1 phiên shell, rồi mới chạy các khối khác.

## 0. Thiết lập (chạy trước, mỗi phiên terminal mới)

```bash
cd "/c/Users/ADMIN/Desktop/code and game/ojt/Booknet"
. deploy/aws-native/demo.env
REGION="${REGION:-ap-southeast-1}"
PROJECT="${PROJECT:-booknet}"
export AWS_DEFAULT_REGION="$REGION" AWS_PAGER=""
```

## 1. Trạng thái 3 stack CloudFormation

```bash
for s in "$PROJECT-foundation" "$PROJECT-data" "$PROJECT-service"; do
  aws cloudformation describe-stacks --stack-name "$s" \
    --query 'Stacks[0].StackStatus' --output text 2>&1 | sed "s/^/$s: /"
done
```

## 2. Lý do lỗi gần nhất của một stack (đổi tên stack khi cần)

```bash
aws cloudformation describe-stack-events --stack-name "$PROJECT-service" \
  --query "StackEvents[?contains(ResourceStatus,'FAILED')].[Timestamp,LogicalResourceId,ResourceStatusReason]" \
  --output table
```

## 3. Image trong ECR (đã push chưa, tag + thời gian)

```bash
REPO="$(aws cloudformation describe-stacks --stack-name "$PROJECT-foundation" \
  --query "Stacks[0].Outputs[?OutputKey=='RepositoryName'].OutputValue" --output text)"
aws ecr describe-images --repository-name "$REPO" \
  --query 'sort_by(imageDetails,&imagePushedAt)[-5:].[imageTags[0],imagePushedAt,imageSizeInBytes]' \
  --output table
```

## 4. ECS service / task (chỉ chạy được sau khi `up.sh` đã tạo lại stack service)

```bash
CLUSTER="$(aws cloudformation describe-stacks --stack-name "$PROJECT-service" \
  --query "Stacks[0].Outputs[?OutputKey=='ClusterName'].OutputValue" --output text)"
SERVICE="$(aws cloudformation describe-stacks --stack-name "$PROJECT-service" \
  --query "Stacks[0].Outputs[?OutputKey=='ServiceName'].OutputValue" --output text)"

# trạng thái service + deployment
aws ecs describe-services --cluster "$CLUSTER" --services "$SERVICE" \
  --query 'services[0].{status:status,running:runningCount,desired:desiredCount,deployments:deployments[].{status:status,reason:rolloutStateReason}}'

# các task đã STOPPED gần đây + lý do dừng + exitCode từng container
aws ecs list-tasks --cluster "$CLUSTER" --service-name "$SERVICE" --desired-status STOPPED \
  --query 'taskArns' --output text | tr '\t' '\n' | while read -r t; do
    [ -n "$t" ] && aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$t" \
      --query 'tasks[0].{stoppedReason:stoppedReason,containers:containers[].{name:name,reason:reason,exitCode:exitCode}}'
  done
```

## 5. Log container (nguyên nhân crash thường nằm ở đây)

```bash
aws logs tail "/ecs/$PROJECT" --since 30m --follow
```

Ctrl+C để thoát follow.

## 6. Target group / health check của ALB (lý do phổ biến gây ECS Circuit Breaker)

```bash
TG_ARN="$(aws ecs describe-services --cluster "$CLUSTER" --services "$SERVICE" \
  --query 'services[0].loadBalancers[0].targetGroupArn' --output text)"
aws elbv2 describe-target-health --target-group-arn "$TG_ARN" \
  --query 'TargetHealthDescriptions[].{Target:Target.Id,State:TargetHealth.State,Reason:TargetHealth.Reason,Desc:TargetHealth.Description}'
```

## 7. Trạng thái RDS

```bash
DB_ID="$(aws cloudformation describe-stacks --stack-name "$PROJECT-data" \
  --query "Stacks[0].Outputs[?OutputKey=='DbInstanceId'].OutputValue" --output text)"
aws rds describe-db-instances --db-instance-identifier "$DB_ID" \
  --query 'DBInstances[0].{Status:DBInstanceStatus,Endpoint:Endpoint.Address}'
```

## 8. Chi phí đang phát sinh gần đây (ước lượng, dữ liệu có thể trễ ~24h)

```bash
aws ce get-cost-and-usage \
  --time-period Start=$(date -d '7 days ago' +%Y-%m-%d),End=$(date +%Y-%m-%d) \
  --granularity DAILY --metrics "UnblendedCost" \
  --query 'ResultsByTime[].{Date:TimePeriod.Start,Cost:Total.UnblendedCost.Amount}' --output table
```

---

Gợi ý thứ tự khi debug `up.sh`/`ECS Deployment Circuit Breaker`:
push-image.sh → up.sh → nếu lỗi lại, chạy mục **4** (task stopped reason) rồi
mục **5** (log) trước — lỗi này gần như luôn do container crash hoặc health
check endpoint sai, không phải do CloudFormation.

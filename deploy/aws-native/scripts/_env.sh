#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — cấu hình dùng chung cho mọi script (source, không chạy trực tiếp)
# ==============================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
AWS_DIR="$(cd "$HERE/.." && pwd)"
REPO_ROOT="$(cd "$AWS_DIR/../.." && pwd)"

if [ -f "$AWS_DIR/demo.env" ]; then
  set -a; . "$AWS_DIR/demo.env"; set +a
else
  echo "Thieu $AWS_DIR/demo.env" >&2
  echo "Chay: cp deploy/aws-native/demo.env.example deploy/aws-native/demo.env" >&2
  exit 1
fi

REGION="${REGION:-ap-southeast-1}"
PROJECT="${PROJECT:-booknet}"
STACK_FOUNDATION="${PROJECT}-foundation"
STACK_DATA="${PROJECT}-data"
STACK_SERVICE="${PROJECT}-service"
CF_DIR="$AWS_DIR/cloudformation"

export AWS_DEFAULT_REGION="$REGION"
export AWS_PAGER=""

# Lay mot output cua stack. Tra ve chuoi rong neu stack/output khong ton tai.
stack_output() {
  aws cloudformation describe-stacks --stack-name "$1" \
    --query "Stacks[0].Outputs[?OutputKey=='$2'].OutputValue" --output text 2>/dev/null \
    | sed 's/^None$//'
}

stack_exists() {
  aws cloudformation describe-stacks --stack-name "$1" >/dev/null 2>&1
}

# update-stack chi doi 1 tham so, giu nguyen cac tham so khac
# (aws cloudformation deploy se tra tham so thieu ve gia tri default - khong dung o day).
update_param() {
  local stack="$1" key="$2" value="$3"
  local params=()
  local keys
  keys="$(aws cloudformation describe-stacks --stack-name "$stack" \
          --query 'Stacks[0].Parameters[].ParameterKey' --output text)"
  for k in $keys; do
    if [ "$k" = "$key" ]; then
      params+=("ParameterKey=$k,ParameterValue=$value")
    else
      params+=("ParameterKey=$k,UsePreviousValue=true")
    fi
  done
  local out
  if out="$(aws cloudformation update-stack --stack-name "$stack" \
            --use-previous-template --capabilities CAPABILITY_NAMED_IAM \
            --parameters "${params[@]}" 2>&1)"; then
    echo "    dang cap nhat $stack ($key=$value)..."
    aws cloudformation wait stack-update-complete --stack-name "$stack"
  elif echo "$out" | grep -q "No updates are to be performed"; then
    echo "    $stack da o trang thai mong muon ($key=$value)"
  else
    echo "$out" >&2
    return 1
  fi
}

require_cmd() {
  command -v "$1" >/dev/null 2>&1 || { echo "Thieu lenh '$1' tren may." >&2; exit 1; }
}

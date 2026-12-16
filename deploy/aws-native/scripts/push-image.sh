#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — build và push image lên ECR
#
#   bash deploy/aws-native/scripts/push-image.sh            # app + seeder
#   bash deploy/aws-native/scripts/push-image.sh --app-only
#
# Cần Docker Desktop đang chạy trên máy bạn (AWS CloudShell không có Docker).
# Fargate chạy kiến trúc X86_64 nên build với --platform linux/amd64, kể cả khi
# máy bạn là ARM (Apple Silicon).
#
# Image được tag 2 lần: :latest (hoặc IMAGE_TAG) và :<git-sha> để truy vết được
# bản nào đang chạy khi demo.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws
require_cmd docker

APP_ONLY=0
[ "${1:-}" = "--app-only" ] && APP_ONLY=1

REPO_URI="$(stack_output "$STACK_FOUNDATION" RepositoryUri)"
[ -n "$REPO_URI" ] || { echo "Chua co stack $STACK_FOUNDATION. Chay provision.sh truoc." >&2; exit 1; }
REGISTRY="${REPO_URI%%/*}"
GIT_SHA="$(git -C "$REPO_ROOT" rev-parse --short HEAD 2>/dev/null || echo nogit)"

echo ">>> Dang nhap ECR: $REGISTRY"
aws ecr get-login-password | docker login --username AWS --password-stdin "$REGISTRY"

echo ">>> Build image ung dung (linux/amd64) — lan dau mat 3-6 phut"
docker build --platform linux/amd64 \
  -f "$REPO_ROOT/Dockerfile" \
  -t "$REPO_URI:${IMAGE_TAG:-latest}" \
  -t "$REPO_URI:$GIT_SHA" \
  "$REPO_ROOT"

echo ">>> Push $REPO_URI:${IMAGE_TAG:-latest} va :$GIT_SHA"
docker push "$REPO_URI:${IMAGE_TAG:-latest}"
docker push "$REPO_URI:$GIT_SHA"

if [ "$APP_ONLY" = 0 ]; then
  echo ">>> Build image seeder (mysql client + file dump)"
  docker build --platform linux/amd64 \
    -f "$AWS_DIR/seeder/Dockerfile" \
    -t "$REPO_URI:${SEEDER_IMAGE_TAG:-seeder}" \
    "$REPO_ROOT"
  docker push "$REPO_URI:${SEEDER_IMAGE_TAG:-seeder}"
fi

echo ">>> Image trong ECR:"
aws ecr describe-images --repository-name "$(stack_output "$STACK_FOUNDATION" RepositoryName)" \
  --query 'sort_by(imageDetails,&imagePushedAt)[-5:].[imageTags[0],imagePushedAt,imageSizeInBytes]' \
  --output table
echo ">>> Xong. Git SHA cua ban nay: $GIT_SHA"

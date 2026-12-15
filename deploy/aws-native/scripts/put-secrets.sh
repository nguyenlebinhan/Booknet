#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — đẩy secret từ .env ở gốc repo lên AWS Secrets Manager
#
#   bash deploy/aws-native/scripts/put-secrets.sh
#
# Secret của DB KHÔNG nằm ở đây: RDS tự sinh và tự xoay mật khẩu master trong
# một secret riêng, ECS đọc trực tiếp từ secret đó.
#
# Các khoá đọc từ .env (khoá rỗng -> giữ nguyên giá trị đang có trên AWS):
#   GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET GEMINI_API_KEY
#   PAYOS_CLIENT_ID PAYOS_API_KEY PAYOS_CHECKSUM_KEY
#   MAIL_USERNAME MAIL_PASSWORD BOOKNET_REMEMBER_ME_KEY (tự sinh nếu trống)
#
# Giá trị đi qua file tạm (chmod 600) chứ không qua tham số dòng lệnh.
# ==============================================================================
. "$(dirname "${BASH_SOURCE[0]}")/_env.sh"
require_cmd aws
PY=""
for cand in python3 python; do
  if command -v "$cand" >/dev/null 2>&1 && "$cand" --version >/dev/null 2>&1; then
    PY="$cand"; break
  fi
done
[ -n "$PY" ] || { echo "Thieu python tren may (hoac python3 chi la Windows Store alias, tat trong App execution aliases)." >&2; exit 1; }

ENV_FILE="${ENV_FILE:-$REPO_ROOT/.env}"
[ -f "$ENV_FILE" ] || { echo "Khong thay $ENV_FILE (copy tu .env.example roi dien)" >&2; exit 1; }

SECRET_ID="$(stack_output "$STACK_FOUNDATION" AppSecretsArn)"
[ -n "$SECRET_ID" ] || { echo "Chua co stack $STACK_FOUNDATION. Chay provision.sh truoc." >&2; exit 1; }

TMP_CUR="$(mktemp)"; TMP_NEW="$(mktemp)"
chmod 600 "$TMP_CUR" "$TMP_NEW"
trap 'rm -f "$TMP_CUR" "$TMP_NEW"' EXIT

aws secretsmanager get-secret-value --secret-id "$SECRET_ID" \
  --query SecretString --output text > "$TMP_CUR"

"$PY" - "$TMP_CUR" "$ENV_FILE" "$TMP_NEW" <<'PY'
import json, re, secrets, sys

cur_path, env_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
KEYS = ["GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET", "GEMINI_API_KEY",
        "PAYOS_CLIENT_ID", "PAYOS_API_KEY", "PAYOS_CHECKSUM_KEY",
        "MAIL_USERNAME", "MAIL_PASSWORD", "BOOKNET_REMEMBER_ME_KEY"]

with open(cur_path, encoding="utf-8") as fh:
    data = json.load(fh)

env = {}
with open(env_path, encoding="utf-8") as fh:
    for line in fh:
        m = re.match(r"\s*([A-Za-z0-9_]+)\s*=\s*(.*)$", line)
        if m:
            env[m.group(1)] = m.group(2).strip().strip('"').strip("'")

changed = []
for k in KEYS:
    v = env.get(k, "")
    if v and data.get(k) != v:
        data[k] = v
        changed.append(k)

if data.get("BOOKNET_REMEMBER_ME_KEY", "") in ("", "replace-me"):
    data["BOOKNET_REMEMBER_ME_KEY"] = secrets.token_hex(32)
    changed.append("BOOKNET_REMEMBER_ME_KEY (tu sinh)")

with open(out_path, "w", encoding="utf-8") as fh:
    json.dump(data, fh, ensure_ascii=False)

missing = [k for k in ("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET")
           if data.get(k, "") in ("", "replace-me")]
print("Da doi: " + (", ".join(changed) if changed else "khong co gi"))
if missing:
    print("CANH BAO: " + ", ".join(missing) +
          " chua co gia tri thuc -> container se KHONG khoi dong duoc.")
PY

TMP_NEW_URI="$TMP_NEW"
command -v cygpath >/dev/null 2>&1 && TMP_NEW_URI="$(cygpath -m "$TMP_NEW")"

aws secretsmanager put-secret-value --secret-id "$SECRET_ID" \
  --secret-string "file://$TMP_NEW_URI" --query VersionId --output text >/dev/null

echo ">>> Da cap nhat $SECRET_ID"
echo ">>> ECS chi doc secret LUC KHOI DONG task: doi secret roi phai chay lai"
echo "    up.sh, hoac: aws ecs update-service --cluster ${PROJECT}-cluster \\"
echo "                 --service ${PROJECT}-service --force-new-deployment"

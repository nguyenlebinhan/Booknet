#!/usr/bin/env bash
# ==============================================================================
# BOOKNET — nạp database/booknet_db.sql + migrations vào RDS
#
# Biến môi trường (task definition "booknet-seeder" đã truyền sẵn):
#   DB_HOST DB_PORT DB_NAME        <- từ output của stack 20-data
#   DB_USER DB_PASS                <- từ secret do RDS quản lý
#   FORCE=1                        <- nạp lại dù DB đã có dữ liệu (GHI ĐÈ)
#
# File dump có 'CREATE DATABASE IF NOT EXISTS' + 'USE booknet_db' + 'DROP TABLE
# IF EXISTS' nên nạp lại là reset sạch schema và dữ liệu.
# ==============================================================================
set -euo pipefail

: "${DB_HOST:?thieu DB_HOST}"
: "${DB_USER:?thieu DB_USER}"
: "${DB_PASS:?thieu DB_PASS}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-booknet_db}"
FORCE="${FORCE:-0}"

# MYSQL_PWD: không để mật khẩu lộ trong danh sách tiến trình.
export MYSQL_PWD="$DB_PASS"
MYSQL=(mysql --host "$DB_HOST" --port "$DB_PORT" --user "$DB_USER" --default-character-set=utf8mb4)

echo ">>> Cho RDS $DB_HOST:$DB_PORT san sang"
for i in $(seq 1 60); do
  if mysqladmin --host "$DB_HOST" --port "$DB_PORT" --user "$DB_USER" --silent ping >/dev/null 2>&1; then
    echo "    RDS da tra loi sau ${i} lan thu"
    break
  fi
  [ "$i" -eq 60 ] && { echo "RDS khong phan hoi sau 5 phut" >&2; exit 1; }
  sleep 5
done

ROWS="$("${MYSQL[@]}" -N -B -e \
  "SELECT IFNULL((SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema='$DB_NAME'),0);" 2>/dev/null || echo 0)"
echo ">>> Database '$DB_NAME' dang co $ROWS bang"

if [ "$ROWS" -gt 0 ] && [ "$FORCE" != "1" ]; then
  echo ">>> Da co du lieu -> BO QUA de khong ghi de."
  echo "    Muon nap lai: chay seed-db.sh --force"
  exit 0
fi

echo ">>> Nap /seed/booknet_db.sql"
"${MYSQL[@]}" < /seed/booknet_db.sql

shopt -s nullglob
for f in /seed/migrations/*.sql; do
  echo ">>> Nap migration $(basename "$f")"
  "${MYSQL[@]}" --database "$DB_NAME" < "$f"
done

echo ">>> Ket qua:"
"${MYSQL[@]}" --database "$DB_NAME" -e \
  "SELECT table_name, table_rows FROM information_schema.tables
   WHERE table_schema='$DB_NAME' ORDER BY table_rows DESC LIMIT 10;"
echo ">>> Seed xong."

# ==============================================================================
# BOOKNET — image nạp dữ liệu mẫu vào RDS
#
# Chạy một lần như một Fargate task (xem scripts/seed-db.sh) ở trong VPC, nên
# RDS không cần public, không cần bastion, không cần mở IP của bạn.
#
# Build từ GỐC REPO (cần thư mục database/):
#   docker build -f deploy/aws-native/seeder/Dockerfile -t <repo>:seeder .
# ==============================================================================
FROM mysql:8.4

# mysql:8.4 đã có sẵn client mysql/mysqladmin. Không chạy mysqld ở đây.
COPY database/booknet_db.sql /seed/booknet_db.sql
COPY database/migrations/ /seed/migrations/
COPY database/booknet-seed-production.sql /seed/booknet-seed-production.sql
COPY deploy/aws-native/seeder/seed.sh /usr/local/bin/seed.sh

RUN chmod +x /usr/local/bin/seed.sh

ENTRYPOINT ["/usr/local/bin/seed.sh"]

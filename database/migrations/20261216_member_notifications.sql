-- Extend member in-app notifications for borrowing and fine events.
-- Safe to rerun if Hibernate has already added either relationship column.
ALTER TABLE notifications MODIFY COLUMN type varchar(40) NOT NULL;

SET @borrow_request_column_sql = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'notifications'
              AND column_name = 'borrow_request_id'),
    'SELECT 1',
    'ALTER TABLE notifications ADD COLUMN borrow_request_id bigint DEFAULT NULL'
);
PREPARE borrow_request_column_stmt FROM @borrow_request_column_sql;
EXECUTE borrow_request_column_stmt;
DEALLOCATE PREPARE borrow_request_column_stmt;

SET @fine_column_sql = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'notifications'
              AND column_name = 'fine_id'),
    'SELECT 1',
    'ALTER TABLE notifications ADD COLUMN fine_id bigint DEFAULT NULL'
);
PREPARE fine_column_stmt FROM @fine_column_sql;
EXECUTE fine_column_stmt;
DEALLOCATE PREPARE fine_column_stmt;

SET @borrow_request_fk_sql = IF(
    EXISTS (SELECT 1 FROM information_schema.table_constraints
            WHERE constraint_schema = DATABASE() AND table_name = 'notifications'
              AND constraint_name = 'FK_notifications_borrow_request'),
    'SELECT 1',
    'ALTER TABLE notifications ADD CONSTRAINT FK_notifications_borrow_request '
        'FOREIGN KEY (borrow_request_id) REFERENCES borrow_requests (id)'
);
PREPARE borrow_request_fk_stmt FROM @borrow_request_fk_sql;
EXECUTE borrow_request_fk_stmt;
DEALLOCATE PREPARE borrow_request_fk_stmt;

SET @fine_fk_sql = IF(
    EXISTS (SELECT 1 FROM information_schema.table_constraints
            WHERE constraint_schema = DATABASE() AND table_name = 'notifications'
              AND constraint_name = 'FK_notifications_fine'),
    'SELECT 1',
    'ALTER TABLE notifications ADD CONSTRAINT FK_notifications_fine '
        'FOREIGN KEY (fine_id) REFERENCES fines (id)'
);
PREPARE fine_fk_stmt FROM @fine_fk_sql;
EXECUTE fine_fk_stmt;
DEALLOCATE PREPARE fine_fk_stmt;

-- Kiem duyet danh gia + binh luan bang AI (Claude Haiku): nhat ky moi lan kiem + cot ai_flag danh dau noi dung AI giu lai cho duyet.
-- Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy ban moi. Chay lai nhieu lan van an toan.
-- MySQL 8.0 khong ho tro "ADD COLUMN IF NOT EXISTS" -> dung thu tuc tam kiem tra information_schema.

CREATE TABLE IF NOT EXISTS ai_moderation_logs (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    source        VARCHAR(10)   NOT NULL,
    content       VARCHAR(1000) NOT NULL,
    status        VARCHAR(10)   NOT NULL,
    decision      VARCHAR(10)   NULL,
    category      VARCHAR(20)   NULL,
    confidence    DOUBLE        NULL,
    reason        VARCHAR(200)  NULL,
    terms         VARCHAR(300)  NULL,
    input_tokens  BIGINT        NULL,
    output_tokens BIGINT        NULL,
    cost_micro    BIGINT        NULL,
    created_at    DATETIME(6)   NOT NULL,
    INDEX idx_ai_moderation_created (created_at)
);

DELIMITER //
DROP PROCEDURE IF EXISTS hb_add_column //
CREATE PROCEDURE hb_add_column(IN tbl VARCHAR(64), IN col VARCHAR(64), IN definition VARCHAR(255))
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col) THEN
        SET @ddl = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN `', col, '` ', definition);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //
DELIMITER ;

CALL hb_add_column('reviews', 'ai_flag', 'VARCHAR(200) NULL');
CALL hb_add_column('review_comments', 'ai_flag', 'VARCHAR(200) NULL');

DROP PROCEDURE hb_add_column;

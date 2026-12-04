-- Kiem phong bang anh: AI cham dat thi tu duyet (phong sach ngay) + gan bo anh vao luot don de xem lich su don kem anh.
-- Chay SAU 2026-12-04_kiem-phong-bang-anh.sql. Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy. Chay lai nhieu lan van an toan.
-- MySQL 8.0 khong ho tro "ADD COLUMN IF NOT EXISTS" -> dung thu tuc tam kiem tra information_schema.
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

CALL hb_add_column('pricing_settings', 'housekeeping_ai_auto_pass', 'BIT(1) NULL');
CALL hb_add_column('pricing_settings', 'housekeeping_ai_min_score', 'INT NULL');
CALL hb_add_column('room_photo_checks', 'housekeeping_log_id', 'BIGINT NULL');
CALL hb_add_column('room_photo_checks', 'auto_passed', 'BIT(1) NULL');

DROP PROCEDURE hb_add_column;

-- Kiem phong bang anh: AI khoanh vung cho loi tren anh cho tung viec can lam lai (moi dong "fix|photo|x|y|w|h", toa do 0-1000).
-- Chay SAU 2026-12-04_ai-tu-duyet-lich-su-don.sql. Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy. Chay lai nhieu lan van an toan.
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

CALL hb_add_column('room_photo_checks', 'spots', 'VARCHAR(1000) NULL');

DROP PROCEDURE hb_add_column;

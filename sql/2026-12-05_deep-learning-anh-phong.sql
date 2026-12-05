-- Kiem phong bang anh + deep learning: ket qua mo hinh YOLO (vat the nhan dien duoc + luat diem moc) cho moi luot chup.
-- Dinh dang moi dong xem com.hotel.service.vision.VisionReport. Chay SAU 2026-12-05_khoanh-vung-loi-anh.sql.
-- Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy. Chay lai nhieu lan van an toan.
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

CALL hb_add_column('room_photo_checks', 'vision', 'VARCHAR(3000) NULL');

DROP PROCEDURE hb_add_column;

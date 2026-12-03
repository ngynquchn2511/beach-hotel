-- Han diem thuong (04/12/2026): diem het han sau N ngay khong tich / dung diem.
-- Cot moi tren pricing_settings (Hibernate ddl-auto=update tu tao o dev; prod chay tay):
ALTER TABLE pricing_settings ADD COLUMN IF NOT EXISTS points_expiry_days INT NULL;
-- Loai giao dich moi EXPIRE (chi can neu cot type la ENUM do Hibernate tao):
ALTER TABLE point_transactions MODIFY COLUMN type ENUM('EARN','REDEEM','REFUND','REVIEW','REVOKE','EXPIRE') NOT NULL;

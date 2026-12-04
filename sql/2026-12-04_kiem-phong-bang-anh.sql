-- Kiem phong bang anh + AI: moi lan buong phong chup anh phong vua don, ket qua AI cham + quyet dinh cua nguoi kiem.
-- Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy ban moi. Chay lai nhieu lan van an toan.

CREATE TABLE IF NOT EXISTS room_photo_checks (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    room_id       BIGINT        NOT NULL,
    cleaner_name  VARCHAR(100)  NULL,
    photos        VARCHAR(1000) NULL,
    verdict       VARCHAR(10)   NOT NULL,
    score         INT           NULL,
    summary       VARCHAR(300)  NULL,
    items         VARCHAR(2000) NULL,
    fixes         VARCHAR(1000) NULL,
    photo_quality VARCHAR(12)   NULL,
    sent_anyway   BIT(1)        NULL,
    decision      VARCHAR(10)   NULL,
    decided_by    VARCHAR(100)  NULL,
    input_tokens  BIGINT        NULL,
    output_tokens BIGINT        NULL,
    cost_micro    BIGINT        NULL,
    created_at    DATETIME(6)   NOT NULL,
    INDEX idx_room_photo_checks_room (room_id, created_at),
    INDEX idx_room_photo_checks_created (created_at),
    CONSTRAINT fk_room_photo_checks_room FOREIGN KEY (room_id) REFERENCES rooms (id)
);

-- Tu cam do quan tri tu them o trang /admin/banned-words (cong them vao danh sach co san resources/spam/bad-words.txt).
-- kind: BLOCK = chan them, ALLOW = bo chan 1 tu co san. Bo loc ap cho danh gia + binh luan danh gia.
-- Moi truong chay that (DDL_AUTO=validate) phai chay TRUOC khi deploy ban moi. Chay lai nhieu lan van an toan.

CREATE TABLE IF NOT EXISTS banned_words (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    word            VARCHAR(100) NOT NULL,
    kind            VARCHAR(10)  NOT NULL,
    also_unaccented BIT(1)       NOT NULL,
    note            VARCHAR(200) NULL,
    created_by      VARCHAR(100) NULL,
    created_at      DATETIME(6)  NOT NULL,
    CONSTRAINT uk_banned_words UNIQUE (word, kind)
);

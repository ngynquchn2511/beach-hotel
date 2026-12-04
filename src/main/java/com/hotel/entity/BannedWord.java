package com.hotel.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Tu cam do quan tri tu them (trang /admin/banned-words), cong them vao danh sach co san resources/spam/bad-words.txt.
// BLOCK = chan them tu nay; ALLOW = bo chan 1 tu co san trong file (khi thay chan nham)
@Entity
@Table(name = "banned_words", uniqueConstraints = @UniqueConstraint(name = "uk_banned_words", columnNames = {"word", "kind"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BannedWord {

    public enum Kind { BLOCK, ALLOW }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Chu thuong, chuan NFC, cac tu cach nhau 1 dau cach
    @Column(nullable = false, length = 100)
    private String word;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    // Tu co dau: chan ca khi khach viet khong dau (co the trung tu thuong - trang quan tri canh bao truoc)
    @Column(name = "also_unaccented", nullable = false)
    private boolean alsoUnaccented;

    @Column(length = 200)
    private String note;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    // Tu co dau (so dung chu co dau); khong dau thi so sau khi bo dau
    public boolean isAccented() {
        return word != null && (word.indexOf('đ') >= 0
                || !java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").equals(word));
    }
}

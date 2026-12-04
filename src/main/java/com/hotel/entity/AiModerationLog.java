package com.hotel.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Nhat ky kiem duyet bang AI: moi noi dung da gui Claude (danh gia, binh luan, quet lai, thu tren trang quan tri),
// ket qua, so token + chi phi uoc tinh. Dung de: dem tran goi / ngay, hien tren trang /admin/ai-moderation,
// goi y tu cam moi tu cac tu AI bat duoc
@Entity
@Table(name = "ai_moderation_logs", indexes = @Index(name = "idx_ai_moderation_created", columnList = "created_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiModerationLog {

    // REVIEW, COMMENT (luc khach gui), SCAN (quet lai noi dung da dang), TEST (quan tri thu)
    public enum Source { REVIEW, COMMENT, SCAN, TEST }

    // AI = co ket qua; ERROR = goi loi / qua thoi gian (cho qua theo bo loc luat)
    public enum Status { AI, ERROR }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Source source;

    @Column(name = "content", nullable = false, length = 1000)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    // ALLOW / HOLD / BLOCK (null khi ERROR)
    @Column(length = 10)
    private String decision;

    @Column(length = 20)
    private String category;

    private Double confidence;

    @Column(length = 200)
    private String reason;

    // Cac tu vi pham AI chi ra, ngan cach bang " | "
    @Column(length = 300)
    private String terms;

    @Column(name = "input_tokens")
    private Long inputTokens;

    @Column(name = "output_tokens")
    private Long outputTokens;

    // Chi phi uoc tinh, phan trieu USD
    @Column(name = "cost_micro")
    private Long costMicro;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}

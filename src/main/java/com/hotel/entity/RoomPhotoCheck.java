package com.hotel.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

// 1 luot nhan vien buong phong chup anh phong vua don + ket qua AI cham (va quyet dinh cua nguoi kiem sau do).
// Dung de: nguoi kiem xem anh + goi y cua AI truoc khi bam Dat / Chua dat; do do dong thuan AI - nguoi kiem
@Entity
@Table(name = "room_photo_checks", indexes = {
        @Index(name = "idx_room_photo_checks_room", columnList = "room_id, created_at"),
        @Index(name = "idx_room_photo_checks_created", columnList = "created_at")})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoomPhotoCheck {

    // PASS dat, ISSUES co loi, UNSURE anh chua du, PRIVACY anh co nguoi / giay to (da xoa anh), NOT_RUN AI tat / loi
    public enum Verdict { PASS, ISSUES, UNSURE, PRIVACY, NOT_RUN }

    // Nguoi kiem quyet sau khi xem anh: dat / chua dat (de do muc dong thuan voi AI)
    public enum Decision { PASSED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(name = "cleaner_name", length = 100)
    private String cleanerName;

    // Duong dan anh ngan cach "|" (toi da 4 anh)
    @Column(name = "photos", length = 1000)
    private String photos;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Verdict verdict;

    private Integer score;

    @Column(length = 300)
    private String summary;

    // Tung hang muc: moi dong "STATUS|Hang muc|Ghi chu"
    @Column(name = "items", length = 2000)
    private String items;

    // Viec can lam lai, moi viec 1 dong
    @Column(name = "fixes", length = 1000)
    private String fixes;

    @Column(name = "photo_quality", length = 12)
    private String photoQuality;

    // Nhan vien van bao don xong du AI bao loi
    @Column(name = "sent_anyway")
    private Boolean sentAnyway;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Decision decision;

    @Column(name = "decided_by", length = 100)
    private String decidedBy;

    // Luot don (housekeeping_logs) ma bo anh nay thuoc ve - de xem lich su don kem anh
    @Column(name = "housekeeping_log_id")
    private Long housekeepingLogId;

    // AI cham dat -> phong tu sach, khong qua nguoi kiem
    @Column(name = "auto_passed")
    private Boolean autoPassed;

    @Column(name = "input_tokens")
    private Long inputTokens;

    @Column(name = "output_tokens")
    private Long outputTokens;

    @Column(name = "cost_micro")
    private Long costMicro;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public List<String> photoList() {
        return photos == null || photos.isBlank() ? List.of() : Arrays.asList(photos.split("[|]"));
    }

    public List<String> fixList() {
        return fixes == null || fixes.isBlank() ? List.of() : Arrays.asList(fixes.split("\n"));
    }

    // Hang muc de hien: status, area, note
    public List<String[]> itemList() {
        if (items == null || items.isBlank()) {
            return List.of();
        }
        return Arrays.stream(items.split("\n")).map(l -> {
            String[] p = l.split("[|]", 3);
            return new String[]{p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : ""};
        }).toList();
    }

    // So hang muc theo trang thai (OK / ISSUE / NOT_VISIBLE) - cho thanh tong hop tren the AI
    public long itemCount(String status) {
        return itemList().stream().filter(i -> status.equals(i[0])).count();
    }

    // Chat luong anh AI danh gia, viet tieng Viet (null neu anh ro)
    public String photoQualityLabel() {
        if (photoQuality == null || "OK".equals(photoQuality)) {
            return null;
        }
        return switch (photoQuality) {
            case "TOO_DARK" -> "Ảnh tối";
            case "BLURRY" -> "Ảnh mờ";
            case "NOT_A_ROOM" -> "Không phải ảnh phòng";
            case "PARTIAL" -> "Thiếu góc quan trọng";
            default -> photoQuality;
        };
    }

    public boolean hasIssues() {
        return verdict == Verdict.ISSUES || verdict == Verdict.PRIVACY;
    }

    public boolean isAutoPassed() {
        return Boolean.TRUE.equals(autoPassed);
    }

    public boolean isSentAnyway() {
        return Boolean.TRUE.equals(sentAnyway);
    }
}

package com.hotel.service.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

// Ket qua AI cham anh phong vua don (structured output, schema sinh tu record nay)
public record AiRoomInspection(
        @JsonPropertyDescription("PASS (đạt chuẩn đón khách), ISSUES (có lỗi cần sửa) hoặc UNSURE (ảnh không đủ để kết luận)")
        String verdict,
        @JsonPropertyDescription("Điểm sạch sẽ / ngăn nắp 0-100 dựa trên những gì thấy trong ảnh")
        Integer score,
        @JsonPropertyDescription("1 câu nhận xét chung, tối đa 20 từ, tiếng Việt")
        String summary,
        @JsonPropertyDescription("Kết quả từng hạng mục trong danh sách kiểm, theo đúng thứ tự danh sách")
        List<Item> items,
        @JsonPropertyDescription("Việc cần làm lại, mỗi việc 1 câu mệnh lệnh ngắn tối đa 12 từ, nêu ảnh số mấy (rỗng nếu PASS)")
        List<String> fixes,
        @JsonPropertyDescription("OK, TOO_DARK (tối), BLURRY (mờ), NOT_A_ROOM (không phải ảnh phòng), PARTIAL (thiếu góc quan trọng)")
        String photoQuality,
        @JsonPropertyDescription("true nếu ảnh có người, mặt người, giấy tờ tùy thân / thẻ / hóa đơn có thông tin cá nhân")
        Boolean privacyConcern,
        @JsonPropertyDescription("Khoanh vùng lỗi: mỗi việc trong fixes 1 vùng (rỗng nếu PASS hoặc không chỉ ra được chỗ lỗi)")
        List<Spot> spots) {

    // Ban cu khong co khoanh vung
    public AiRoomInspection(String verdict, Integer score, String summary, List<Item> items, List<String> fixes,
                            String photoQuality, Boolean privacyConcern) {
        this(verdict, score, summary, items, fixes, photoQuality, privacyConcern, null);
    }

    // Vung loi tren 1 anh, toa do thang 0-1000 tinh tu goc tren trai anh
    public record Spot(
            @JsonPropertyDescription("Số thứ tự việc trong fixes mà vùng này minh họa (1 = việc đầu tiên)") Integer fix,
            @JsonPropertyDescription("Số ảnh chứa lỗi (1 = ảnh đầu tiên)") Integer photo,
            @JsonPropertyDescription("Mép trái vùng lỗi, 0-1000 theo chiều ngang ảnh") Integer x,
            @JsonPropertyDescription("Mép trên vùng lỗi, 0-1000 theo chiều dọc ảnh") Integer y,
            @JsonPropertyDescription("Chiều rộng vùng lỗi, 0-1000") Integer w,
            @JsonPropertyDescription("Chiều cao vùng lỗi, 0-1000") Integer h) {
    }

    public record Item(
            @JsonPropertyDescription("Tên hạng mục, chép đúng từ danh sách kiểm") String area,
            @JsonPropertyDescription("OK, ISSUE hoặc NOT_VISIBLE (không thấy trong ảnh)") String status,
            @JsonPropertyDescription("Ghi chú ngắn tối đa 12 từ, nêu ảnh số mấy nếu có lỗi") String note) {
    }
}

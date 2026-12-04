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
        Boolean privacyConcern) {

    public record Item(
            @JsonPropertyDescription("Tên hạng mục, chép đúng từ danh sách kiểm") String area,
            @JsonPropertyDescription("OK, ISSUE hoặc NOT_VISIBLE (không thấy trong ảnh)") String status,
            @JsonPropertyDescription("Ghi chú ngắn tối đa 12 từ, nêu ảnh số mấy nếu có lỗi") String note) {
    }
}

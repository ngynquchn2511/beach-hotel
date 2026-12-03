package com.hotel.service.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

// Cau tra loi hoi dap cua quan tri - structured output: AI buoc phai tra ve o chi so + bieu do, chu chi con vai y ngan.
// Luu / hien bang toText(): khoi ```kpi, ```chart (static/js/ai-answer.js ve) + gach dau dong
public record AiAnswer(
        @JsonPropertyDescription("2-4 ô chỉ số trả lời thẳng câu hỏi (con số chính trước)")
        List<AiAnalysis.Kpi> kpis,
        @JsonPropertyDescription("1-2 biểu đồ minh họa trực tiếp cho câu hỏi. Số lấy đúng từ SỐ LIỆU (hoặc tính từ đó), "
                + "tiền đổi sang triệu đồng, làm tròn 1 chữ số thập phân. Chỉ bỏ trống khi câu hỏi không có gì để vẽ")
        List<AiAnalysis.Chart> charts,
        @JsonPropertyDescription("Tối đa 3 ý, mỗi ý dưới 20 từ: nhận định chính và việc nên làm. Không lặp lại số đã có ở ô chỉ số / biểu đồ, "
                + "không viết phần tính toán")
        List<String> points,
        @JsonPropertyDescription("Chỉ khi dữ liệu không đủ: 1 câu dưới 20 từ nói cần thêm gì; đủ dữ liệu thì để chuỗi rỗng")
        String note) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // Gateway khong ho tro structured output (gateway gia trong test): ca cau tra loi la chu
    public static AiAnswer ofText(String text) {
        return new AiAnswer(List.of(), List.of(), List.of(), text);
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        if (kpis != null && !kpis.isEmpty()) {
            sb.append("```kpi\n").append(json(kpis.size() > 4 ? kpis.subList(0, 4) : kpis)).append("\n```\n\n");
        }
        if (charts != null) {
            charts.stream().limit(2).forEach(c -> sb.append("```chart\n").append(json(c)).append("\n```\n\n"));
        }
        if (points != null) {
            points.stream().filter(p -> p != null && !p.isBlank()).limit(3).forEach(p -> sb.append("- ").append(p.trim()).append('\n'));
        }
        if (note != null && !note.isBlank()) {
            if (!sb.isEmpty() && sb.charAt(sb.length() - 1) == '\n' && points != null && !points.isEmpty()) {
                sb.append('\n');
            }
            sb.append(note.trim());
        }
        return sb.toString().trim();
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

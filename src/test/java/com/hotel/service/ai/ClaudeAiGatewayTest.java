package com.hotel.service.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// Mac dinh dung Haiku 5.5 (re nhat) va khong gui tham so fallbacks (Haiku khong co fallback phia server)
class ClaudeAiGatewayTest {

    @Test
    void serverFallbackOnlyForSupportedModels() {
        assertThat(ClaudeAiGateway.supportsServerFallback("claude-haiku-5-5")).isFalse();
        assertThat(ClaudeAiGateway.supportsServerFallback("claude-opus-5-5")).isTrue();
        assertThat(ClaudeAiGateway.supportsServerFallback("claude-sonnet-5-5")).isTrue();
        assertThat(ClaudeAiGateway.supportsServerFallback("claude-fable-5-1")).isTrue();

        // Moi lan goi AI deu dung Haiku 5.5 (khoa cung, khong doi qua cau hinh)
        ClaudeAiGateway gateway = new ClaudeAiGateway("", true);
        assertThat(gateway.model()).isEqualTo("claude-haiku-5-5");
        assertThat(new ClaudeAiGateway("k", true).model()).isEqualTo(ClaudeAiGateway.MODEL);
        assertThat(gateway.fallbacksEnabled()).isFalse();
        assertThat(gateway.isEnabled()).isFalse();
    }

    // Hoi dap quan tri: o chi so + bieu do thanh khoi ```kpi / ```chart cho trang ve, chu chi con gach dau dong ngan
    @Test
    void visualAnswerRendersKpiAndChartBlocks() {
        AiAnswer a = new AiAnswer(
                java.util.List.of(new AiAnalysis.Kpi("Lãi", "12,5 tr", "+3 tr", "good")),
                java.util.List.of(new AiAnalysis.Chart("bar", "Doanh thu (triệu đồng)", "tr", java.util.List.of("T10", "T11"),
                        java.util.List.of(new AiAnalysis.Series("Doanh thu", java.util.List.of(600.5, 640.0))))),
                java.util.List.of("Công suất thấp", "Chạy khuyến mãi ngày thường", "a", "bỏ ý thứ 4"), "");
        String t = a.toText();
        assertThat(t).startsWith("```kpi\n[{\"label\":\"Lãi\"").contains("```chart\n{\"type\":\"bar\"")
                .contains("- Công suất thấp\n- Chạy khuyến mãi ngày thường\n- a").doesNotContain("bỏ ý thứ 4");
        assertThat(AiAnswer.ofText("Chỉ có chữ").toText()).isEqualTo("Chỉ có chữ");
    }

    @Test
    void pricingPerModel() {
        assertThat(AiAdvisorService.pricePerMTok("claude-haiku-5-5")).containsExactly(0.10, 0.50);
        assertThat(AiAdvisorService.pricePerMTok("claude-opus-5-5")).containsExactly(4.0, 20.0);
    }
}

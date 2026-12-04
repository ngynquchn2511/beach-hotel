package com.hotel.service.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.ThinkingConfigDisabled;
import com.anthropic.helpers.MessageAccumulator;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.hotel.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

// Goi Claude qua Java SDK chinh thuc. Bat khi co ANTHROPIC_API_KEY (app.ai.api-key); khong co -> isEnabled() = false
@Component
public class ClaudeAiGateway implements AiGateway {

    private static final Logger log = LoggerFactory.getLogger(ClaudeAiGateway.class);
    // Tu chuyen sang mo hinh du phong neu bi bo loc an toan tu choi (server-side fallback, che do "default")
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final String apiKey;
    private final String model;
    private final boolean enabledFlag;
    private volatile AnthropicClient client;

    // Server-side fallback khi bi bo loc an toan tu choi: "auto" = chi gui voi model co ho tro (Opus 5.x, Fable, Sonnet 5.5);
    // Haiku 5.5 (model mac dinh, re nhat) KHONG co fallback phia server - gui tham so nay se loi. "true" / "false" de ep
    @Value("${app.ai.fallbacks:auto}")
    private String fallbacksMode = "auto";

    // Moi lan goi AI (phan tich, hoi dap quan tri, tro ly Song cua khach) deu dung Haiku 5.5 - chu du an chon, khong doi qua cau hinh
    public static final String MODEL = "claude-haiku-5-5";

    public ClaudeAiGateway(@Value("${app.ai.api-key:}") String apiKey, @Value("${app.ai.enabled:true}") boolean enabledFlag) {
        this.apiKey = apiKey;
        this.model = MODEL;
        this.enabledFlag = enabledFlag;
    }

    @Override
    public boolean isEnabled() {
        return enabledFlag && apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String model() {
        return model;
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofMinutes(5)).build();
                }
            }
        }
        return client;
    }

    // System prompt de cache (cung 1 thang hoi nhieu cau thi dung lai phan so lieu)
    private static List<TextBlockParam> system(String text) {
        return List.of(TextBlockParam.builder().text(text).cacheControl(CacheControlEphemeral.builder().build()).build());
    }

    @Override
    public Result<AiAnalysis> analyze(String systemPrompt, String userContent) {
        requireEnabled();
        StructuredMessageCreateParams.Builder<AiAnalysis> builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .systemOfTextBlockParams(system(systemPrompt))
                .addUserMessage(userContent)
                .outputConfig(AiAnalysis.class)
                .putAllAdditionalHeaders(fallbackHeaders())
                .putAllAdditionalBodyProperties(fallbackBody());
        // Bo buoc suy nghi truoc khi tra loi (model cho phep) - so lieu da tong hop san, viet thang ra nhanh hon nhieu
        if (canDisableThinking(model)) {
            builder.thinking(ThinkingConfigDisabled.builder().build());
        }
        StructuredMessageCreateParams<AiAnalysis> params = builder.build();
        try {
            StructuredMessage<AiAnalysis> response = client().messages().create(params);
            checkStop(response.stopReason().orElse(null));
            AiAnalysis value = response.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).findFirst()
                    .orElseThrow(() -> new BusinessException("AI không trả về kết quả, vui lòng thử lại"));
            return new Result<>(value, response.usage().inputTokens(), response.usage().outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    // Hoi dap quan tri: structured output AiAnswer -> chac chan co o chi so + bieu do, chu chi vai y.
    // Khong tat thinking: Haiku tinh nham ngam (khong lot phan tinh toan ra cau tra loi nhu khi viet tu do)
    @Override
    public Result<AiAnswer> answerVisual(String systemPrompt, String userContent) {
        requireEnabled();
        StructuredMessageCreateParams<AiAnswer> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .systemOfTextBlockParams(system(systemPrompt))
                .addUserMessage(userContent)
                .outputConfig(AiAnswer.class)
                .putAllAdditionalHeaders(fallbackHeaders())
                .putAllAdditionalBodyProperties(fallbackBody())
                .build();
        try {
            StructuredMessage<AiAnswer> response = client().messages().create(params);
            checkStop(response.stopReason().orElse(null));
            AiAnswer value = response.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).findFirst()
                    .orElseThrow(() -> new BusinessException("AI không trả về kết quả, vui lòng thử lại"));
            return new Result<>(value, response.usage().inputTokens(), response.usage().outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    // Ket qua co cau truc ngan (kiem duyet noi dung...): tat thinking voi Haiku de tra loi trong ~1 giay
    @Override
    public <T> Result<T> structured(String systemPrompt, String userContent, Class<T> type, long maxTokens) {
        requireEnabled();
        StructuredMessageCreateParams.Builder<T> builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .systemOfTextBlockParams(system(systemPrompt))
                .addUserMessage(userContent)
                .outputConfig(type)
                .putAllAdditionalHeaders(fallbackHeaders())
                .putAllAdditionalBodyProperties(fallbackBody());
        if (canDisableThinking(model)) {
            builder.thinking(ThinkingConfigDisabled.builder().build());
        }
        try {
            StructuredMessage<T> response = client().messages().create(builder.build());
            checkStop(response.stopReason().orElse(null));
            T value = response.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).findFirst()
                    .orElseThrow(() -> new BusinessException("AI không trả về kết quả, vui lòng thử lại"));
            var usage = response.usage();
            long effectiveIn = usage.inputTokens() + Math.round(usage.cacheCreationInputTokens().orElse(0L) * 1.25)
                    + Math.round(usage.cacheReadInputTokens().orElse(0L) * 0.1);
            return new Result<>(value, effectiveIn, usage.outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    // Anh + chu -> ket qua co cau truc. Anh gui dang base64 truoc, chu sau (Claude doc anh tot hon khi anh dung truoc)
    @Override
    public <T> Result<T> structuredWithImages(String systemPrompt, String userContent, List<Image> images, Class<T> type,
                                              long maxTokens) {
        requireEnabled();
        List<ContentBlockParam> blocks = new java.util.ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            Image img = images.get(i);
            blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text("Ảnh " + (i + 1) + ":").build()));
            blocks.add(ContentBlockParam.ofImage(ImageBlockParam.builder().source(Base64ImageSource.builder()
                    .data(java.util.Base64.getEncoder().encodeToString(img.data()))
                    .mediaType(Base64ImageSource.MediaType.of(img.mediaType()))
                    .build()).build()));
        }
        blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(userContent).build()));
        StructuredMessageCreateParams.Builder<T> builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .systemOfTextBlockParams(system(systemPrompt))
                .addUserMessageOfBlockParams(blocks)
                .outputConfig(type)
                .putAllAdditionalHeaders(fallbackHeaders())
                .putAllAdditionalBodyProperties(fallbackBody());
        if (canDisableThinking(model)) {
            builder.thinking(ThinkingConfigDisabled.builder().build());
        }
        try {
            StructuredMessage<T> response = client().messages().create(builder.build());
            checkStop(response.stopReason().orElse(null));
            T value = response.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).findFirst()
                    .orElseThrow(() -> new BusinessException("AI không trả về kết quả, vui lòng thử lại"));
            var usage = response.usage();
            long effectiveIn = usage.inputTokens() + Math.round(usage.cacheCreationInputTokens().orElse(0L) * 1.25)
                    + Math.round(usage.cacheReadInputTokens().orElse(0L) * 0.1);
            return new Result<>(value, effectiveIn, usage.outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    @Override
    public Result<String> answer(String systemPrompt, String userContent) {
        requireEnabled();
        MessageCreateParams params = answerParams(systemPrompt, userContent);
        try {
            Message response = client().messages().create(params);
            checkStop(response.stopReason().orElse(null));
            StringBuilder sb = new StringBuilder();
            response.content().forEach(b -> b.text().ifPresent(t -> sb.append(t.text())));
            return new Result<>(sb.toString().trim(), response.usage().inputTokens(), response.usage().outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    // Tra loi tung doan chu ngay khi Claude viet ra (hien dan tren trang) - nguoi dung thay chu sau ~1 giay
    @Override
    public Result<String> streamAnswer(String systemPrompt, String userContent, Consumer<String> onText) {
        requireEnabled();
        MessageAccumulator acc = MessageAccumulator.create();
        StringBuilder sb = new StringBuilder();
        try (StreamResponse<RawMessageStreamEvent> stream = client().messages().createStreaming(answerParams(systemPrompt, userContent))) {
            stream.stream().map(acc::accumulate)
                    .flatMap(e -> e.contentBlockDelta().stream())
                    .flatMap(d -> d.delta().text().stream())
                    .forEach(t -> {
                        sb.append(t.text());
                        onText.accept(t.text());
                    });
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
        Message response = acc.message();
        checkStop(response.stopReason().orElse(null));
        return new Result<>(sb.toString().trim(), response.usage().inputTokens(), response.usage().outputTokens());
    }

    @Override
    public Result<String> chat(String systemPrompt, String userContent, long maxTokens) {
        requireEnabled();
        MessageCreateParams params = answerParams(systemPrompt, userContent, maxTokens);
        try {
            Message response = client().messages().create(params);
            StopReason stop = response.stopReason().orElse(null);
            // Cau tra loi ngan: bi cat o max_tokens thi van dung phan da viet (ChatAiService cat ve cau tron)
            if (!StopReason.MAX_TOKENS.equals(stop)) {
                checkStop(stop);
            }
            StringBuilder sb = new StringBuilder();
            response.content().forEach(b -> b.text().ifPresent(t -> sb.append(t.text())));
            // Du lieu resort trong system prompt duoc cache: input_tokens khong gom phan cache -> quy doi
            // ghi cache x1,25 va doc cache x0,1 ve token vao thuong de tinh dung tran chi phi
            var usage = response.usage();
            long cacheWrite = usage.cacheCreationInputTokens().orElse(0L);
            long cacheRead = usage.cacheReadInputTokens().orElse(0L);
            long effectiveIn = usage.inputTokens() + Math.round(cacheWrite * 1.25) + Math.round(cacheRead * 0.1);
            return new Result<>(sb.toString().trim(), effectiveIn, usage.outputTokens());
        } catch (AnthropicServiceException ex) {
            throw translate(ex);
        }
    }

    private MessageCreateParams answerParams(String systemPrompt, String userContent) {
        return answerParams(systemPrompt, userContent, 8000L);
    }

    private MessageCreateParams answerParams(String systemPrompt, String userContent, long maxTokens) {
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .systemOfTextBlockParams(system(systemPrompt))
                .addUserMessage(userContent)
                // Hoi dap ngan ve so lieu: muc no luc thap la du, tra loi nhanh hon
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                .putAllAdditionalHeaders(fallbackHeaders())
                .putAllAdditionalBodyProperties(fallbackBody());
        if (canDisableThinking(model)) {
            builder.thinking(ThinkingConfigDisabled.builder().build());
        }
        return builder.build();
    }

    // Haiku 5.x cho tat thinking (o muc effort <= high); Opus 5.5 / Sonnet 5.5 / Fable bao loi 400 neu tat -> chi ha effort
    static boolean canDisableThinking(String model) {
        return model != null && model.startsWith("claude-haiku-5");
    }

    boolean fallbacksEnabled() {
        return switch (fallbacksMode == null ? "auto" : fallbacksMode.trim().toLowerCase()) {
            case "true" -> true;
            case "false" -> false;
            default -> supportsServerFallback(model);
        };
    }

    static boolean supportsServerFallback(String model) {
        return model != null && (model.startsWith("claude-opus-5") || model.startsWith("claude-fable-5") || model.equals("claude-sonnet-5-5"));
    }

    private java.util.Map<String, Iterable<String>> fallbackHeaders() {
        return fallbacksEnabled() ? java.util.Map.of("anthropic-beta", List.of(FALLBACK_BETA)) : java.util.Map.of();
    }

    private java.util.Map<String, JsonValue> fallbackBody() {
        return fallbacksEnabled() ? java.util.Map.of("fallbacks", JsonValue.from("default")) : java.util.Map.of();
    }

    private void requireEnabled() {
        if (!isEnabled()) {
            throw new BusinessException("Chưa bật AI: cần đặt app.ai.api-key trong file secrets.properties (hoặc biến môi trường ANTHROPIC_API_KEY) rồi khởi động lại ứng dụng");
        }
    }

    private static void checkStop(StopReason stop) {
        if (stop == null) {
            return;
        }
        if (StopReason.REFUSAL.equals(stop)) {
            throw new BusinessException("AI từ chối yêu cầu này - hãy diễn đạt lại câu hỏi");
        }
        if (StopReason.MAX_TOKENS.equals(stop)) {
            throw new BusinessException("Câu trả lời của AI bị cắt do quá dài, vui lòng thu hẹp câu hỏi");
        }
    }

    private static BusinessException translate(AnthropicServiceException ex) {
        log.warn("Goi Claude that bai: status {} - {}", ex.statusCode(), ex.getMessage());
        if (ex instanceof RateLimitException) {
            return new BusinessException("AI đang quá tải giới hạn gọi, vui lòng thử lại sau ít phút");
        }
        if (ex instanceof UnauthorizedException) {
            return new BusinessException("Khóa ANTHROPIC_API_KEY không hợp lệ hoặc đã bị thu hồi");
        }
        String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
        if (msg.contains("credit balance")) {
            return new BusinessException("Tài khoản Anthropic đã hết credit - vào console.anthropic.com > Plans & Billing để nạp tiền rồi thử lại");
        }
        return new BusinessException("Gọi AI thất bại (mã " + ex.statusCode() + "), vui lòng thử lại sau");
    }
}

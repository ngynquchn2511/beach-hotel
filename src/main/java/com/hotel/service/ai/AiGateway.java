package com.hotel.service.ai;

// Cong goi mo hinh AI - tach interface de test khong goi API that
public interface AiGateway {

    boolean isEnabled();

    String model();

    // Phan tich co cau truc
    Result<AiAnalysis> analyze(String systemPrompt, String userContent);

    // Tra loi tu do (hoi dap ve so lieu)
    Result<String> answer(String systemPrompt, String userContent);

    // Hoi dap cua quan tri: o chi so + bieu do + vai y ngan (structured output).
    // Mac dinh (gateway gia trong test): ca cau tra loi tu do la chu
    default Result<AiAnswer> answerVisual(String systemPrompt, String userContent) {
        Result<String> r = answer(systemPrompt, userContent);
        return new Result<>(AiAnswer.ofText(r.value()), r.inputTokens(), r.outputTokens());
    }

    // Tra loi dang dong chay: goi onText voi tung doan chu. Mac dinh (gateway gia trong test): tra ca cau 1 lan
    default Result<String> streamAnswer(String systemPrompt, String userContent, java.util.function.Consumer<String> onText) {
        Result<String> r = answer(systemPrompt, userContent);
        onText.accept(r.value());
        return r;
    }

    // Tra loi ngan cho khach (tro ly Song): gioi han so token tra ve de khong vuot tran chi phi.
    // Mac dinh (gateway gia trong test) dung answer()
    default Result<String> chat(String systemPrompt, String userContent, long maxTokens) {
        return answer(systemPrompt, userContent);
    }

    // Ket qua co cau truc ngan theo 1 record bat ky (VD kiem duyet noi dung AiModeration), gioi han token tra ve.
    // Gateway gia trong test tu cai dat; mac dinh khong ho tro
    default <T> Result<T> structured(String systemPrompt, String userContent, Class<T> type, long maxTokens) {
        throw new UnsupportedOperationException("Gateway nay chua ho tro structured()");
    }

    // Nhu structured() nhung kem anh (AI nhin anh - VD cham anh phong da don). Mac dinh khong ho tro
    default <T> Result<T> structuredWithImages(String systemPrompt, String userContent, java.util.List<Image> images,
                                               Class<T> type, long maxTokens) {
        throw new UnsupportedOperationException("Gateway nay chua ho tro anh");
    }

    // 1 anh gui AI: mediaType image/jpeg | image/png | image/webp
    record Image(byte[] data, String mediaType) {
    }

    record Result<T>(T value, long inputTokens, long outputTokens) {
    }
}

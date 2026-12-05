package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.RoomPhotoCheckRepository;
import com.hotel.service.HousekeepingService;
import com.hotel.service.RoomPhotoCheckService;
import com.hotel.service.ai.AiAnalysis;
import com.hotel.service.ai.AiGateway;
import com.hotel.service.ai.AiRoomInspection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Kiem phong bang anh + AI: buong phong chup anh khi bao don xong -> AI cham; co loi thi chua chuyen "cho kiem" (tru "Van bao xong"),
// nguoi kiem thay anh + goi y AI, quyet dinh duoc ghi de do dong thuan; anh co nguoi bi xoa; AI tat van luu anh; anh duoc thu nho
class RoomPhotoCheckIT extends ItFixtures {

    @Autowired private RoomPhotoCheckService photoService;
    @Autowired private RoomPhotoCheckRepository checkRepository;
    @Autowired private HousekeepingService housekeepingService;
    @Autowired private com.hotel.repository.HousekeepingLogRepository logRepository;
    @Value("${app.upload.base-dir}") private String uploadDir;

    // AI gia: tra ket qua dat san, ghi lai noi dung + so anh nhan duoc
    static class FakeGateway implements AiGateway {
        AiRoomInspection next;
        final List<Integer> imageCounts = new ArrayList<>();
        final List<String> users = new ArrayList<>();
        final List<byte[]> lastImages = new ArrayList<>();

        public boolean isEnabled() { return true; }
        public String model() { return "claude-haiku-5-5"; }
        public Result<AiAnalysis> analyze(String s, String u) { throw new UnsupportedOperationException(); }
        public Result<String> answer(String s, String u) { throw new UnsupportedOperationException(); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> Result<T> structuredWithImages(String system, String user, List<Image> images, Class<T> type, long maxTokens) {
            imageCounts.add(images.size());
            users.add(user);
            lastImages.clear();
            images.forEach(i -> lastImages.add(i.data()));
            return new Result<>((T) next, 3000, 250);
        }
    }

    static AiRoomInspection pass() {
        return new AiRoomInspection("PASS", 94, "Phòng sạch, giường phẳng, phòng tắm khô ráo.",
                List.of(new AiRoomInspection.Item("Giường: ga phẳng, gối chăn ngay ngắn", "OK", ""),
                        new AiRoomInspection.Item("Thùng rác: đã đổ, có túi mới", "NOT_VISIBLE", "")),
                List.of(), "OK", false);
    }

    static AiRoomInspection issues() {
        return new AiRoomInspection("ISSUES", 62, "Phòng tắm còn khăn bẩn, thùng rác chưa đổ.",
                List.of(new AiRoomInspection.Item("Khăn tắm và đồ dùng: đủ, gấp gọn", "ISSUE", "Khăn vứt trên sàn, ảnh 2"),
                        new AiRoomInspection.Item("Thùng rác: đã đổ, có túi mới", "ISSUE", "Thùng rác đầy, ảnh 3")),
                List.of("Thay khăn tắm mới, gấp gọn trên giá (ảnh 2)", "Đổ thùng rác, lồng túi mới (ảnh 3)"), "OK", false,
                List.of(new AiRoomInspection.Spot(1, 2, 120, 560, 300, 250), new AiRoomInspection.Spot(2, 3, 700, 600, 180, 300)));
    }

    private FakeGateway fake;
    private AiGateway original;
    private User housekeeper;
    private User staff;
    private Room room;

    @BeforeEach
    void seed() {
        original = photoService.gatewayForTest();
        fake = new FakeGateway();
        photoService.setGatewayForTest(fake);
        housekeepingService.setInspectionRequired(true);
        housekeeper = persistUser(UserRole.HOUSEKEEPER, null);
        staff = persistUser(UserRole.STAFF, null);
        room = persistRoom(persistRoomType("Hang Anh AI", 900_000, 2), 900_000, RoomStatus.NOT_READY);
        room.setDirtySince(LocalDateTime.now().minusHours(1));
        roomRepository.save(room);
        housekeepingService.start(room.getId(), housekeeper);
    }

    @AfterEach
    void restore() {
        photoService.setGatewayForTest(original);
    }

    private Room reload() {
        return roomRepository.findById(room.getId()).orElseThrow();
    }

    static byte[] jpeg(int w, int h, Color c) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    private MockMultipartFile photo(String name) throws Exception {
        return new MockMultipartFile("photos", name, "image/jpeg", jpeg(400, 300, Color.WHITE));
    }

    private Path disk(String url) {
        return Paths.get(uploadDir).toAbsolutePath().normalize().resolve(url.substring("/uploads/".length()));
    }

    @Test
    void pass_sendsToInspection_inspectorSeesPhotosAndAi_decisionRecorded() throws Exception {
        fake.next = pass();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("giuong.jpg")).file(photo("tam.jpg"))
                        .with(csrf()).with(as(housekeeper)))
                .andExpect(redirectedUrl("/admin/housekeeping"))
                .andExpect(flash().attribute("successMessage", containsString("AI chấm ảnh: đạt (94/100)")));
        assertThat(reload().isAwaitingInspection()).isTrue();
        assertThat(fake.imageCounts).containsExactly(2);
        // Danh sach kiem gui kem, so phong de AI biet ngu canh
        assertThat(fake.users.get(0)).contains("Phòng " + room.getRoomNumber()).contains("Thùng rác");

        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PASS);
        assertThat(c.photoList()).hasSize(2);
        assertThat(Files.exists(disk(c.photoList().get(0)))).isTrue();
        // Haiku 5.5: 3000 x 0,10 + 250 x 0,50 phan trieu USD
        assertThat(c.getCostMicro()).isEqualTo(425);

        mockMvc.perform(get("/admin/housekeeping").with(as(staff)))
                .andExpect(content().string(containsString("AI kiểm ảnh")))
                .andExpect(content().string(containsString("94/100")))
                .andExpect(content().string(containsString("Phòng sạch, giường phẳng")))
                .andExpect(content().string(containsString("Kiểm định ảnh AI")))
                .andExpect(content().string(containsString("Đạt chuẩn đón khách")))
                .andExpect(content().string(not(containsString("AI kiểm ảnh phòng hoạt động thế nào"))))
                .andExpect(content().string(containsString(c.photoList().get(0))));
        // Nhan vien dang nhap xem duoc anh
        mockMvc.perform(get(c.photoList().get(0)).with(as(staff))).andExpect(status().isOk());

        mockMvc.perform(post("/admin/housekeeping/{id}/inspect/pass", room.getId()).with(csrf()).with(as(staff)));
        assertThat(reload().getStatus()).isEqualTo(RoomStatus.AVAILABLE);
        RoomPhotoCheck decided = checkRepository.findById(c.getId()).orElseThrow();
        assertThat(decided.getDecision()).isEqualTo(RoomPhotoCheck.Decision.PASSED);
        assertThat(decided.getDecidedBy()).isEqualTo(staff.getFullName());
        assertThat(photoService.agreement().agreed()).isPositive();
    }

    @Test
    void issues_keepRoomInCleaning_showFixes_thenSendAnyway_inspectorGetsPrefilledNote() throws Exception {
        fake.next = issues();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).file(photo("b.jpg")).file(photo("c.jpg"))
                        .with(csrf()).with(as(housekeeper)))
                .andExpect(redirectedUrl("/admin/housekeeping#phong-" + room.getId()))
                .andExpect(flash().attribute("errorMessage", containsString("còn chỗ cần làm lại")));
        // Chua chuyen cho kiem: nhan vien sua truoc
        assertThat(reload().isBeingCleaned()).isTrue();
        mockMvc.perform(get("/admin/housekeeping").with(as(housekeeper)))
                .andExpect(content().string(containsString("Cần làm lại")))
                .andExpect(content().string(containsString("Thay khăn tắm mới, gấp gọn trên giá (ảnh 2)")))
                .andExpect(content().string(containsString("Việc cần làm lại")))
                // Moi loi co anh cat dung cho loi (anh 2 cho viec 1, anh 3 cho viec 2)
                .andExpect(content().string(containsString("data-box=\"0.12,0.56,0.3,0.25\"")))
                .andExpect(content().string(containsString("Lỗi 2 · Đổ thùng rác")))
                .andExpect(content().string(containsString("Vẫn báo xong")))
                .andExpect(content().string(containsString("Sửa xong, chụp lại")));

        mockMvc.perform(post("/admin/housekeeping/{id}/finish", room.getId()).param("force", "true").with(csrf()).with(as(housekeeper)));
        assertThat(reload().isAwaitingInspection()).isTrue();
        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        assertThat(c.isSentAnyway()).isTrue();
        assertThat(RoomPhotoCheckService.suggestedFailNote(c)).contains("Thay khăn tắm mới").contains("Đổ thùng rác");

        mockMvc.perform(get("/admin/housekeeping").with(as(staff)))
                .andExpect(content().string(containsString("vẫn báo xong dù AI thấy lỗi")))
                .andExpect(content().string(containsString("value=\"Thay khăn tắm mới")));

        mockMvc.perform(post("/admin/housekeeping/{id}/inspect/fail", room.getId()).param("note", "Khăn bẩn")
                .with(csrf()).with(as(staff)));
        assertThat(checkRepository.findById(c.getId()).orElseThrow().getDecision()).isEqualTo(RoomPhotoCheck.Decision.FAILED);
    }

    @Test
    void privacy_deletesPhotos_andAsksToReshoot() throws Exception {
        fake.next = new AiRoomInspection("PASS", 90, "Có người trong ảnh", List.of(), List.of(), "OK", true);
        long before = countPhotos();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("nguoi.jpg"))
                        .with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("errorMessage", containsString("Chỉ chụp phòng trống")));
        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PRIVACY);
        assertThat(c.photoList()).isEmpty();
        assertThat(reload().isBeingCleaned()).isTrue();
        // Anh da xoa khoi o dia
        assertThat(countPhotos()).isEqualTo(before);
    }

    private long countPhotos() throws Exception {
        Path dir = Paths.get(uploadDir, "housekeeping");
        if (!Files.exists(dir)) {
            return 0;
        }
        try (var files = Files.list(dir)) {
            return files.count();
        }
    }

    @Test
    void aiSaysPassButMarksIssueItem_isTreatedAsIssues_andBadPhotoQualityIsUnsure() {
        AiRoomInspection contradictory = new AiRoomInspection("PASS", 80, "ok",
                List.of(new AiRoomInspection.Item("Sàn", "ISSUE", "Có tóc")), List.of("Lau sàn"), "OK", false);
        assertThat(invokeApply(contradictory).getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.ISSUES);
        AiRoomInspection dark = new AiRoomInspection("PASS", 70, "Ảnh tối", List.of(), List.of(), "TOO_DARK", false);
        assertThat(invokeApply(dark).getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.UNSURE);
        // Khoanh vung: sai so thu tu viec / anh / trung viec / qua nho bi bo, toa do tran ra ngoai anh bi ep vao 0-1000
        AiRoomInspection spots = new AiRoomInspection("ISSUES", 50, "x", List.of(), List.of("Lau sàn", "Thay khăn"), "OK", false,
                List.of(new AiRoomInspection.Spot(1, 1, 900, -50, 400, 300), new AiRoomInspection.Spot(1, 2, 0, 0, 100, 100),
                        new AiRoomInspection.Spot(3, 1, 0, 0, 100, 100), new AiRoomInspection.Spot(2, 9, 0, 0, 100, 100),
                        new AiRoomInspection.Spot(2, 1, 10, 10, 3, 3), new AiRoomInspection.Spot(2, 2, 500, 500, 200, 200)));
        RoomPhotoCheck sp = invokeApply(spots);
        assertThat(sp.getSpots()).isEqualTo("1|1|900|0|100|300\n2|2|500|500|200|200");
        sp.setPhotos("/a.jpg");
        assertThat(sp.spotFor(1)).isNotNull();
        assertThat(sp.spotFor(2)).isNull(); // anh 2 khong ton tai
        AiRoomInspection passWithSpots = new AiRoomInspection("PASS", 95, "x", List.of(), List.of("Lau"), "OK", false,
                List.of(new AiRoomInspection.Spot(1, 1, 0, 0, 100, 100)));
        assertThat(invokeApply(passWithSpots).getSpots()).isNull();
        AiRoomInspection junk = new AiRoomInspection("XYZ", 140, null, null, null, null, false);
        RoomPhotoCheck j = invokeApply(junk);
        assertThat(j.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.UNSURE);
        assertThat(j.getScore()).isEqualTo(100);
    }

    private static RoomPhotoCheck invokeApply(AiRoomInspection a) {
        try {
            var m = RoomPhotoCheckService.class.getDeclaredMethod("apply", RoomPhotoCheck.RoomPhotoCheckBuilder.class, AiRoomInspection.class);
            m.setAccessible(true);
            RoomPhotoCheck.RoomPhotoCheckBuilder b = (RoomPhotoCheck.RoomPhotoCheckBuilder) m.invoke(null, RoomPhotoCheck.builder(), a);
            return b.createdAt(LocalDateTime.now()).build();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aiDisabled_photosStillSaved_finishProceeds() throws Exception {
        photoService.setGatewayForTest(null);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("x.jpg"))
                .with(csrf()).with(as(housekeeper)));
        assertThat(reload().isAwaitingInspection()).isTrue();
        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.NOT_RUN);
        assertThat(c.photoList()).hasSize(1);
        mockMvc.perform(get("/admin/housekeeping").with(as(staff)))
                .andExpect(content().string(containsString("AI đang tắt hoặc tạm lỗi")));
    }

    @Test
    void largePhoto_isDownscaledAndReencoded() throws Exception {
        fake.next = pass();
        MockMultipartFile big = new MockMultipartFile("photos", "big.jpg", "image/jpeg", jpeg(3000, 2000, Color.LIGHT_GRAY));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(big).with(csrf()).with(as(housekeeper)));
        BufferedImage sent = ImageIO.read(new ByteArrayInputStream(fake.lastImages.get(0)));
        assertThat(Math.max(sent.getWidth(), sent.getHeight())).isEqualTo(1280);
        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        BufferedImage stored = ImageIO.read(disk(c.photoList().get(0)).toFile());
        assertThat(stored.getWidth()).isEqualTo(1280);
    }

    @Test
    void invalidUploads_areRejected_roomUntouched() throws Exception {
        fake.next = pass();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId())
                        .file(new MockMultipartFile("photos", "virus.exe", "application/x-msdownload", new byte[]{1, 2, 3}))
                        .with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("errorMessage", containsString("Chỉ nhận ảnh")));
        var req = multipart("/admin/housekeeping/{id}/finish", room.getId());
        for (int i = 0; i < 5; i++) {
            req.file(photo("p" + i + ".jpg"));
        }
        mockMvc.perform(req.with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("errorMessage", containsString("Tối đa 4 ảnh")));
        assertThat(reload().isBeingCleaned()).isTrue();
        assertThat(fake.imageCounts).isEmpty();
    }

    @Test
    void finishWithoutPhotos_worksAsBefore_andPhotosAreNotPublic() throws Exception {
        mockMvc.perform(post("/admin/housekeeping/{id}/finish", room.getId()).with(csrf()).with(as(housekeeper)));
        assertThat(reload().isAwaitingInspection()).isTrue();
        assertThat(checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId())).isEmpty();
        mockMvc.perform(get("/admin/housekeeping").with(as(housekeeper)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Chụp ảnh để AI kiểm")))
                .andExpect(content().string(not(containsString("AI chưa chấm"))));
        // Anh buong phong khong cong khai nhu anh phong / danh gia
        mockMvc.perform(get("/uploads/housekeeping/khong-co.jpg"))
                .andExpect(status().is3xxRedirection());
    }

    static AiRoomInspection fullPass(int score) {
        return new AiRoomInspection("PASS", score, "Giường phẳng, phòng tắm sạch khô, đủ khăn.",
                List.of(new AiRoomInspection.Item("Giường: ga phẳng, gối chăn ngay ngắn", "OK", ""),
                        new AiRoomInspection.Item("Phòng tắm: bồn rửa, bồn cầu, vòi sen sạch, khô", "OK", ""),
                        new AiRoomInspection.Item("Thùng rác: đã đổ, có túi mới", "NOT_VISIBLE", "")),
                List.of(), "OK", false);
    }

    @Test
    void aiPassWithBedAndBathroom_autoPasses_roomReadyForNextGuest_andShowsInHistory() throws Exception {
        fake.next = fullPass(94);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("giuong.jpg")).file(photo("wc.jpg"))
                        .with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("successMessage", containsString("sẵn sàng đón khách mới")));
        Room r = reload();
        assertThat(r.getStatus()).isEqualTo(RoomStatus.AVAILABLE);
        assertThat(r.getLastCleanedBy()).isEqualTo(housekeeper.getFullName());
        RoomPhotoCheck c = checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
        assertThat(c.isAutoPassed()).isTrue();
        assertThat(c.getDecidedBy()).isEqualTo(RoomPhotoCheckService.AUTO_INSPECTOR);
        assertThat(c.getHousekeepingLogId()).isNotNull();
        HousekeepingLog log = logRepository.findById(c.getHousekeepingLogId()).orElseThrow();
        assertThat(log.getResult()).isEqualTo(HousekeepingLog.Result.PASSED);
        assertThat(log.getInspectedBy()).isEqualTo(RoomPhotoCheckService.AUTO_INSPECTOR);
        // Tu duyet khong tinh vao dong thuan AI - nguoi kiem
        assertThat(photoService.agreement().decided()).isZero();

        // Buong phong xem lich su cua minh: co phong vua don, nhan AI tu duyet, anh + diem
        mockMvc.perform(get("/admin/housekeeping/history").with(as(housekeeper)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Phòng tôi đã dọn")))
                .andExpect(content().string(containsString("AI tự duyệt")))
                .andExpect(content().string(containsString(c.photoList().get(0))))
                .andExpect(content().string(containsString(">94<")));
    }

    @Test
    void autoPass_respectsThreshold_andSwitch() throws Exception {
        fake.next = fullPass(80);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("successMessage", containsString("chưa tự duyệt vì điểm AI 80 dưới mức tự duyệt 85")));
        assertThat(reload().isAwaitingInspection()).isTrue();

        // Le tan ha nguong xuong 75 -> lan sau tu duyet; buong phong khong doi duoc cai dat
        mockMvc.perform(post("/admin/housekeeping/ai-settings").param("autoPass", "true").param("minScore", "75")
                .with(csrf()).with(as(housekeeper))).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/housekeeping/ai-settings").param("autoPass", "true").param("minScore", "75")
                .with(csrf()).with(as(staff)));
        assertThat(housekeepingService.aiMinScore()).isEqualTo(75);

        // Tat tu duyet -> du AI dat van cho kiem
        mockMvc.perform(post("/admin/housekeeping/ai-settings").param("minScore", "75").with(csrf()).with(as(staff)));
        assertThat(housekeepingService.aiAutoPass()).isFalse();
        housekeepingService.pass(room.getId(), "x");
        room.setStatus(RoomStatus.NOT_READY);
        room.setDirtySince(LocalDateTime.now());
        roomRepository.save(room);
        housekeepingService.start(room.getId(), housekeeper);
        fake.next = fullPass(99);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("b.jpg")).with(csrf()).with(as(housekeeper)));
        assertThat(reload().isAwaitingInspection()).isTrue();
    }

    @Test
    void history_housekeeperSeesOnlyOwn_staffCanFilter() throws Exception {
        User other = persistUser(UserRole.HOUSEKEEPER, null);
        Room room2 = persistRoom(persistRoomType("Hang Lich Su", 700_000, 2), 700_000, RoomStatus.NOT_READY);
        housekeepingService.start(room2.getId(), other);
        housekeepingService.finish(room2.getId(), other);
        housekeepingService.fail(room2.getId(), "Bồn cầu còn bẩn", staff.getFullName());

        mockMvc.perform(get("/admin/housekeeping/history").with(as(housekeeper)))
                .andExpect(content().string(not(containsString("Bồn cầu còn bẩn"))));
        // Tham so staffId cua nguoi khac bi bo qua voi buong phong
        mockMvc.perform(get("/admin/housekeeping/history").param("staffId", other.getId().toString()).with(as(housekeeper)))
                .andExpect(content().string(not(containsString("Bồn cầu còn bẩn"))));
        mockMvc.perform(get("/admin/housekeeping/history").param("staffId", other.getId().toString()).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bồn cầu còn bẩn")))
                .andExpect(content().string(containsString("Phải làm lại")))
                // Ly do phai lam lai hay gap + bo loc ket qua
                .andExpect(content().string(containsString("Lý do phải làm lại hay gặp")));
        mockMvc.perform(get("/admin/housekeeping/history").param("kq", "ai").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("class=\"hs-note\""))))
                .andExpect(content().string(containsString("Không có lượt nào khớp bộ lọc")));
        mockMvc.perform(get("/admin/housekeeping/history").param("kq", "lam-lai").param("ky", "nam").with(as(staff)))
                .andExpect(content().string(containsString("Bồn cầu còn bẩn")))
                .andExpect(content().string(containsString("Số phòng mỗi tháng")));
        mockMvc.perform(get("/admin/housekeeping/history").param("room", room2.getRoomNumber()).with(as(other)))
                .andExpect(content().string(containsString("Bồn cầu còn bẩn")));
    }
}

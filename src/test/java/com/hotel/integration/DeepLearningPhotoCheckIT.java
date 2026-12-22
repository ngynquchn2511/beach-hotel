package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.RoomPhotoCheckRepository;
import com.hotel.service.HousekeepingService;
import com.hotel.service.RoomPhotoCheckService;
import com.hotel.service.ai.AiGateway;
import com.hotel.service.vision.RoomVision;
import com.hotel.service.vision.RoomVisionService;
import com.hotel.service.vision.VisionReport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.web.MockMultipartFile;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Deep learning trong kiem anh phong:
//  - mo hinh YOLO11n that (ONNX Runtime) nhan dien nguoi trong anh, anh trang khong ra gi
//  - mo hinh diem moc (hoc tu anh giuong tong hop) doc duoc 4 goc cua dem / chan / goi va cham luat
//  - gop vao luot cham: anh co nguoi -> xoa anh, khong goi AI ngon ngu; luat diem moc loi -> viec can lam lai + khoanh vung,
//    ket luan "co loi"; mo hinh khong thay giuong -> khong tu duyet
class DeepLearningPhotoCheckIT extends ItFixtures {

    @Autowired private RoomPhotoCheckService photoService;
    @Autowired private RoomPhotoCheckRepository checkRepository;
    @Autowired private HousekeepingService housekeepingService;

    private RoomPhotoCheckIT.FakeGateway fake;
    private AiGateway originalGateway;
    private RoomVision originalVision;
    private User housekeeper;
    private User staff;
    private Room room;

    // Mo hinh gia: tra ket qua dat san
    static class FakeVision implements RoomVision {
        VisionReport next;
        int calls;
        int stateCalls;

        public boolean active() { return true; }
        public boolean keypointsActive() { return true; }
        public VisionReport analyze(List<byte[]> images) {
            calls++;
            return next;
        }
        public VisionReport judgeStates(List<byte[]> images, VisionReport r) {
            stateCalls++;
            return r;
        }
    }

    private FakeVision vision;

    @BeforeEach
    void seed() {
        originalGateway = photoService.gatewayForTest();
        originalVision = photoService.visionForTest();
        fake = new RoomPhotoCheckIT.FakeGateway();
        vision = new FakeVision();
        photoService.setGatewayForTest(fake);
        photoService.setVisionForTest(vision);
        housekeepingService.setInspectionRequired(true);
        housekeeper = persistUser(UserRole.HOUSEKEEPER, null);
        staff = persistUser(UserRole.STAFF, null);
        room = persistRoom(persistRoomType("Hang Deep Learning", 900_000, 2), 900_000, RoomStatus.NOT_READY);
        room.setDirtySince(LocalDateTime.now().minusHours(1));
        roomRepository.save(room);
        housekeepingService.start(room.getId(), housekeeper);
    }

    @AfterEach
    void restore() {
        photoService.setGatewayForTest(originalGateway);
        photoService.setVisionForTest(originalVision);
    }

    private MockMultipartFile photo(String name) throws Exception {
        return new MockMultipartFile("photos", name, "image/jpeg", RoomPhotoCheckIT.jpeg(400, 300, Color.WHITE));
    }

    private static VisionReport.Det det(String label, int conf) {
        return new VisionReport.Det(label, conf, 1, 100, 100, 400, 400);
    }

    private static VisionReport.Rule blanket(double deg) {
        return new VisionReport.Rule("CHAN_DEU", "Chăn gấp đều", deg <= 3, deg, 3, "°",
                deg <= 3 ? "Mép chăn gấp song song" : "Chăn gấp không đều: mép gấp lệch " + deg + "° (cho phép ≤ 3°) - gấp lại cho thẳng mép",
                1, 120, 500, 600, 150);
    }

    private RoomPhotoCheck latest() {
        return checkRepository.findTopByRoomIdOrderByCreatedAtDesc(room.getId()).orElseThrow();
    }

    @Test
    void realDetector_findsPeopleInPhoto_whitePhotoHasNothing() throws Exception {
        RoomVisionService real = new RoomVisionService(new DefaultResourceLoader(), true, "classpath:models/room-detector.onnx",
                "classpath:vision/khong-co.onnx", 0.35f, 3, 5, 5);
        assertThat(real.detectorActive()).isTrue();
        assertThat(real.keypointsActive()).isFalse();
        byte[] bus = new DefaultResourceLoader().getResource("classpath:vision/bus.jpg").getInputStream().readAllBytes();
        VisionReport r = real.analyze(List.of(bus, RoomPhotoCheckIT.jpeg(640, 480, Color.WHITE)));
        // Python (Ultralytics) tren cung anh: 4 nguoi 0,90 / 0,85 / 0,83 / 0,40 (xe buyt khong phai do trong phong -> bo)
        List<VisionReport.Det> people = r.detections().stream().filter(d -> d.label().equals("person")).toList();
        assertThat(people).hasSize(4);
        assertThat(people.get(0).conf()).isBetween(88, 92);
        assertThat(people).allMatch(d -> d.photo() == 1);
        assertThat(r.personFound()).isTrue();
        assertThat(r.saw("bus")).isFalse();
        assertThat(r.models()).contains("YOLO11n");
        assertThat(r.rules()).isEmpty();
    }

    @Test
    void realKeypointModel_readsCornersOfSyntheticBed_andScoresRules() throws Exception {
        Path model = Path.of("src/test/resources/vision/synthetic-keypoints.onnx");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(model), "chua co mo hinh diem moc tong hop");
        RoomVisionService real = new RoomVisionService(new DefaultResourceLoader(), true, "classpath:vision/khong-co.onnx",
                "classpath:vision/synthetic-keypoints.onnx", 0.35f, 3, 5, 5);
        assertThat(real.keypointsActive()).isTrue();
        byte[] img = new DefaultResourceLoader().getResource("classpath:vision/synthetic-bed.jpg").getInputStream().readAllBytes();
        VisionReport r = real.analyze(List.of(img));
        List<String> labels = r.detections().stream().map(VisionReport.Det::label).toList();
        assertThat(labels).contains("dem", "chan", "goi");
        assertThat(r.keypointModel()).isTrue();
        // Java phai doc ra cung ket qua voi Python (Ultralytics) tren cung mo hinh + anh:
        //   chan 0,87: goc (155,181) (432,183) (426,243) (149,228) -> CHAN_DEU 2,7 do; dem 0,94: (169,46) ... (154,291)
        // (Mo hinh tong hop chi train 30 epoch nen do goc chua sat anh that ~10 do - do chinh xac phu thuoc du lieu train)
        VisionReport.Det chan = r.detections().stream().filter(d -> d.label().equals("chan")).findFirst().orElseThrow();
        assertThat(chan.conf()).isBetween(84, 90);
        assertThat(chan.x()).isBetween(312, 326); // khung Python x1 = 153,1 / 480 * 1000 = 319
        VisionReport.Rule fold = r.rules().stream().filter(x -> x.code().equals("CHAN_DEU")).findFirst().orElseThrow();
        assertThat(fold.value()).isBetween(2.2, 3.2);
        assertThat(r.rules()).anyMatch(x -> x.code().equals("CHAN_THANG"));
        assertThat(r.rules()).anyMatch(x -> x.code().equals("GOI_CAN"));
    }

    @Test
    void personInPhoto_deletesPhotos_withoutCallingLanguageAi() throws Exception {
        vision.next = new VisionReport("YOLO11n (COCO)", 80, false, List.of(det("person", 91), det("bed", 88)), List.of());
        fake.next = RoomPhotoCheckIT.pass();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PRIVACY);
        assertThat(c.getPhotos()).isNull();
        assertThat(c.getSummary()).contains("Mô hình nhận diện thấy người");
        assertThat(fake.imageCounts).isEmpty();
        assertThat(reload().isAwaitingInspection()).isFalse();
    }

    @Test
    void failedKeypointRule_turnsPassIntoIssues_withFixAndSpot_andCardShowsMeasurements() throws Exception {
        vision.next = new VisionReport("YOLO11n (COCO) + YOLO-pose phòng", 140, true,
                List.of(det("bed", 90), det("toilet", 80), det("cup", 60)), List.of(blanket(5.2)));
        fake.next = RoomPhotoCheckIT.fullPass(94);
        housekeepingService.setAiAutoPass(true, 85);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).file(photo("b.jpg"))
                .with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(vision.calls).isEqualTo(1);
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.ISSUES);
        assertThat(c.getScore()).isEqualTo(79);
        assertThat(c.isAutoPassed()).isFalse();
        assertThat(c.fixList()).containsExactly("Chăn gấp không đều: mép gấp lệch 5.2° (cho phép ≤ 3°) - gấp lại cho thẳng mép");
        assertThat(c.spotFor(1)).isNotNull();
        assertThat(c.spotFor(1).y()).isEqualTo(500);
        assertThat(c.getSummary()).contains("Đo bằng deep learning: chăn gấp đều chưa đạt");
        assertThat(c.itemList()).anyMatch(i -> i[0].equals("ISSUE") && i[1].contains("deep learning"));
        // Phong chua chuyen cho kiem (AI co loi)
        assertThat(reload().isAwaitingInspection()).isFalse();

        mockMvc.perform(get("/admin/housekeeping").param("mine", "false").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Deep learning")))
                .andExpect(content().string(containsString("Giường · chắc 90%")))
                .andExpect(content().string(containsString("không phải điểm sạch đẹp")))
                .andExpect(content().string(containsString("Có thể còn đồ của khách cũ: Cốc")))
                .andExpect(content().string(containsString("5,2° / ≤ 3°")));
    }

    @Test
    void detectorSeesNoBed_blocksAutoPass_evenIfLanguageAiPasses() throws Exception {
        vision.next = new VisionReport("YOLO11n (COCO)", 60, false, List.of(det("toilet", 80), det("sink", 70)), List.of());
        fake.next = RoomPhotoCheckIT.fullPass(95);
        housekeepingService.setAiAutoPass(true, 85);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).file(photo("b.jpg"))
                .with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PASS);
        assertThat(c.isAutoPassed()).isFalse();
        assertThat(RoomPhotoCheckService.autoPassBlocker(c, 85)).isEqualTo("mô hình nhận diện chưa thấy giường trong ảnh");
        assertThat(reload().isAwaitingInspection()).isTrue();

        // Ca 2 mo hinh cung thay giuong + phong tam -> tu duyet nhu cu
        vision.next = new VisionReport("YOLO11n (COCO)", 60, false, List.of(det("bed", 90), det("toilet", 80)), List.of());
        c.setVision(vision.next.toText());
        assertThat(RoomPhotoCheckService.autoPassEligible(c, 85)).isTrue();
    }

    @Test
    void languageAiOff_visionStillStored_andRuleFailureMarksIssues() throws Exception {
        photoService.setGatewayForTest(null);
        vision.next = new VisionReport("YOLO-pose phòng", 50, true, List.of(), new ArrayList<>(List.of(blanket(7))));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.ISSUES);
        assertThat(c.visionReport().failedRules()).hasSize(1);
        assertThat(c.fixList()).hasSize(1);
    }

    // Loi 23/12: khoa Claude bi tu choi + tat kiem phong, gui anh so do lop -> phong van thanh sach
    @Test
    void notARoomPhoto_languageAiOff_inspectionOff_roomNeverBecomesClean() throws Exception {
        photoService.setGatewayForTest(null);
        housekeepingService.setInspectionRequired(false);
        User admin = persistUser(UserRole.ADMIN, null);
        vision.next = new VisionReport("YOLO11n (COCO)", 60, false, List.of(det("book", 70)), List.of());
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("so-do.jpg")).with(csrf()).with(as(admin)))
                .andExpect(flash().attribute("errorMessage", containsString("không phải ảnh phòng")));
        assertThat(latest().isNotRoomPhoto()).isTrue();
        assertThat(reload().isBeingCleaned()).isTrue();
        mockMvc.perform(get("/admin/housekeeping").with(as(admin)))
                .andExpect(content().string(containsString("Không phải ảnh phòng")))
                .andExpect(content().string(containsString("Vẫn báo xong")));

        // Bo qua anh, bam bao xong -> cho nguoi kiem, khong tu sach
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).with(csrf()).with(as(admin)));
        assertThat(reload().getStatus()).isEqualTo(RoomStatus.NOT_READY);
        assertThat(reload().isAwaitingInspection()).isTrue();
    }

    @Test
    void languageAiSaysNotARoom_blocks_andForceStillNeedsInspector() throws Exception {
        housekeepingService.setInspectionRequired(false);
        vision.next = null;
        fake.next = new com.hotel.service.ai.AiRoomInspection("PASS", 90, "Ảnh là sơ đồ", List.of(), List.of(), "NOT_A_ROOM", false);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("errorMessage", containsString("không phải ảnh phòng")));
        assertThat(reload().isBeingCleaned()).isTrue();
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).param("force", "true").with(csrf()).with(as(housekeeper)));
        assertThat(reload().isAwaitingInspection()).isTrue();
        assertThat(latest().isSentAnyway()).isTrue();
    }

    @Test
    void roomPhoto_languageAiOff_inspectionOff_waitsForInspector() throws Exception {
        photoService.setGatewayForTest(null);
        housekeepingService.setInspectionRequired(false);
        vision.next = new VisionReport("YOLO11n (COCO)", 60, false, List.of(det("bed", 90)), List.of());
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("successMessage", containsString("chưa chấm được ảnh")));
        assertThat(latest().getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.NOT_RUN);
        assertThat(reload().isAwaitingInspection()).isTrue();
    }

    // ---- Mo hinh trang thai tu huan luyen (StateKind): cham DAT / KHONG DAT khong can mang ----

    private static VisionReport.Rule state(com.hotel.service.vision.StateKind k, int badPct) {
        boolean ok = badPct < 50;
        return new VisionReport.Rule(k.code, k.label, ok, badPct, 50, "%", (ok ? k.okText : k.fixText) + " (ảnh 1)", 1, 100, 300, 700, 500);
    }

    private static VisionReport states(VisionReport.Rule... rules) {
        return new VisionReport("YOLO11n (COCO) + mô hình trạng thái", 90, false, List.of(det("bed", 88), det("toilet", 80)), List.of(rules));
    }

    // Mo hinh that chay trong Java phai ra cung ket luan voi Python tren cung anh:
    //   phong-bua.jpg: giuong bua 0,980, phong bua 0,995; phong-gon.jpg: 0,000 va 0,000
    @Test
    void realStateModels_sameAnswerAsPython_onMessyAndTidyRoom() throws Exception {
        RoomVisionService real = new RoomVisionService(new DefaultResourceLoader(), true, "classpath:models/room-detector.onnx",
                "classpath:vision/khong-co.onnx", 0.35f, 3, 5, 5);
        for (String name : List.of("phong-bua", "phong-gon")) {
            byte[] img = new DefaultResourceLoader().getResource("classpath:vision/" + name + ".jpg").getInputStream().readAllBytes();
            assertThat(real.analyze(List.of(img)).rules()).isEmpty();
            VisionReport r = real.judgeStates(List.of(img), real.analyze(List.of(img)));
            boolean messy = name.equals("phong-bua");
            for (var kind : List.of(com.hotel.service.vision.StateKind.BED, com.hotel.service.vision.StateKind.ROOM)) {
                VisionReport.Rule rule = r.rules().stream().filter(x -> x.code().equals(kind.code)).findFirst().orElseThrow();
                assertThat(rule.pass()).as(name + " " + kind).isEqualTo(!messy);
                assertThat(rule.limit()).isEqualTo(30);
                assertThat(rule.value()).as(name + " " + kind).isBetween(messy ? 90.0 : 0.0, messy ? 100.0 : 8.0);
            }
        }
    }

    // Thieu mo hinh trang thai -> chi nhan dien vat the nhu cu, web khong loi
    @Test
    void missingStateModels_areSkipped() throws Exception {
        RoomVisionService real = new RoomVisionService(new DefaultResourceLoader(), true, "classpath:models/room-detector.onnx",
                "classpath:vision/khong-co.onnx", 0.35f, 3, 5, 5);
        org.springframework.test.util.ReflectionTestUtils.setField(real, "statesDir", "classpath:khong-co/");
        byte[] img = new DefaultResourceLoader().getResource("classpath:vision/phong-gon.jpg").getInputStream().readAllBytes();
        VisionReport r = real.judgeStates(List.of(img), real.analyze(List.of(img)));
        assertThat(r.saw("bed")).isTrue();
        assertThat(r.rules()).isEmpty();
    }

    @Test
    void offline_messyBed_isNotPassed_withFixAndSpot() throws Exception {
        photoService.setGatewayForTest(null);
        vision.next = states(state(com.hotel.service.vision.StateKind.BED, 93), state(com.hotel.service.vision.StateKind.ROOM, 5));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("errorMessage", containsString("KHÔNG ĐẠT (chấm trên máy, không cần mạng)")));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.ISSUES);
        assertThat(c.isOnDevice()).isTrue();
        assertThat(c.fixList()).hasSize(1).first().asString().contains("Giường chưa gọn");
        assertThat(c.spotFor(1)).isNotNull();
        assertThat(reload().isBeingCleaned()).isTrue();
        mockMvc.perform(get("/admin/housekeeping").param("mine", "false").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("KHÔNG ĐẠT · khả năng bừa 93%")))
                .andExpect(content().string(containsString("KHÔNG ĐẠT - cần làm lại")));
    }

    @Test
    void offline_allGood_passesProvisionally_butInspectorStillConfirms() throws Exception {
        photoService.setGatewayForTest(null);
        housekeepingService.setInspectionRequired(false);
        housekeepingService.setAiAutoPass(true, 70);
        vision.next = states(state(com.hotel.service.vision.StateKind.BED, 8), state(com.hotel.service.vision.StateKind.ROOM, 5));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)))
                .andExpect(flash().attribute("successMessage", containsString("ĐẠT sơ bộ")));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PASS);
        assertThat(c.getSummary()).contains("giường gọn, phòng gọn");
        assertThat(c.isAutoPassed()).isFalse();
        assertThat(reload().getStatus()).isEqualTo(RoomStatus.NOT_READY);
        assertThat(reload().isAwaitingInspection()).isTrue();
        mockMvc.perform(get("/admin/housekeeping").param("mine", "false").with(as(staff)))
                .andExpect(content().string(containsString("ĐẠT sơ bộ - chờ người xác nhận")));
    }

    // Bon cau / thung rac: mo hinh chi duoc canh bao, khong duoc noi "sach"
    @Test
    void offline_dirtyToilet_failsEvenWhenBedIsTidy() throws Exception {
        photoService.setGatewayForTest(null);
        vision.next = states(state(com.hotel.service.vision.StateKind.BED, 8), state(com.hotel.service.vision.StateKind.TOILET, 81));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)));
        assertThat(latest().getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.ISSUES);
        assertThat(latest().fixList()).hasSize(1).first().asString().contains("cọ lại bồn cầu");
        assertThat(com.hotel.service.vision.StateKind.TOILET.goodWord).isNull();
        assertThat(com.hotel.service.vision.StateKind.BIN.goodWord).isNull();
    }

    @Test
    void offline_withoutBed_isNotEnoughToPass() throws Exception {
        photoService.setGatewayForTest(null);
        vision.next = states(state(com.hotel.service.vision.StateKind.ROOM, 5));
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)));
        assertThat(latest().getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.NOT_RUN);
        assertThat(reload().isAwaitingInspection()).isTrue();
    }

    // Co mang: deep learning chi loc anh co nguoi / do rieng tu, sach hay ban do Claude quyet
    @Test
    void online_cleanOrDirtyIsDecidedByLanguageAiOnly() throws Exception {
        vision.next = states();
        fake.next = RoomPhotoCheckIT.fullPass(95);
        housekeepingService.setAiAutoPass(true, 85);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).file(photo("b.jpg"))
                .with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(vision.stateCalls).isZero();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PASS);
        assertThat(c.isOnDevice()).isFalse();
        assertThat(c.isAutoPassed()).isTrue();
    }

    @Test
    void privateItemInPhoto_deletesPhotos_withoutCallingLanguageAi() throws Exception {
        vision.next = new VisionReport("YOLO11n (COCO)", 60, false, List.of(det("bed", 90), det("laptop", 82), det("cup", 75)), List.of());
        fake.next = RoomPhotoCheckIT.fullPass(95);
        mockMvc.perform(multipart("/admin/housekeeping/{id}/finish", room.getId()).file(photo("a.jpg")).with(csrf()).with(as(housekeeper)));
        RoomPhotoCheck c = latest();
        assertThat(c.getVerdict()).isEqualTo(RoomPhotoCheck.Verdict.PRIVACY);
        assertThat(c.getPhotos()).isNull();
        assertThat(c.getInputTokens()).isNull();
        assertThat(c.getSummary()).contains("đồ riêng tư").contains("đã xóa ảnh");
        assertThat(vision.stateCalls).isZero();
        assertThat(reload().isBeingCleaned()).isTrue();
        // Khong chac hoac khong phai do rieng tu -> khong chan
        assertThat(new VisionReport("x", 1, false, List.of(det("laptop", 45), det("cup", 90)), List.of()).privateItems()).isEmpty();
    }

    private Room reload() {
        return roomRepository.findById(room.getId()).orElseThrow();
    }
}

package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.RoomPhotoCheckRepository;
import com.hotel.service.AiAccuracyReport;
import com.hotel.service.RoomPhotoCheckService;
import com.hotel.util.ReportPeriod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Thong ke do chinh xac AI cham anh phong: so ket luan AI voi quyet dinh nguoi kiem theo ky, theo muc diem,
// danh sach cac luot AI da cham loc theo ket qua; chi le tan / quan ly xem duoc
class AiAccuracyIT extends ItFixtures {

    @Autowired private RoomPhotoCheckRepository checkRepository;
    @Autowired private RoomPhotoCheckService photoService;

    private Room room;
    private static final LocalDate MARCH = LocalDate.of(2025, 3, 10);

    @BeforeEach
    void seed() {
        room = persistRoom(persistRoomType("Hang Do Chinh Xac", 800_000, 2), 800_000, RoomStatus.AVAILABLE);
        // 3 khop (2 dat-dat, 1 loi-chua dat), 1 bo sot, 1 bao nham, 1 tu duyet, 1 chua doi chieu, 1 anh chua du
        save(RoomPhotoCheck.Verdict.PASS, 95, RoomPhotoCheck.Decision.PASSED, false, 0, "Phòng sạch sẽ gọn gàng");
        save(RoomPhotoCheck.Verdict.PASS, 90, RoomPhotoCheck.Decision.PASSED, false, 0, null);
        save(RoomPhotoCheck.Verdict.ISSUES, 55, RoomPhotoCheck.Decision.FAILED, false, 1, null);
        save(RoomPhotoCheck.Verdict.PASS, 88, RoomPhotoCheck.Decision.FAILED, false, 2, "Gối lệch AI không thấy");
        save(RoomPhotoCheck.Verdict.ISSUES, 65, RoomPhotoCheck.Decision.PASSED, false, 3, "Khăn bẩn báo nhầm");
        save(RoomPhotoCheck.Verdict.PASS, 97, RoomPhotoCheck.Decision.PASSED, true, 4, null);
        save(RoomPhotoCheck.Verdict.ISSUES, 60, null, false, 5, null);
        save(RoomPhotoCheck.Verdict.UNSURE, null, null, false, 6, null);
        // Thang khac: khong tinh vao thang 3
        save(RoomPhotoCheck.Verdict.PASS, 92, RoomPhotoCheck.Decision.FAILED, false, 40, "Lượt tháng 4");
    }

    private void save(RoomPhotoCheck.Verdict v, Integer score, RoomPhotoCheck.Decision d, boolean auto, int dayOffset, String summary) {
        checkRepository.save(RoomPhotoCheck.builder().room(room).cleanerName("Lan Buồng").verdict(v).score(score).decision(d)
                .decidedBy(auto ? RoomPhotoCheckService.AUTO_INSPECTOR : (d == null ? null : "Lễ tân Hà")).autoPassed(auto)
                .summary(summary).photos("/uploads/housekeeping/a.jpg|/uploads/housekeeping/b.jpg")
                .createdAt(MARCH.plusDays(dayOffset).atTime(10, 0)).build());
    }

    @Test
    void report_countsAgreementMissesFalseAlarms_byPeriodAndScoreBand() {
        ReportPeriod march = ReportPeriod.of(ReportPeriod.Grain.MONTH, MARCH);
        AiAccuracyReport r = photoService.accuracy(march, null);
        assertThat(r.total()).isEqualTo(8);
        assertThat(r.compared()).isEqualTo(5);
        assertThat(r.matched()).isEqualTo(3);
        assertThat(r.accuracy()).isEqualTo(60);
        assertThat(r.missed()).isEqualTo(1);
        assertThat(r.falseAlarm()).isEqualTo(1);
        assertThat(r.autoPassed()).isEqualTo(1);
        assertThat(r.notCompared()).isEqualTo(1);
        assertThat(r.other()).isEqualTo(1);
        // Bo sot: 1 trong 2 phong nguoi kiem cho chua dat; bao nham: 1 trong 3 phong nguoi kiem cho dat
        assertThat(r.missRate()).isEqualTo(50);
        assertThat(r.falseAlarmRate()).isEqualTo(33);
        // Muc 85-100: 3 lan so (2 khop + 1 bo sot) -> 67%; muc 50-69: 2 lan so (1 khop + 1 bao nham) -> 50%
        assertThat(r.bands().get(3).compared()).isEqualTo(3);
        assertThat(r.bands().get(3).percent()).isEqualTo(67);
        assertThat(r.bands().get(1).percent()).isEqualTo(50);
        // Bieu do thang: 31 ngay, ngay 10 co 2 lan so khop
        assertThat(r.trend()).hasSize(31);
        assertThat(r.trend().get(9).matched()).isEqualTo(2);
        // Bo loc
        assertThat(photoService.accuracy(march, "sai").rows()).hasSize(2);
        assertThat(photoService.accuracy(march, "bo-sot").rows()).extracting(RoomPhotoCheck::getSummary).containsExactly("Gối lệch AI không thấy");
        assertThat(photoService.accuracy(march, "linh-tinh").rows()).hasSize(8);
        // Ky nam: 12 o thang, thang 4 co 1 bo sot
        AiAccuracyReport year = photoService.accuracy(ReportPeriod.of(ReportPeriod.Grain.YEAR, MARCH), "");
        assertThat(year.total()).isEqualTo(9);
        assertThat(year.trend()).hasSize(12);
        assertThat(year.trend().get(3).missed()).isEqualTo(1);
        // Ky ngay: 14 o
        assertThat(photoService.accuracy(ReportPeriod.of(ReportPeriod.Grain.DAY, MARCH), "").trend()).hasSize(14);
    }

    @Test
    void page_staffSeesStatsAndCheckedRooms_withFilter_housekeeperBlocked() throws Exception {
        User staff = persistUser(UserRole.STAFF, null);
        mockMvc.perform(get("/admin/housekeeping/ai-accuracy").param("ky", "thang").param("ngay", "2025-03").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Độ chính xác AI chấm phòng")))
                .andExpect(content().string(containsString("60%")))
                .andExpect(content().string(containsString("Khớp 3/5 lượt có người kiểm")))
                .andExpect(content().string(containsString("Các phòng AI đã chấm")))
                .andExpect(content().string(containsString(room.getRoomNumber())))
                .andExpect(content().string(containsString("Phòng sạch sẽ gọn gàng")))
                .andExpect(content().string(containsString("/uploads/housekeeping/a.jpg")))
                .andExpect(content().string(containsString("AI bỏ sót")))
                .andExpect(content().string(not(containsString("Lượt tháng 4"))));
        mockMvc.perform(get("/admin/housekeeping/ai-accuracy").param("ky", "thang").param("ngay", "2025-03").param("kq", "bao-nham").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Khăn bẩn báo nhầm")))
                .andExpect(content().string(not(containsString("Phòng sạch sẽ gọn gàng"))));
        // Ky khong co du lieu
        mockMvc.perform(get("/admin/housekeeping/ai-accuracy").param("ky", "ngay").param("ngay", "2020-01-01").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Chưa có lượt AI chấm ảnh nào trong kỳ này")));
        // Buong phong khong xem duoc
        mockMvc.perform(get("/admin/housekeeping/ai-accuracy").with(as(persistUser(UserRole.HOUSEKEEPER, null))))
                .andExpect(status().isForbidden());
        // Bang don phong co nut sang trang nay
        mockMvc.perform(get("/admin/housekeeping").with(as(staff)))
                .andExpect(content().string(containsString("/admin/housekeeping/ai-accuracy")));
    }
}

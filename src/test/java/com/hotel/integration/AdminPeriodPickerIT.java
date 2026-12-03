package com.hotel.integration;

import com.hotel.entity.UserRole;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Cac trang chot theo 1 kieu ky (ngay hoac thang) dung chung bo chon ky: co o chon, khong co nut tach Ngay/Thang/Nam,
// doc dung tham so ?ngay= cua bo chon va van nhan tham so cu
class AdminPeriodPickerIT extends ItFixtures {

    @Test
    void singleGrainPages_useSharedPicker_andReadNgayParam() throws Exception {
        var admin = persistUser(UserRole.ADMIN, null);

        mockMvc.perform(get("/admin/reports/daily").with(as(admin)).param("ky", "ngay").param("ngay", "2025-03-14"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"rp-nav\"")))
                .andExpect(content().string(containsString("type=\"date\" name=\"ngay\" value=\"2025-03-14\"")))
                .andExpect(content().string(not(containsString("class=\"rp-seg\""))));
        mockMvc.perform(get("/admin/reports/daily").with(as(admin)).param("day", "2025-03-15"))
                .andExpect(content().string(containsString("value=\"2025-03-15\"")));

        mockMvc.perform(get("/admin/accounting/vnpay").with(as(admin)).param("ky", "ngay").param("ngay", "2025-03-14"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đối soát VNPay")))
                .andExpect(content().string(containsString("14/03/2025")));
        // "Hom nay" cua bo chon chi gui ky -> phai la hom nay, khong phai mac dinh hom qua
        mockMvc.perform(get("/admin/accounting/vnpay").with(as(admin)).param("ky", "ngay"))
                .andExpect(content().string(containsString("value=\"" + LocalDate.now() + "\"")));

        mockMvc.perform(get("/admin/accounting/insights").with(as(admin)).param("ky", "thang").param("ngay", "2025-03"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Phân tích quản trị")))
                .andExpect(content().string(containsString("Tháng 3/2025")));

        mockMvc.perform(get("/admin/attendance").with(as(admin)).param("ky", "thang").param("ngay", "2025-03"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("type=\"month\" name=\"ngay\" value=\"2025-03\"")));
        mockMvc.perform(get("/admin/attendance/me").with(as(admin)).param("month", "2025-02"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("type=\"month\" name=\"ngay\" value=\"2025-02\"")));
    }
}

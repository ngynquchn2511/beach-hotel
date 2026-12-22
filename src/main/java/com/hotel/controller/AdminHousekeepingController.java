package com.hotel.controller;

import com.hotel.entity.User;
import com.hotel.entity.UserRole;
import com.hotel.exception.BusinessException;
import com.hotel.security.CustomUserDetails;
import com.hotel.entity.RoomPhotoCheck;
import com.hotel.service.HousekeepingService;
import com.hotel.service.RoomPhotoCheckService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

// Bang don phong (ADMIN, STAFF, HOUSEKEEPER). Giao phong / kiem phong / cai dat chi le tan, quan ly (SecurityConfig)
@Controller
@RequestMapping("/admin/housekeeping")
public class AdminHousekeepingController {

    private final HousekeepingService housekeepingService;
    private final RoomPhotoCheckService photoService;

    public AdminHousekeepingController(HousekeepingService housekeepingService, RoomPhotoCheckService photoService) {
        this.housekeepingService = housekeepingService;
        this.photoService = photoService;
    }

    // Nhan vien buong mac dinh chi xem phong giao cho minh + phong chua giao (mine=false de xem ca doi)
    @GetMapping
    public String board(@RequestParam(name = "mine", required = false) Boolean mineParam, @AuthenticationPrincipal CustomUserDetails user, Model model) {
        boolean housekeeper = user != null && user.getUser().getRole() == UserRole.HOUSEKEEPER;
        boolean mine = mineParam == null || mineParam;
        model.addAttribute("board", housekeepingService.board(LocalDate.now(), housekeeper && mine ? user.getUser().getId() : null));
        model.addAttribute("mine", housekeeper && mine);
        model.addAttribute("isHousekeeper", housekeeper);
        model.addAttribute("myId", user != null ? user.getUser().getId() : null);
        model.addAttribute("housekeepers", housekeepingService.housekeepers());
        java.util.List<HousekeepingService.Member> team = housekeepingService.team(java.time.LocalDateTime.now());
        model.addAttribute("team", team);
        model.addAttribute("teamById", team.stream().collect(java.util.stream.Collectors.toMap(m -> m.user().getId(), m -> m)));
        model.addAttribute("inspectionRequired", housekeepingService.inspectionRequired());
        model.addAttribute("roomChecks", housekeepingService.pendingRoomChecks(housekeeper && mine ? user.getUser().getId() : null));
        // Kiem phong bang anh + AI: luot anh cua luot don hien tai tung phong, dong thuan AI - nguoi kiem 30 ngay
        HousekeepingService.Board b = (HousekeepingService.Board) model.getAttribute("board");
        model.addAttribute("photoChecks", photoService.current(b.all().stream().map(HousekeepingService.Task::room).toList()));
        model.addAttribute("aiPhotoActive", photoService.aiActive());
        model.addAttribute("visionActive", photoService.visionActive());
        model.addAttribute("aiAgreement", photoService.agreement());
        model.addAttribute("checklist", RoomPhotoCheckService.CHECKLIST);
        model.addAttribute("maxPhotos", RoomPhotoCheckService.MAX_PHOTOS);
        model.addAttribute("aiAutoPass", housekeepingService.aiAutoPass());
        model.addAttribute("aiMinScore", housekeepingService.aiMinScore());
        return "admin/housekeeping/index";
    }

    // Chia cac phong cho don chua giao cho nhung nguoi dang trong ca (it viec nhan truoc)
    @PostMapping("/auto-assign")
    public String autoAssign(@AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        try {
            int n = housekeepingService.autoAssign(staffName(user), java.time.LocalDateTime.now());
            redirectAttributes.addFlashAttribute("successMessage", "Đã chia " + n + " phòng cho nhân viên đang trong ca");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return back(false);
    }

    // Nguoi duoc giao bam "Nhan kiem" - dang len phong
    @PostMapping("/room-checks/{bookingId}/accept")
    public String acceptRoomCheck(@PathVariable Long bookingId, @RequestParam(defaultValue = "false") boolean mine,
                                  @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.acceptRoomCheck(bookingId, staff(user)), "Đã nhận kiểm - lễ tân biết bạn đang lên phòng",
                redirectAttributes, mine);
    }

    // Doi nguoi kiem phong truoc khi tra (yeu cau dang cho)
    @PostMapping("/room-checks/{bookingId}/assign")
    public String assignRoomCheck(@PathVariable Long bookingId, @RequestParam(required = false) Long assigneeId,
                                  @RequestParam(required = false) String back,
                                  @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        String view = run(() -> housekeepingService.assignRoomCheck(bookingId, assigneeId, staffName(user)),
                "Đã đổi người kiểm phòng", redirectAttributes, false);
        return "checkout".equals(back) ? "redirect:/admin/bookings/" + bookingId + "/check-out#kiem-phong" : view;
    }

    @PostMapping("/{roomId}/assign")
    public String assign(@PathVariable Long roomId, @RequestParam(required = false) Long assigneeId,
                         @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.assign(roomId, assigneeId, staffName(user)),
                assigneeId != null ? "Đã giao phòng" : "Đã bỏ giao phòng", redirectAttributes, false);
    }

    @PostMapping("/{roomId}/start")
    public String start(@PathVariable Long roomId, @RequestParam(defaultValue = "false") boolean mine,
                        @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.start(roomId, staff(user)), "Đã nhận dọn phòng", redirectAttributes, mine);
    }

    @PostMapping("/{roomId}/release")
    public String release(@PathVariable Long roomId, @RequestParam(defaultValue = "false") boolean mine,
                          RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.release(roomId), "Đã trả phòng về danh sách chờ dọn", redirectAttributes, mine);
    }

    // Bao don xong, co the kem 1-4 anh: AI cham anh truoc. AI thay loi -> chua chuyen, hien loi tren the phong de nhan vien
    // sua roi chup lai; bam "Van bao xong" (force) thi chuyen tiep, nguoi kiem van thay canh bao cua AI
    @PostMapping("/{roomId}/finish")
    public String finish(@PathVariable Long roomId, @RequestParam(defaultValue = "false") boolean mine,
                         @RequestParam(value = "photos", required = false) List<MultipartFile> photos,
                         @RequestParam(defaultValue = "false") boolean force,
                         @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        String anchor = "#phong-" + roomId;
        try {
            RoomPhotoCheck check = null;
            if (photos != null && photos.stream().anyMatch(f -> f != null && !f.isEmpty())) {
                check = photoService.check(roomId, photos, staffName(user));
                if (check.hasIssues() && !force) {
                    redirectAttributes.addFlashAttribute("errorMessage", check.getVerdict() == RoomPhotoCheck.Verdict.PRIVACY
                            ? check.getSummary()
                            : check.isNotRoomPhoto() ? "Ảnh gửi lên không phải ảnh phòng - hãy chụp lại phòng "
                                    + check.getRoom().getRoomNumber() + ", thấy rõ giường và phòng tắm"
                            : check.isOnDevice() ? "KHÔNG ĐẠT (chấm trên máy, không cần mạng): " + String.join("; ", check.fixList())
                            : "AI thấy phòng " + check.getRoom().getRoomNumber() + " còn chỗ cần làm lại - xem ngay trên thẻ phòng, sửa xong chụp lại");
                    return back(mine) + anchor;
                }
            }
            if (force) {
                photoService.markSentAnyway(roomId);
            }
            // Bam bao xong khong kem anh sau 1 lan anh chua dat -> van tinh theo lan anh do
            boolean needHuman = RoomPhotoCheckService.needsHumanCheck(check != null ? check : photoService.currentFor(roomId));
            boolean ready = housekeepingService.finish(roomId, staff(user), needHuman);
            String msg = ready ? "Phòng đã sạch, sẵn sàng đón khách" : "Đã báo dọn xong - chờ lễ tân kiểm phòng";
            int minScore = housekeepingService.aiMinScore();
            // AI cham dat + du dieu kien -> tu duyet: phong sach ngay, san sang don khach moi (khong cho le tan kiem)
            if (!ready && check != null && !force && housekeepingService.aiAutoPass()
                    && RoomPhotoCheckService.autoPassEligible(check, minScore)) {
                housekeepingService.pass(roomId, RoomPhotoCheckService.AUTO_INSPECTOR);
                photoService.markAutoPassed(check);
                ready = true;
                msg = "AI chấm đạt " + check.getScore() + "/100 - phòng " + check.getRoom().getRoomNumber()
                        + " đã sạch, sẵn sàng đón khách mới";
            } else if (check != null && check.isOnDevice()) {
                msg += " · ĐẠT sơ bộ (chấm trên máy, không cần mạng): " + check.visionReport().goodWords();
            } else if (check != null && check.getVerdict() == RoomPhotoCheck.Verdict.PASS) {
                msg += " · AI chấm ảnh: đạt" + (check.getScore() != null ? " (" + check.getScore() + "/100)" : "");
                String why = !ready && housekeepingService.aiAutoPass() ? RoomPhotoCheckService.autoPassBlocker(check, minScore) : null;
                if (why != null) {
                    msg += ", chưa tự duyệt vì " + why;
                }
            } else if (check != null && check.getVerdict() == RoomPhotoCheck.Verdict.UNSURE) {
                msg += " · AI chưa kết luận được từ ảnh, lễ tân sẽ xem ảnh";
            } else if (check != null && check.getVerdict() == RoomPhotoCheck.Verdict.NOT_RUN) {
                msg += " · AI đang tắt hoặc tạm lỗi, chưa chấm được ảnh";
            }
            if (ready) {
                photoService.linkLatestLog(roomId);
            }
            redirectAttributes.addFlashAttribute("successMessage", msg);
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return back(mine) + anchor;
        }
        return back(mine);
    }

    @PostMapping("/{roomId}/inspect/pass")
    public String pass(@PathVariable Long roomId, @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> {
            housekeepingService.pass(roomId, staffName(user));
            photoService.recordDecision(roomId, RoomPhotoCheck.Decision.PASSED, staffName(user));
            photoService.linkLatestLog(roomId);
        }, "Kiểm đạt - phòng đã sạch", redirectAttributes, false);
    }

    @PostMapping("/{roomId}/inspect/fail")
    public String fail(@PathVariable Long roomId, @RequestParam(required = false) String note,
                       @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> {
            housekeepingService.fail(roomId, note, staffName(user));
            photoService.recordDecision(roomId, RoomPhotoCheck.Decision.FAILED, staffName(user));
            photoService.linkLatestLog(roomId);
        }, "Đã trả phòng cho buồng phòng làm lại", redirectAttributes, false);
    }

    // Kiem phong truoc khi tra: nhan vien buong phong bao co / khong co do mat, hu hong
    @PostMapping("/room-checks/{bookingId}")
    public String reportRoomCheck(@PathVariable Long bookingId, @RequestParam(defaultValue = "false") boolean issue,
                                  @RequestParam(required = false) String note, @RequestParam(defaultValue = "false") boolean mine,
                                  @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.reportRoomCheck(bookingId, issue, note, staff(user)),
                "Đã báo kết quả kiểm phòng cho lễ tân", redirectAttributes, mine);
    }

    // Thong ke nang suat / chat luong buong phong theo ngay / thang / nam (mac dinh thang nay);
    // link cu ?from=&to= (khoang ngay) van dung duoc
    @GetMapping("/stats")
    public String stats(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                        @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to,
                        Model model) {
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, LocalDate.now());
        LocalDate f = period.from();
        LocalDate t = period.to();
        if (ky == null && (from != null || to != null)) {
            t = to != null ? to : LocalDate.now();
            f = from != null ? from : t.minusDays(29);
            if (f.isAfter(t)) {
                LocalDate x = f;
                f = t;
                t = x;
            }
            model.addAttribute("rangeLabel", f.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " – "
                    + t.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        }
        model.addAttribute("period", period);
        model.addAttribute("from", f);
        model.addAttribute("to", t);
        model.addAttribute("stats", housekeepingService.stats(f, t));
        return "admin/housekeeping/stats";
    }

    // Do chinh xac AI cham anh phong (le tan, quan ly): so voi quyet dinh nguoi kiem, theo ngay / thang / nam,
    // kem danh sach cac luot AI da cham (anh, diem, ket luan) loc theo ket qua
    @GetMapping("/ai-accuracy")
    public String aiAccuracy(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                             @RequestParam(required = false) String kq, @RequestParam(defaultValue = "1") int page, Model model) {
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, LocalDate.now());
        String filter = com.hotel.service.AiAccuracyReport.normalizeFilter(kq);
        com.hotel.service.AiAccuracyReport report = photoService.accuracy(period, filter);
        model.addAttribute("period", period);
        model.addAttribute("r", report);
        model.addAttribute("kq", filter);
        model.addAttribute("pager", com.hotel.util.Pager.of(report.rows(), page, 12));
        model.addAttribute("aiActive", photoService.aiActive());
        model.addAttribute("aiAutoPass", housekeepingService.aiAutoPass());
        model.addAttribute("aiMinScore", housekeepingService.aiMinScore());
        java.util.Map<String, String> filterUrls = new java.util.LinkedHashMap<>();
        for (String f : com.hotel.service.AiAccuracyReport.FILTERS) {
            org.springframework.web.util.UriComponentsBuilder u = org.springframework.web.util.UriComponentsBuilder.fromPath("/admin/housekeeping/ai-accuracy")
                    .queryParam("ky", period.grain().getParam()).queryParam("ngay", period.value());
            if (!f.isEmpty()) {
                u.queryParam("kq", f);
            }
            filterUrls.put(f, u.encode().build().toUriString());
        }
        model.addAttribute("filterUrls", filterUrls);
        return "admin/housekeeping/ai-accuracy";
    }

    // Tu duyet khi AI cham dat (le tan, quan ly)
    @PostMapping("/ai-settings")
    public String aiSettings(@RequestParam(defaultValue = "false") boolean autoPass, @RequestParam(required = false) Integer minScore,
                             RedirectAttributes redirectAttributes) {
        return run(() -> housekeepingService.setAiAutoPass(autoPass, minScore), autoPass
                ? "Đã bật tự duyệt: AI chấm đạt từ " + minScore + " điểm thì phòng sạch ngay"
                : "Đã tắt tự duyệt: phòng AI chấm đạt vẫn chờ lễ tân kiểm", redirectAttributes, false);
    }

    // Lich su don phong: buong phong chi xem luot cua minh; le tan / quan ly xem tat ca, loc theo nguoi / phong / ky / ket qua
    @GetMapping("/history")
    public String history(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                          @RequestParam(required = false) Long staffId, @RequestParam(required = false) String room,
                          @RequestParam(required = false) String kq, @RequestParam(defaultValue = "1") int page,
                          @AuthenticationPrincipal CustomUserDetails user, Model model) {
        boolean housekeeper = user != null && user.getUser().getRole() == UserRole.HOUSEKEEPER;
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, LocalDate.now());
        Long cleanerId = housekeeper ? user.getUser().getId() : staffId;
        String filter = com.hotel.service.HousekeepingHistory.normalizeFilter(kq);
        List<com.hotel.entity.HousekeepingLog> logs = housekeepingService.history(period.from(), period.to(), cleanerId, room);
        java.util.Map<Long, RoomPhotoCheck> checks = photoService.byLogIds(logs.stream().map(com.hotel.entity.HousekeepingLog::getId).toList());
        com.hotel.service.HousekeepingHistory view = com.hotel.service.HousekeepingHistory.build(logs, checks, period, filter, LocalDate.now());
        model.addAttribute("period", period);
        model.addAttribute("view", view);
        model.addAttribute("pager", com.hotel.util.Pager.of(view.days(), page, 7));
        model.addAttribute("checks", checks);
        model.addAttribute("kq", filter);
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("isHousekeeper", housekeeper);
        model.addAttribute("housekeepers", housekeepingService.housekeepers());
        model.addAttribute("staffId", cleanerId);
        model.addAttribute("staffName", housekeeper ? user.getUser().getFullName()
                : housekeepingService.housekeepers().stream().filter(h -> h.getId().equals(staffId)).map(User::getFullName).findFirst().orElse(null));
        model.addAttribute("room", room == null || room.isBlank() ? null : room.trim());
        // Duong dan cho bo chon ky / bo loc ket qua giu nguyen cac bo loc con lai
        model.addAttribute("historyPath", historyUrl(housekeeper ? null : staffId, room, filter, null));
        java.util.Map<String, String> filterUrls = new java.util.LinkedHashMap<>();
        for (String f : com.hotel.service.HousekeepingHistory.FILTERS) {
            filterUrls.put(f, historyUrl(housekeeper ? null : staffId, room, f, period));
        }
        model.addAttribute("filterUrls", filterUrls);
        return "admin/housekeeping/history";
    }

    private static String historyUrl(Long staffId, String room, String filter, com.hotel.util.ReportPeriod period) {
        org.springframework.web.util.UriComponentsBuilder path = org.springframework.web.util.UriComponentsBuilder.fromPath("/admin/housekeeping/history");
        if (period != null) {
            path.queryParam("ky", period.grain().getParam()).queryParam("ngay", period.value());
        }
        if (staffId != null) {
            path.queryParam("staffId", staffId);
        }
        if (room != null && !room.isBlank()) {
            path.queryParam("room", room.trim());
        }
        if (filter != null && !filter.isEmpty()) {
            path.queryParam("kq", filter);
        }
        return path.encode().build().toUriString();
    }

    @PostMapping("/settings")
    public String settings(@RequestParam(defaultValue = "false") boolean inspectionRequired, RedirectAttributes redirectAttributes) {
        housekeepingService.setInspectionRequired(inspectionRequired);
        redirectAttributes.addFlashAttribute("successMessage", inspectionRequired
                ? "Đã bật kiểm phòng: buồng phòng dọn xong phải chờ lễ tân kiểm" : "Đã tắt kiểm phòng");
        return back(false);
    }

    private static User staff(CustomUserDetails user) {
        return user != null ? user.getUser() : null;
    }

    private static String staffName(CustomUserDetails user) {
        return user != null ? user.getUser().getFullName() : null;
    }

    private static String back(boolean mine) {
        return mine ? "redirect:/admin/housekeeping?mine=true" : "redirect:/admin/housekeeping";
    }

    private static String run(Runnable action, String success, RedirectAttributes redirectAttributes, boolean mine) {
        try {
            action.run();
            redirectAttributes.addFlashAttribute("successMessage", success);
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return back(mine);
    }
}

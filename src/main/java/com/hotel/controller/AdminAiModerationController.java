package com.hotel.controller;

import com.hotel.entity.BannedWord;
import com.hotel.exception.BusinessException;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.ModerationQueueService;
import com.hotel.service.ai.AiModerationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

// Kiem duyet AI (chi ADMIN - SecurityConfig): hang cho duyet (noi dung AI giu lai), thong ke + chi phi hom nay,
// thu 1 noi dung qua ca 2 lop, quet lai noi dung da dang, goi y tu cam tu nhung gi AI bat duoc, nhat ky gan day
@Controller
@RequestMapping("/admin/ai-moderation")
public class AdminAiModerationController {

    private final ModerationQueueService queue;
    private final AiModerationService moderation;

    public AdminAiModerationController(ModerationQueueService queue, AiModerationService moderation) {
        this.queue = queue;
        this.moderation = moderation;
    }

    @GetMapping
    public String page(Model model) {
        model.addAttribute("stats", moderation.stats());
        model.addAttribute("heldReviews", queue.heldReviews());
        model.addAttribute("heldComments", queue.heldComments());
        model.addAttribute("suggestions", moderation.suggestedTerms());
        model.addAttribute("logs", moderation.recent());
        return "admin/ai-moderation/index";
    }

    @PostMapping("/test")
    public String test(@RequestParam(required = false) String text, RedirectAttributes ra) {
        if (text == null || text.isBlank()) {
            return "redirect:/admin/ai-moderation#thu";
        }
        String t = text.length() > 1000 ? text.substring(0, 1000) : text;
        ra.addFlashAttribute("test", t);
        ra.addFlashAttribute("testResult", queue.test(t));
        return "redirect:/admin/ai-moderation#thu";
    }

    @PostMapping("/scan")
    public String scan(RedirectAttributes ra) {
        try {
            ModerationQueueService.ScanResult r = queue.scan();
            ra.addFlashAttribute("successMessage", "Đã quét " + r.checked() + " nội dung (bỏ qua " + r.skipped()
                    + " đã kiểm trước đó) - ẩn và đưa vào hàng chờ " + r.hidden() + " nội dung");
        } catch (BusinessException ex) {
            ra.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/ai-moderation#cho-duyet";
    }

    @PostMapping("/reviews/{id}/approve")
    public String approveReview(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> queue.approveReview(id), "Đã duyệt - đánh giá hiện lại và khách được cộng điểm thưởng", ra);
    }

    @PostMapping("/reviews/{id}/reject")
    public String rejectReview(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> queue.rejectReview(id), "Đã giữ ẩn đánh giá", ra);
    }

    @PostMapping("/comments/{id}/approve")
    public String approveComment(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> queue.approveComment(id), "Đã duyệt - bình luận hiện lại", ra);
    }

    @PostMapping("/comments/{id}/reject")
    public String rejectComment(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> queue.rejectComment(id), "Đã giữ ẩn bình luận", ra);
    }

    @PostMapping("/terms")
    public String addTerm(@RequestParam String term, @AuthenticationPrincipal CustomUserDetails currentUser, RedirectAttributes ra) {
        try {
            BannedWord w = queue.addSuggestedTerm(term, currentUser.getUser().getFullName());
            ra.addFlashAttribute("successMessage", "Đã thêm «" + w.getWord() + "» vào từ cấm - lần sau bộ lọc chặn ngay, không cần gọi AI");
        } catch (BusinessException ex) {
            ra.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/ai-moderation#goi-y";
    }

    private static String run(Runnable action, String success, RedirectAttributes ra) {
        try {
            action.run();
            ra.addFlashAttribute("successMessage", success);
        } catch (BusinessException ex) {
            ra.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/ai-moderation#cho-duyet";
    }
}

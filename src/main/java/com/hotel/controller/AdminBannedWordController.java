package com.hotel.controller;

import com.hotel.entity.BannedWord;
import com.hotel.exception.BusinessException;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.BannedWordService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;

// Tu cam o danh gia + binh luan (chi ADMIN - SecurityConfig): them tu / cum tu, bo chan tu co san bi chan nham,
// thu 1 noi dung, quet danh gia + binh luan dang hien co chua tu cam roi an ngay
@Controller
@RequestMapping("/admin/banned-words")
public class AdminBannedWordController {

    private final BannedWordService service;

    public AdminBannedWordController(BannedWordService service) {
        this.service = service;
    }

    @GetMapping
    public String page(@RequestParam(required = false) String test, Model model) {
        model.addAttribute("customWords", service.custom(BannedWord.Kind.BLOCK));
        model.addAttribute("builtin", service.builtin());
        model.addAttribute("hits", service.scanVisible());
        model.addAttribute("wordMax", BannedWordService.WORD_MAX);
        if (test != null && !test.isBlank()) {
            model.addAttribute("test", test);
            model.addAttribute("testResult", service.test(test));
        }
        return "admin/banned-words/index";
    }

    // Them tu cam. Trung chu thuong tren trang ma chua xac nhan -> quay lai form, hien cac cho trung + o xac nhan
    @PostMapping
    public String add(@RequestParam(required = false) String word, @RequestParam(required = false) String note,
                      @RequestParam(defaultValue = "false") boolean alsoUnaccented,
                      @RequestParam(defaultValue = "false") boolean confirm,
                      @AuthenticationPrincipal CustomUserDetails currentUser, RedirectAttributes ra) {
        try {
            if (!confirm) {
                List<String> clash = service.collisions(word, alsoUnaccented);
                if (!clash.isEmpty()) {
                    ra.addFlashAttribute("clash", clash);
                    ra.addFlashAttribute("form", Map.of("word", word, "note", note == null ? "" : note,
                            "alsoUnaccented", alsoUnaccented));
                    return "redirect:/admin/banned-words#them-tu";
                }
            }
            BannedWord w = service.add(word, note, alsoUnaccented, currentUser.getUser().getFullName());
            ra.addFlashAttribute("successMessage", "Đã chặn «" + w.getWord() + "» ở đánh giá và bình luận");
        } catch (BusinessException ex) {
            ra.addFlashAttribute("errorMessage", ex.getMessage());
            ra.addFlashAttribute("form", Map.of("word", word == null ? "" : word, "note", note == null ? "" : note,
                    "alsoUnaccented", alsoUnaccented));
        }
        return "redirect:/admin/banned-words#them-tu";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> service.delete(id), "Đã xóa khỏi danh sách", ra, "#da-them");
    }

    @PostMapping("/allow")
    public String allow(@RequestParam String text, @AuthenticationPrincipal CustomUserDetails currentUser, RedirectAttributes ra) {
        return run(() -> service.allowBuiltin(text, currentUser.getUser().getFullName()),
                "Đã bỏ chặn «" + text + "»", ra, "#co-san");
    }

    @PostMapping("/hide-review/{id}")
    public String hideReview(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> service.hideReview(id), "Đã ẩn đánh giá (điểm thưởng của đánh giá được thu hồi)", ra, "#da-dang");
    }

    @PostMapping("/hide-comment/{id}")
    public String hideComment(@PathVariable Long id, RedirectAttributes ra) {
        return run(() -> service.hideComment(id), "Đã ẩn bình luận", ra, "#da-dang");
    }

    private static String run(Runnable action, String success, RedirectAttributes ra, String anchor) {
        try {
            action.run();
            ra.addFlashAttribute("successMessage", success);
        } catch (BusinessException ex) {
            ra.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/banned-words" + anchor;
    }
}

package com.hotel.service;

import com.hotel.entity.AiModerationLog;
import com.hotel.entity.BannedWord;
import com.hotel.entity.Review;
import com.hotel.entity.ReviewComment;
import com.hotel.exception.BusinessException;
import com.hotel.repository.AiModerationLogRepository;
import com.hotel.repository.ReviewCommentRepository;
import com.hotel.repository.ReviewRepository;
import com.hotel.service.ai.AiModerationService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// Hang cho duyet cua kiem duyet AI (trang /admin/ai-moderation): danh gia / binh luan AI giu lai (an, co aiFlag),
// quan tri Duyet (hien + cong diem thuong) hoac Giu an; quet lai noi dung da dang bang AI; them tu AI goi y vao tu cam
@Service
public class ModerationQueueService {

    public static final int SCAN_MAX = 40;

    public record ScanResult(int checked, int skipped, int hidden) {
    }

    public record TestResult(SpamTextFilter.Verdict ruleVerdict, AiModerationService.Outcome ai) {
    }

    private final ReviewRepository reviewRepository;
    private final ReviewCommentRepository commentRepository;
    private final AiModerationLogRepository logRepository;
    private final ReviewService reviewService;
    private final ReviewSocialService socialService;
    private final AiModerationService moderation;
    private final BannedWordService bannedWordService;

    public ModerationQueueService(ReviewRepository reviewRepository, ReviewCommentRepository commentRepository,
                                  AiModerationLogRepository logRepository, ReviewService reviewService,
                                  ReviewSocialService socialService, AiModerationService moderation,
                                  BannedWordService bannedWordService) {
        this.reviewRepository = reviewRepository;
        this.commentRepository = commentRepository;
        this.logRepository = logRepository;
        this.reviewService = reviewService;
        this.socialService = socialService;
        this.moderation = moderation;
        this.bannedWordService = bannedWordService;
    }

    @Transactional(readOnly = true)
    public List<Review> heldReviews() {
        List<Review> list = reviewRepository.findByAiFlagIsNotNullOrderByCreatedAtDesc();
        // Nap ten khach + ma don trong transaction (trang hien)
        list.forEach(r -> {
            r.getCustomer().getFullName();
            r.getBooking().getCode();
        });
        return list;
    }

    @Transactional(readOnly = true)
    public List<ReviewComment> heldComments() {
        List<ReviewComment> list = commentRepository.findByAiFlagIsNotNullOrderByCreatedAtDesc();
        list.forEach(c -> {
            c.getUser().getFullName();
            c.getReview().getId();
        });
        return list;
    }

    public long heldCount() {
        return reviewRepository.countByAiFlagIsNotNull() + commentRepository.countByAiFlagIsNotNull();
    }

    // Duyet: hien danh gia (toggleHidden cong diem thuong + xoa aiFlag)
    @Transactional
    public void approveReview(Long id) {
        Review r = review(id);
        if (r.isHidden()) {
            reviewService.toggleHidden(id);
        } else {
            r.setAiFlag(null);
            reviewRepository.save(r);
        }
    }

    // Giu an: chi bo khoi hang cho (khong cong diem)
    @Transactional
    public void rejectReview(Long id) {
        Review r = review(id);
        r.setAiFlag(null);
        if (!r.isHidden()) {
            reviewService.toggleHidden(id);
        } else {
            reviewRepository.save(r);
        }
    }

    @Transactional
    public void approveComment(Long id) {
        ReviewComment c = comment(id);
        if (c.isHidden()) {
            socialService.toggleCommentHidden(id);
        } else {
            c.setAiFlag(null);
            commentRepository.save(c);
        }
    }

    @Transactional
    public void rejectComment(Long id) {
        ReviewComment c = comment(id);
        c.setHidden(true);
        c.setAiFlag(null);
        commentRepository.save(c);
    }

    // Quet lai bang AI cac danh gia + binh luan dang hien moi nhat (toi da SCAN_MAX moi lan, bo qua noi dung da kiem).
    // AI cho la vi pham / nghi ngo -> an ngay (thu hoi diem thuong) va dua vao hang cho duyet de quan tri quyet.
    // Khong boc transaction ca vong lap: moi lan goi AI mat ~1 giay
    public ScanResult scan() {
        if (!moderation.active()) {
            throw new BusinessException("Chưa bật AI: cần đặt ANTHROPIC_API_KEY để quét bằng AI");
        }
        int checked = 0, skipped = 0, hidden = 0;
        for (Review r : reviewRepository.findVisibleWithComment(PageRequest.of(0, SCAN_MAX))) {
            if (checked >= SCAN_MAX) {
                break;
            }
            if (logRepository.existsByContentAndStatus(r.getComment().trim(), AiModerationLog.Status.AI)) {
                skipped++;
                continue;
            }
            checked++;
            AiModerationService.Outcome o = moderation.check(r.getComment(), AiModerationLog.Source.SCAN, r.getRating());
            if (o.blocked() || o.held()) {
                reviewService.toggleHidden(r.getId());
                Review fresh = review(r.getId());
                fresh.setAiFlag(o.flag());
                reviewRepository.save(fresh);
                hidden++;
            }
        }
        for (ReviewComment c : commentRepository.findVisibleNewest(PageRequest.of(0, SCAN_MAX))) {
            if (checked >= SCAN_MAX) {
                break;
            }
            if (logRepository.existsByContentAndStatus(c.getContent().trim(), AiModerationLog.Status.AI)) {
                skipped++;
                continue;
            }
            checked++;
            AiModerationService.Outcome o = moderation.check(c.getContent(), AiModerationLog.Source.SCAN, null);
            if (o.blocked() || o.held()) {
                ReviewComment fresh = comment(c.getId());
                fresh.setHidden(true);
                fresh.setAiFlag(o.flag());
                commentRepository.save(fresh);
                hidden++;
            }
        }
        return new ScanResult(checked, skipped, hidden);
    }

    // Thu 1 noi dung: ca bo loc luat lan AI (bo qua cache de thay ket qua moi)
    public TestResult test(String text) {
        SpamTextFilter.Verdict rule = SpamTextFilter.check(text);
        AiModerationService.Outcome ai = rule == SpamTextFilter.Verdict.OK && moderation.active()
                ? moderation.check(text, AiModerationLog.Source.TEST, null, true) : null;
        return new TestResult(rule, ai);
    }

    // Them tu AI goi y vao tu cam: tu do bo loc luat chan luon (mien phi, khong can goi AI nua)
    public BannedWord addSuggestedTerm(String term, String actor) {
        return bannedWordService.add(term, "AI gợi ý", false, actor);
    }

    private Review review(Long id) {
        return reviewRepository.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy đánh giá"));
    }

    private ReviewComment comment(Long id) {
        return commentRepository.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy bình luận"));
    }
}

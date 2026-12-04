package com.hotel.service;

import com.hotel.entity.AiModerationLog;
import com.hotel.entity.Review;
import com.hotel.entity.ReviewComment;
import com.hotel.entity.ReviewLike;
import com.hotel.entity.ReviewShare;
import com.hotel.entity.User;
import com.hotel.exception.BusinessException;
import com.hotel.repository.ReviewCommentRepository;
import com.hotel.repository.ReviewLikeRepository;
import com.hotel.repository.ReviewRepository;
import com.hotel.repository.ReviewShareRepository;
import com.hotel.service.ai.AiModerationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Tuong tac voi danh gia cua khach: tha tim, binh luan, chia se (dem luot) + thong ke cho quan tri
@Service
public class ReviewSocialService {

    public static final int COMMENT_MAX = 500;
    // Chong spam: toi da 10 binh luan / nguoi / gio
    static final int COMMENTS_PER_HOUR = 10;
    // Chong spam: 2 binh luan lien nhau cua 1 nguoi cach it nhat 15 giay
    static final int COMMENT_GAP_SECONDS = 15;
    private static final Set<String> CHANNELS = Set.of("link", "facebook", "zalo", "native");

    // Tuong tac cua 1 danh gia voi nguoi dang xem
    public record Stats(long likes, long comments, boolean liked) {
    }

    private final ReviewRepository reviewRepository;
    private final ReviewLikeRepository likeRepository;
    private final ReviewCommentRepository commentRepository;
    private final ReviewShareRepository shareRepository;
    private AiModerationService moderation;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setModeration(AiModerationService moderation) {
        this.moderation = moderation;
    }

    public ReviewSocialService(ReviewRepository reviewRepository, ReviewLikeRepository likeRepository,
                               ReviewCommentRepository commentRepository, ReviewShareRepository shareRepository) {
        this.reviewRepository = reviewRepository;
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.shareRepository = shareRepository;
    }

    // Danh gia dang hien (an thi coi nhu khong ton tai voi khach)
    public Review visibleReview(Long id) {
        Review r = reviewRepository.findById(id).orElseThrow(() -> BusinessException.of("err.reviewNotFound"));
        if (r.isHidden()) {
            throw BusinessException.of("err.reviewNotFound");
        }
        return r;
    }

    @Transactional
    public Stats toggleLike(Long reviewId, User user) {
        Review r = visibleReview(reviewId);
        var existing = likeRepository.findByReviewIdAndUserId(reviewId, user.getId());
        boolean liked;
        if (existing.isPresent()) {
            likeRepository.delete(existing.get());
            liked = false;
        } else {
            likeRepository.save(ReviewLike.builder().review(r).user(user).createdAt(LocalDateTime.now()).build());
            liked = true;
        }
        likeRepository.flush();
        return new Stats(likeRepository.countByReviewId(reviewId), countComments(List.of(reviewId)).getOrDefault(reviewId, 0L), liked);
    }

    @Transactional
    public ReviewComment comment(Long reviewId, User user, String content) {
        Review r = visibleReview(reviewId);
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw BusinessException.of("err.commentEmpty");
        }
        if (text.length() > COMMENT_MAX) {
            throw BusinessException.of("err.commentTooLong", COMMENT_MAX);
        }
        if (commentRepository.countByUserIdAndCreatedAtAfter(user.getId(), LocalDateTime.now().minusHours(1)) >= COMMENTS_PER_HOUR) {
            throw BusinessException.of("err.commentTooMany");
        }
        if (commentRepository.countByUserIdAndCreatedAtAfter(user.getId(), LocalDateTime.now().minusSeconds(COMMENT_GAP_SECONDS)) > 0) {
            throw BusinessException.of("err.commentTooFast", COMMENT_GAP_SECONDS);
        }
        // Gui lai y het 1 binh luan da co o danh gia nay
        String norm = ChatRoomQuery.normalize(text);
        if (!norm.isEmpty() && commentRepository.findByReviewIdAndUserId(reviewId, user.getId()).stream()
                .anyMatch(c -> ChatRoomQuery.normalize(c.getContent()).equals(norm))) {
            throw BusinessException.of("err.commentDuplicate");
        }
        ReviewService.rejectSpam(text);
        // Lop 2: AI doc ngu canh. BLOCK -> tu choi; HOLD -> luu nhung an cho quan tri duyet (isHidden() = true)
        AiModerationService.Outcome ai = moderation == null ? null
                : moderation.check(text, AiModerationLog.Source.COMMENT, null);
        ReviewService.rejectAi(ai);
        ReviewComment c = ReviewComment.builder().review(r).user(user).content(text)
                .createdAt(LocalDateTime.now()).build();
        if (ai != null && ai.held()) {
            c.setHidden(true);
            c.setAiFlag(ai.flag());
        }
        return commentRepository.save(c);
    }

    // Nguoi viet tu xoa binh luan cua minh
    @Transactional
    public Long deleteOwnComment(Long commentId, User user) {
        ReviewComment c = commentRepository.findById(commentId).orElseThrow(() -> BusinessException.of("err.commentNotFound"));
        if (user == null || c.getUser() == null || !c.getUser().getId().equals(user.getId())) {
            throw BusinessException.of("err.commentNotFound");
        }
        Long reviewId = c.getReview().getId();
        commentRepository.delete(c);
        return reviewId;
    }

    // Quan tri an / hien binh luan
    @Transactional
    public ReviewComment toggleCommentHidden(Long commentId) {
        ReviewComment c = commentRepository.findById(commentId).orElseThrow(() -> BusinessException.of("err.commentNotFound"));
        c.setHidden(!c.isHidden());
        c.setAiFlag(null);
        return commentRepository.save(c);
    }

    @Transactional
    public void share(Long reviewId, String channel) {
        Review r = visibleReview(reviewId);
        shareRepository.save(ReviewShare.builder().review(r).channel(channel != null && CHANNELS.contains(channel) ? channel : "link")
                .createdAt(LocalDateTime.now()).build());
    }

    public List<ReviewComment> visibleComments(Long reviewId) {
        return commentRepository.findByReviewIdOrderByCreatedAtAsc(reviewId).stream().filter(c -> !c.isHidden()).toList();
    }

    // Moi binh luan (ca da an) cua cac danh gia - cho trang quan tri
    public Map<Long, List<ReviewComment>> allComments(Collection<Long> reviewIds) {
        Map<Long, List<ReviewComment>> out = new HashMap<>();
        if (reviewIds.isEmpty()) {
            return out;
        }
        commentRepository.findByReviewIdInOrderByCreatedAtAsc(reviewIds)
                .forEach(c -> out.computeIfAbsent(c.getReview().getId(), k -> new ArrayList<>()).add(c));
        return out;
    }

    // Tuong tac cua nhieu danh gia 1 lan (tranh N+1) - user null = khach chua dang nhap
    public Map<Long, Stats> stats(Collection<Review> reviews, User viewer) {
        List<Long> ids = reviews.stream().map(Review::getId).distinct().toList();
        Map<Long, Stats> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        Map<Long, Long> likes = toMap(likeRepository.countByReviewIds(ids));
        Map<Long, Long> comments = countComments(ids);
        Set<Long> liked = viewer == null ? Set.of() : new HashSet<>(likeRepository.likedAmong(viewer.getId(), ids));
        for (Long id : ids) {
            out.put(id, new Stats(likes.getOrDefault(id, 0L), comments.getOrDefault(id, 0L), liked.contains(id)));
        }
        return out;
    }

    public Stats stats(Review review, User viewer) {
        return stats(List.of(review), viewer).get(review.getId());
    }

    private Map<Long, Long> countComments(List<Long> ids) {
        return toMap(commentRepository.countVisibleByReviewIds(ids));
    }

    private static Map<Long, Long> toMap(List<Object[]> rows) {
        Map<Long, Long> m = new HashMap<>();
        for (Object[] r : rows) {
            m.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
        }
        return m;
    }

    // ===== Thong ke cho quan tri =====

    // Tuong tac 30 ngay: tong so ky nay + ky truoc (de so sanh), so theo ngay (cot = tim, duong = binh luan / chia se),
    // danh gia noi bat TRONG KY (khong phai moi thoi gian), kenh chia se, binh luan moi (de kiem duyet)
    public record Engagement(int days, long likes, long comments, long shares,
                             long prevLikes, long prevComments, long prevShares, List<String> labels,
                             List<Long> dayLikes, List<Long> dayComments, List<Long> dayShares,
                             Map<String, Long> shareChannels, List<Top> top, List<ReviewComment> latestComments) {
        public long total() {
            return likes + comments + shares;
        }

        public long prevTotal() {
            return prevLikes + prevComments + prevShares;
        }

        // % thay doi so voi ky truoc; null khi ky truoc = 0 (khong so sanh duoc)
        public Integer change(long now, long prev) {
            return prev == 0 ? null : (int) Math.round((now - prev) * 100.0 / prev);
        }

        public long maxTop() {
            return top.stream().mapToLong(Top::total).max().orElse(1);
        }
    }

    public record Top(Review review, long likes, long comments, long shares) {
        public long total() {
            return likes + comments + shares;
        }
    }

    @Transactional(readOnly = true)
    public Engagement engagement(int days, LocalDate today) {
        LocalDate from = today.minusDays(days - 1L);
        List<LocalDateTime[]> cells = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM");
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            cells.add(new LocalDateTime[]{d.atStartOfDay(), d.plusDays(1).atStartOfDay()});
            labels.add(d.format(fmt));
        }
        return engagement(days, from.atStartOfDay(), today.plusDays(1).atStartOfDay(), from.minusDays(days).atStartOfDay(), cells, labels);
    }

    // Theo ky chung: ngay -> o theo gio, thang -> o theo ngay, nam -> o theo thang; so voi ky lien truoc
    @Transactional(readOnly = true)
    public Engagement engagement(com.hotel.util.ReportPeriod period) {
        List<LocalDateTime[]> cells = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        switch (period.grain()) {
            case DAY -> {
                for (int h = 0; h < 24; h++) {
                    LocalDateTime t = period.from().atTime(h, 0);
                    cells.add(new LocalDateTime[]{t, t.plusHours(1)});
                    labels.add(h + "h");
                }
            }
            case MONTH -> {
                for (LocalDate d = period.from(); d.isBefore(period.toExclusive()); d = d.plusDays(1)) {
                    cells.add(new LocalDateTime[]{d.atStartOfDay(), d.plusDays(1).atStartOfDay()});
                    labels.add(d.format(DateTimeFormatter.ofPattern("dd/MM")));
                }
            }
            case YEAR -> {
                for (int m = 1; m <= 12; m++) {
                    LocalDate d = period.from().withMonth(m);
                    cells.add(new LocalDateTime[]{d.atStartOfDay(), d.plusMonths(1).atStartOfDay()});
                    labels.add("T" + m);
                }
            }
        }
        return engagement((int) period.days(), period.from().atStartOfDay(), period.toExclusive().atStartOfDay(),
                period.previous().from().atStartOfDay(), cells, labels);
    }

    private Engagement engagement(int days, LocalDateTime start, LocalDateTime end, LocalDateTime prevStart,
                                  List<LocalDateTime[]> cells, List<String> labels) {
        var allLikes = likeRepository.findByCreatedAtGreaterThanEqual(prevStart).stream().filter(l -> l.getCreatedAt().isBefore(end)).toList();
        var allComments = commentRepository.findByCreatedAtGreaterThanEqual(prevStart).stream().filter(c -> c.getCreatedAt().isBefore(end)).toList();
        var allShares = shareRepository.findByCreatedAtGreaterThanEqual(prevStart).stream().filter(x -> x.getCreatedAt().isBefore(end)).toList();
        var likes = allLikes.stream().filter(l -> !l.getCreatedAt().isBefore(start)).toList();
        var comments = allComments.stream().filter(c -> !c.getCreatedAt().isBefore(start)).toList();
        var shares = allShares.stream().filter(x -> !x.getCreatedAt().isBefore(start)).toList();

        long[][] perCell = new long[cells.size()][3];
        Map<Long, long[]> perReview = new HashMap<>();
        java.util.function.BiConsumer<LocalDateTime, Integer> put = (t, k) -> {
            for (int i = 0; i < cells.size(); i++) {
                if (!t.isBefore(cells.get(i)[0]) && t.isBefore(cells.get(i)[1])) {
                    perCell[i][k]++;
                    return;
                }
            }
        };
        likes.forEach(l -> {
            put.accept(l.getCreatedAt(), 0);
            perReview.computeIfAbsent(l.getReview().getId(), k -> new long[3])[0]++;
        });
        comments.forEach(c -> {
            put.accept(c.getCreatedAt(), 1);
            perReview.computeIfAbsent(c.getReview().getId(), k -> new long[3])[1]++;
        });
        shares.forEach(x -> {
            put.accept(x.getCreatedAt(), 2);
            perReview.computeIfAbsent(x.getReview().getId(), k -> new long[3])[2]++;
        });
        List<Long> dl = new ArrayList<>();
        List<Long> dc = new ArrayList<>();
        List<Long> ds = new ArrayList<>();
        for (long[] a : perCell) {
            dl.add(a[0]);
            dc.add(a[1]);
            ds.add(a[2]);
        }
        // Kenh chia se trong ky, nhieu nhat truoc
        Map<String, Long> counted = new HashMap<>();
        shares.forEach(x -> counted.merge(x.getChannel() == null ? "link" : x.getChannel(), 1L, Long::sum));
        Map<String, Long> channels = new java.util.LinkedHashMap<>();
        counted.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> channels.put(e.getKey(), e.getValue()));

        // Danh gia duoc tuong tac nhieu nhat TRONG KY (cung khung thoi gian voi bieu do)
        List<Long> topIds = perReview.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<Long, long[]> e) -> e.getValue()[0] + e.getValue()[1] + e.getValue()[2]).reversed()
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .limit(5).map(Map.Entry::getKey).toList();
        Map<Long, Review> reviews = new HashMap<>();
        reviewRepository.findAllById(topIds).forEach(r -> reviews.put(r.getId(), r));
        List<Top> top = topIds.stream().filter(reviews::containsKey)
                .map(id -> new Top(reviews.get(id), perReview.get(id)[0], perReview.get(id)[1], perReview.get(id)[2])).toList();

        long prevL = allLikes.size() - likes.size();
        long prevC = allComments.size() - comments.size();
        long prevS = allShares.size() - shares.size();
        return new Engagement(days, likes.size(), comments.size(), shares.size(), prevL, prevC, prevS, labels, dl, dc, ds,
                channels, top, commentRepository.findTop20ByOrderByCreatedAtDesc());
    }
}

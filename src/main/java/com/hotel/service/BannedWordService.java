package com.hotel.service;

import com.hotel.entity.BannedWord;
import com.hotel.entity.Review;
import com.hotel.entity.ReviewComment;
import com.hotel.exception.BusinessException;
import com.hotel.repository.BannedWordRepository;
import com.hotel.repository.ReviewCommentRepository;
import com.hotel.repository.ReviewRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;

// Tu cam quan tri tu them / bo chan (trang /admin/banned-words, chi ADMIN). Luu DB, nap vao bo loc SpamTextFilter
// moi khi doi (sau khi transaction commit). Truoc khi them, canh bao neu tu trung chu thuong dang dung tren trang
// (vd them "lon" khong dau se chan ca "lớn") - quan tri phai xac nhan moi them duoc
@Service
public class BannedWordService {

    public static final int WORD_MAX = 100;
    public static final int WORDS_PER_ENTRY_MAX = 5;

    // Mot tu co san trong file + trang thai bo chan
    public record Builtin(String section, String text, boolean allowed) {
    }

    // Noi dung dang hien ma chua tu cam: type REVIEW / COMMENT
    public record Hit(String type, Long id, Long reviewId, String author, String content, String matched,
                      LocalDateTime createdAt) {
    }

    // Ket qua thu 1 noi dung
    public record TestResult(SpamTextFilter.Verdict verdict, String matched) {
        public boolean blocked() {
            return verdict != SpamTextFilter.Verdict.OK;
        }
    }

    private final BannedWordRepository repository;
    private final ReviewRepository reviewRepository;
    private final ReviewCommentRepository commentRepository;
    private final ReviewService reviewService;
    private final ReviewSocialService socialService;
    // Cum tu (moi dong van ban cua trang, da tach tu) de do trung chu thuong
    private volatile List<List<String>> corpus;

    public BannedWordService(BannedWordRepository repository, ReviewRepository reviewRepository,
                             ReviewCommentRepository commentRepository, ReviewService reviewService,
                             ReviewSocialService socialService) {
        this.reviewService = reviewService;
        this.socialService = socialService;
        this.repository = repository;
        this.reviewRepository = reviewRepository;
        this.commentRepository = commentRepository;
    }

    @PostConstruct
    public void reload() {
        List<String> accented = new ArrayList<>();
        List<String> plain = new ArrayList<>();
        Set<String> allow = new HashSet<>();
        for (BannedWord w : repository.findAll()) {
            if (w.getKind() == BannedWord.Kind.ALLOW) {
                allow.add(w.getWord());
            } else if (SpamTextFilter.Profanity.hasMarks(w.getWord())) {
                accented.add(w.getWord());
                if (w.isAlsoUnaccented()) {
                    plain.add(w.getWord());
                }
            } else {
                plain.add(w.getWord());
            }
        }
        SpamTextFilter.Profanity.configure(accented, plain, allow);
    }

    // Nap lai bo loc ngay (trong transaction da thay tu moi) va lan nua khi transaction ket thuc
    // (rollback -> tro ve dung trang thai trong DB)
    private void reloadAfterCommit() {
        reload();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    reload();
                }
            });
        } else {
            reload();
        }
    }

    @Transactional(readOnly = true)
    public List<BannedWord> custom(BannedWord.Kind kind) {
        return repository.findAllByOrderByCreatedAtDesc().stream().filter(w -> w.getKind() == kind).toList();
    }

    public List<Builtin> builtin() {
        Set<String> allowed = new HashSet<>();
        repository.findAll().stream().filter(w -> w.getKind() == BannedWord.Kind.ALLOW).forEach(w -> allowed.add(w.getWord()));
        return SpamTextFilter.Profanity.builtin().stream()
                .map(e -> new Builtin(e.section(), e.text(), allowed.contains(e.text()))).toList();
    }

    // Kiem tra dau vao, tra ve dang chuan hoa
    public String validate(String word) {
        String w = SpamTextFilter.Profanity.normalizeEntry(word == null ? "" : word);
        if (w.isEmpty()) {
            throw new BusinessException("Bạn chưa nhập từ cần chặn");
        }
        if (w.length() > WORD_MAX) {
            throw new BusinessException("Từ cấm tối đa " + WORD_MAX + " ký tự");
        }
        if (!w.matches("[\\p{L}\\d ]+")) {
            throw new BusinessException("Từ cấm chỉ gồm chữ, số và dấu cách (không dùng dấu chấm, phẩy, ký hiệu)");
        }
        if (w.split(" ").length > WORDS_PER_ENTRY_MAX) {
            throw new BusinessException("Mỗi mục tối đa " + WORDS_PER_ENTRY_MAX + " từ");
        }
        return w;
    }

    // Chu thuong tren trang trung voi tu sap chan (VD "lon" -> lớn, long, ...). Rong = an toan
    public List<String> collisions(String word, boolean alsoUnaccented) {
        String w = validate(word);
        boolean plain = !SpamTextFilter.Profanity.hasMarks(w) || alsoUnaccented;
        String[] target = (plain ? ChatRoomQuery.stripMarks(w) : w).split(" ");
        Set<String> out = new LinkedHashSet<>();
        for (List<String> line : corpus()) {
            for (int i = 0; i + target.length <= line.size() && out.size() < 6; i++) {
                boolean all = true;
                for (int j = 0; j < target.length && all; j++) {
                    String tok = line.get(i + j);
                    all = (plain ? ChatRoomQuery.stripMarks(tok) : tok).equals(target[j]);
                }
                if (all) {
                    out.add(String.join(" ", line.subList(i, i + target.length)));
                }
            }
        }
        return List.copyOf(out);
    }

    @Transactional
    public BannedWord add(String word, String note, boolean alsoUnaccented, String actor) {
        String w = validate(word);
        // Dang bo chan 1 tu co san -> them lai = chan lai tu do
        Optional<BannedWord> allowed = repository.findByWordAndKind(w, BannedWord.Kind.ALLOW);
        if (allowed.isPresent()) {
            repository.delete(allowed.get());
            reloadAfterCommit();
            return allowed.get();
        }
        if (repository.findByWordAndKind(w, BannedWord.Kind.BLOCK).isPresent()) {
            throw new BusinessException("«" + w + "» đã có trong danh sách từ cấm");
        }
        Optional<String> already = SpamTextFilter.Profanity.find(w);
        if (already.isPresent() && already.get().split(" ").length == w.split(" ").length) {
            throw new BusinessException("«" + w + "» đã bị chặn sẵn (khớp từ «" + already.get() + "»)");
        }
        String n = note == null ? null : note.strip();
        BannedWord saved = repository.save(BannedWord.builder().word(w).kind(BannedWord.Kind.BLOCK)
                .alsoUnaccented(alsoUnaccented && SpamTextFilter.Profanity.hasMarks(w))
                .note(n == null || n.isEmpty() ? null : (n.length() > 200 ? n.substring(0, 200) : n))
                .createdBy(actor).createdAt(LocalDateTime.now()).build());
        reloadAfterCommit();
        return saved;
    }

    // Bo chan 1 tu co san trong file (khi thay chan nham)
    @Transactional
    public void allowBuiltin(String text, String actor) {
        String w = SpamTextFilter.Profanity.normalizeEntry(text == null ? "" : text);
        boolean exists = SpamTextFilter.Profanity.builtin().stream().anyMatch(e -> e.text().equals(w));
        if (!exists) {
            throw new BusinessException("Không có từ «" + w + "» trong danh sách có sẵn");
        }
        if (repository.findByWordAndKind(w, BannedWord.Kind.ALLOW).isEmpty()) {
            repository.save(BannedWord.builder().word(w).kind(BannedWord.Kind.ALLOW).alsoUnaccented(false)
                    .createdBy(actor).createdAt(LocalDateTime.now()).build());
        }
        reloadAfterCommit();
    }

    @Transactional
    public void delete(Long id) {
        BannedWord w = repository.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy từ cấm"));
        repository.delete(w);
        reloadAfterCommit();
    }

    public TestResult test(String text) {
        SpamTextFilter.Verdict v = SpamTextFilter.check(text);
        return new TestResult(v, v == SpamTextFilter.Verdict.PROFANITY ? SpamTextFilter.Profanity.find(text).orElse(null) : null);
    }

    // An (khong dao trang thai: bam lai tren trang cu khong lam hien lai)
    @Transactional
    public void hideReview(Long id) {
        Review r = reviewRepository.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy đánh giá"));
        if (!r.isHidden()) {
            reviewService.toggleHidden(id);
        }
    }

    @Transactional
    public void hideComment(Long id) {
        ReviewComment c = commentRepository.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy bình luận"));
        if (!c.isHidden()) {
            socialService.toggleCommentHidden(id);
        }
    }

    // Danh gia + binh luan dang hien ma chua tu cam (theo danh sach hien tai), moi nhat truoc
    @Transactional(readOnly = true)
    public List<Hit> scanVisible() {
        List<Hit> hits = new ArrayList<>();
        for (Review r : reviewRepository.findAll()) {
            if (r.isHidden() || r.getComment() == null) {
                continue;
            }
            SpamTextFilter.Profanity.find(r.getComment()).ifPresent(m -> hits.add(new Hit("REVIEW", r.getId(), r.getId(),
                    r.getCustomer() == null ? "" : r.getCustomer().getFullName(), r.getComment(), m, r.getCreatedAt())));
        }
        for (ReviewComment c : commentRepository.findAll()) {
            if (c.isHidden()) {
                continue;
            }
            SpamTextFilter.Profanity.find(c.getContent()).ifPresent(m -> hits.add(new Hit("COMMENT", c.getId(),
                    c.getReview().getId(), c.getUser() == null ? "" : c.getUser().getFullName(), c.getContent(), m, c.getCreatedAt())));
        }
        hits.sort(Comparator.comparing(Hit::createdAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return hits;
    }

    // Van ban tieng Viet + Anh cua trang (messages*.properties), moi dong tach thanh tu (co dau, chu thuong)
    private List<List<String>> corpus() {
        List<List<String>> c = corpus;
        if (c == null) {
            List<List<String>> lines = new ArrayList<>();
            for (String res : List.of("/messages.properties", "/messages_en.properties")) {
                try (InputStream in = BannedWordService.class.getResourceAsStream(res)) {
                    if (in == null) {
                        continue;
                    }
                    for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                        int eq = line.indexOf('=');
                        String value = eq >= 0 ? line.substring(eq + 1) : line;
                        String norm = SpamTextFilter.Profanity.normalizeEntry(value.replaceAll("<[^>]*>", " "));
                        List<String> toks = Arrays.stream(norm.split("[^\\p{L}\\d]+")).filter(t -> !t.isEmpty()).toList();
                        if (!toks.isEmpty()) {
                            lines.add(toks);
                        }
                    }
                } catch (IOException ex) {
                    throw new java.io.UncheckedIOException(ex);
                }
            }
            corpus = c = List.copyOf(lines);
        }
        return c;
    }
}

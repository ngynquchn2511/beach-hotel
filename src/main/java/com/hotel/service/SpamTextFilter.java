package com.hotel.service;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

// Loc noi dung rac cho danh gia + binh luan danh gia (kiem tra o may chu, khong phu thuoc giao dien):
//  - PROFANITY: tu ngu tho tuc / xuc pham (danh sach resources/spam/bad-words.txt, ke ca viet tat / chen dau / cach chu)
//  - LINK: chen duong link / ten mien / email / so dien thoai -> quang cao, keo khach sang cho khac
//  - GIBBERISH: go bay ("aaaaaa", "asdfghjk", "hahahahaha", toan ky hieu / so) -> khong co gia tri, chi de lay diem thuong
//  - REPEATED: lap 1 tu nhieu lan de du so ky tu ("tot tot tot tot tot tot") -> khong duoc tinh la nhan xet
// Chi xet noi dung khach tu viet; trong (null / rong) coi la OK vi danh gia chi chon sao van hop le
public final class SpamTextFilter {

    public enum Verdict { OK, LINK, PROFANITY, GIBBERISH, REPEATED }

    private static final Pattern URL = Pattern.compile(
            "(?i)(https?://|www\\.|\\b[a-z0-9-]{2,}\\.(com|net|org|vn|info|xyz|site|online|shop|store|link|biz)\\b)");
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[a-zA-Z]{2,}");
    // So dien thoai / Zalo VN: bat dau 0 hoac +84, 9-11 chu so (co the xen dau cach / cham / gach).
    // Khong bat so tien nhu "150.000.000" vi khong bat dau bang 0
    private static final Pattern PHONE = Pattern.compile("(?<![\\d.])(?:\\+?84|0)(?:[\\s.\\-]?\\d){8,10}(?!\\d)");
    // Nguyen am (sau khi bo dau): tu dai ma khong co nguyen am nao = go phim bay
    private static final Pattern VOWEL = Pattern.compile("[aeiouy]");

    private SpamTextFilter() {
    }

    public static Verdict check(String text) {
        if (text == null || text.isBlank()) {
            return Verdict.OK;
        }
        String t = text.trim();
        if (URL.matcher(t).find() || EMAIL.matcher(t).find() || PHONE.matcher(t).find()) {
            return Verdict.LINK;
        }
        if (Profanity.contains(t)) {
            return Verdict.PROFANITY;
        }
        if (isRepeated(t)) {
            return Verdict.REPEATED;
        }
        if (isGibberish(t)) {
            return Verdict.GIBBERISH;
        }
        return Verdict.OK;
    }

    // Noi dung co nghia de duoc cong diem "viet nhan xet": qua duoc bo loc va co it nhat 4 tu khac nhau
    public static boolean meaningful(String text) {
        if (text == null || check(text) != Verdict.OK) {
            return false;
        }
        String norm = ChatRoomQuery.normalize(text);
        if (!norm.isEmpty() && Arrays.stream(norm.split(" ")).distinct().count() >= 4) {
            return true;
        }
        // Chu Han / Nhat / Han (khong co dau cach giua tu, normalize bo het): xet so chu cai khac nhau
        long otherScript = text.codePoints().filter(Character::isLetter)
                .filter(c -> Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN).count();
        return otherScript >= 8 && text.codePoints().filter(Character::isLetter).distinct().count() >= 6;
    }

    static boolean isGibberish(String t) {
        long letters = t.codePoints().filter(Character::isLetter).count();
        // Ngan (vd "Tot", "Ok") thi khong xet go bay, chi xet ty le chu cai voi noi dung dai hon
        if (t.length() >= 6 && letters * 2 < t.codePointCount(0, t.length()) - countSpaces(t)) {
            return true; // phan lon la so / ky hieu / emoji lap
        }
        String norm = ChatRoomQuery.normalize(t);
        // Chi xet chu cai (so tien "150.000.000" co nhieu so 0 lien nhau la binh thuong)
        String compact = norm.replaceAll("[^a-z]", "");
        if (compact.length() < 6) {
            return false;
        }
        // 1 ky tu lap >= 6 lan lien tiep ("aaaaaa", "!!!!!!" da bi bo), hoac 1 cum 1-3 ky tu lap >= 5 lan ("hahahahaha")
        if (compact.matches(".*(.)\\1{5,}.*") || compact.matches(".*(.{2,3})\\1{4,}.*")) {
            return true;
        }
        if (compact.chars().distinct().count() < 4) {
            return true;
        }
        // Tu dai "khong doc duoc" chiem tu 1/2 so tu dai (>= 5 chu) tro len
        String[] words = norm.split(" ");
        long longWords = Arrays.stream(words).filter(w -> w.length() >= 5 && w.chars().allMatch(Character::isLetter)).count();
        long bad = Arrays.stream(words)
                .filter(w -> w.length() >= 5 && w.chars().allMatch(Character::isLetter) && unreadable(w)).count();
        return longWords > 0 && bad * 2 >= longWords;
    }

    // Tu go phim bay: khong co nguyen am ("sdfghjk"); >= 6 phu am lien nhau; mo dau bang >= 5 phu am;
    // hoac tu rat dai (>= 10 chu) ma nguyen am chua toi 1/5 ("nfsdfknsdlknflkddasd").
    // Tieng Viet 1 tieng toi da 7 chu ("nghieng"), tieng Anh / Duc hiem khi qua 5 phu am lien nhau ("Schwimmbad" = 4)
    //  + 1 cum 2-3 chu lap lai ca tu ("asdasd", "sdfsdf");
    //  + diem "giong tu that" (LetterModel) duoi nguong: cap chu hiem gap lien nhau ("kjdabsdac", "jkfdsa", "hgfdsa")
    static boolean unreadable(String w) {
        if (!VOWEL.matcher(w).find()) {
            return true;
        }
        if (w.length() >= 6 && w.matches("(.{2,3})\\1+")) {
            return true;
        }
        if (LetterModel.score(w) < LetterModel.GIBBERISH_BELOW) {
            return true;
        }
        int run = 0;
        int maxRun = 0;
        int leading = -1;
        int vowels = 0;
        for (int i = 0; i < w.length(); i++) {
            if ("aeiouy".indexOf(w.charAt(i)) >= 0) {
                vowels++;
                if (leading < 0) {
                    leading = run;
                }
                run = 0;
            } else {
                maxRun = Math.max(maxRun, ++run);
            }
        }
        return maxRun >= 6 || leading >= 5 || (w.length() >= 10 && vowels * 5 < w.length());
    }

    // Tu 5 tu tro len ma 1 tu chiem hon nua
    static boolean isRepeated(String t) {
        String norm = ChatRoomQuery.normalize(t);
        if (norm.isEmpty()) {
            return false;
        }
        String[] words = norm.split(" ");
        if (words.length < 5) {
            return false;
        }
        long top = Arrays.stream(words)
                .collect(java.util.stream.Collectors.groupingBy(w -> w, java.util.stream.Collectors.counting()))
                .values().stream().mapToLong(Long::longValue).max().orElse(0);
        return top * 2 > words.length;
    }

    // Mo hinh "chu ke tiep" (chuoi Markov bac 1) hoc tu van ban that cua du an - scripts/gen-letter-model.py sinh
    // resources/spam/letter-model.txt. Diem = trung binh log xac suat moi buoc chu (ke ca dau / cuoi tu):
    // tu that tieng Viet / Anh / Phap / Duc thuong > -4, go phim bay thuong < -4.5
    static final class LetterModel {
        static final double GIBBERISH_BELOW = -4.2;
        private static final String ALPHA = "^abcdefghijklmnopqrstuvwxyz$";
        private static final double[][] LOG_P = load();

        private static double[][] load() {
            int n = ALPHA.length();
            long[][] counts = new long[n][n];
            try (var in = SpamTextFilter.class.getResourceAsStream("/spam/letter-model.txt")) {
                if (in == null) {
                    throw new IllegalStateException("Thieu resources/spam/letter-model.txt");
                }
                var lines = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines()
                        .filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
                for (int a = 0; a < n; a++) {
                    String[] parts = lines.get(a).trim().split("\\s+");
                    for (int b = 0; b < n; b++) {
                        counts[a][b] = Long.parseLong(parts[b]);
                    }
                }
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
            double[][] logP = new double[n][n];
            for (int a = 0; a < n; a++) {
                long row = Arrays.stream(counts[a]).sum();
                for (int b = 0; b < n; b++) {
                    logP[a][b] = Math.log((counts[a][b] + 0.5) / (row + 0.5 * n));
                }
            }
            return logP;
        }

        // w: chu thuong a-z (da bo dau)
        static double score(String w) {
            String s = "^" + w + "$";
            double sum = 0;
            for (int i = 0; i < s.length() - 1; i++) {
                int a = ALPHA.indexOf(s.charAt(i));
                int b = ALPHA.indexOf(s.charAt(i + 1));
                if (a < 0 || b < 0) {
                    return 0;
                }
                sum += LOG_P[a][b];
            }
            return sum / (s.length() - 1);
        }

        private LetterModel() {
        }
    }

    // Tu ngu tho tuc / xuc pham. Danh sach o resources/spam/bad-words.txt (3 muc: [vi] co dau, [ascii] khong dau / viet tat,
    // [regex] tieng Anh). So khop NGUYEN TU / cum tu lien tiep, khong bat chuoi con ("lồn" khong bat trong tu khac).
    // Chong lach: bo dau cham / sao / gach giua chu ("đ.m", "f*ck"), ghep chu cai roi ("d m", "f u c k"),
    // doi so thanh chu trong tu co ca chu lan so ("sh1t", "d1t"), rut chu lap ("địttt", "fuuuck")
    public static final class Profanity {
        // 1 muc trong danh sach: van ban goc (de hien / bo chan) + cac tu da tach
        record Entry(String section, String text, String[] words, Pattern regex) {
        }

        private record Lists(List<Entry> vi, List<Entry> ascii, List<Entry> regex) {
        }

        // 1 tu cua noi dung o cac dang de so: co dau, co dau rut lap, bo dau, bo dau rut lap
        private record Tok(String vi, String viSq, String ascii, String asciiSq) {
        }

        private static final Pattern SEPARATOR_IN_WORD = Pattern.compile("(?<=[\\p{L}\\d])[.*_\\-'\"`~^]+(?=[\\p{L}\\d])");
        private static final Pattern REPEAT = Pattern.compile("(.)\\1+");
        private static final Lists BUILTIN = load();
        // Danh sach dang dung = co san - tu quan tri bo chan + tu quan tri them (BannedWordService.reload goi configure)
        private static volatile Lists active = BUILTIN;

        private static Lists load() {
            List<Entry> vi = new java.util.ArrayList<>();
            List<Entry> ascii = new java.util.ArrayList<>();
            List<Entry> regex = new java.util.ArrayList<>();
            try (var in = SpamTextFilter.class.getResourceAsStream("/spam/bad-words.txt")) {
                if (in == null) {
                    throw new IllegalStateException("Thieu resources/spam/bad-words.txt");
                }
                String section = "";
                for (String raw : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                    String line = raw.strip();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    if (line.startsWith("[") && line.endsWith("]")) {
                        section = line;
                        continue;
                    }
                    String entry = normalizeEntry(line);
                    switch (section) {
                        case "[vi]" -> vi.add(new Entry("vi", entry, entry.split(" "), null));
                        case "[ascii]" -> ascii.add(new Entry("ascii", entry, entry.split(" "), null));
                        case "[regex]" -> regex.add(new Entry("regex", entry, null, Pattern.compile(entry)));
                        default -> { }
                    }
                }
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
            return new Lists(List.copyOf(vi), List.copyOf(ascii), List.copyOf(regex));
        }

        // Chu thuong, NFC, gop khoang trang - dung chung cho file co san va tu quan tri nhap
        public static String normalizeEntry(String s) {
            return java.text.Normalizer.normalize(s.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFC)
                    .strip().replaceAll("\\s+", " ");
        }

        static boolean hasMarks(String entry) {
            return !ChatRoomQuery.stripMarks(entry).equals(entry);
        }

        // Muc co san trong file (de trang quan tri hien + bo chan)
        static List<Entry> builtin() {
            List<Entry> all = new java.util.ArrayList<>(BUILTIN.vi());
            all.addAll(BUILTIN.ascii());
            all.addAll(BUILTIN.regex());
            return all;
        }

        // blockAccented: so co dau; blockPlain: so sau khi bo dau; allow: van ban muc co san bi bo chan
        static void configure(java.util.Collection<String> blockAccented, java.util.Collection<String> blockPlain,
                              java.util.Set<String> allow) {
            List<Entry> vi = new java.util.ArrayList<>(BUILTIN.vi().stream().filter(e -> !allow.contains(e.text())).toList());
            List<Entry> ascii = new java.util.ArrayList<>(BUILTIN.ascii().stream().filter(e -> !allow.contains(e.text())).toList());
            List<Entry> regex = BUILTIN.regex().stream().filter(e -> !allow.contains(e.text())).toList();
            blockAccented.stream().map(Profanity::normalizeEntry).filter(w -> !w.isEmpty())
                    .forEach(w -> vi.add(new Entry("vi", w, w.split(" "), null)));
            blockPlain.stream().map(Profanity::normalizeEntry).map(ChatRoomQuery::stripMarks).filter(w -> !w.isEmpty())
                    .forEach(w -> ascii.add(new Entry("ascii", w, w.split(" "), null)));
            active = new Lists(List.copyOf(vi), List.copyOf(ascii), List.copyOf(regex));
        }

        static boolean contains(String text) {
            return find(text).isPresent();
        }

        // Muc trong danh sach khop dau tien (de bao quan tri "bi chan vi tu nao")
        public static java.util.Optional<String> find(String text) {
            if (text == null || text.isBlank()) {
                return java.util.Optional.empty();
            }
            String t = java.text.Normalizer.normalize(text.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFC);
            t = SEPARATOR_IN_WORD.matcher(t).replaceAll("");
            List<String> words = Arrays.stream(t.split("[^\\p{L}\\d]+")).filter(w -> !w.isEmpty())
                    .map(Profanity::unLeet).toList();
            Lists lists = active;
            String hit = findIn(tokens(words), lists);
            if (hit == null) {
                hit = findIn(tokens(joinSingleLetters(words)), lists);
            }
            return java.util.Optional.ofNullable(hit);
        }

        private static String findIn(List<Tok> toks, Lists lists) {
            for (int i = 0; i < toks.size(); i++) {
                Tok tok = toks.get(i);
                for (Entry e : lists.regex()) {
                    if (e.regex().matcher(tok.ascii()).matches() || e.regex().matcher(tok.asciiSq()).matches()) {
                        return e.text();
                    }
                }
                String hit = phraseAt(toks, i, lists.vi(), true);
                if (hit == null) {
                    hit = phraseAt(toks, i, lists.ascii(), false);
                }
                if (hit != null) {
                    return hit;
                }
            }
            return null;
        }

        private static String phraseAt(List<Tok> toks, int i, List<Entry> phrases, boolean accented) {
            for (Entry e : phrases) {
                String[] ph = e.words();
                if (i + ph.length > toks.size()) {
                    continue;
                }
                boolean all = true;
                for (int j = 0; j < ph.length && all; j++) {
                    Tok tok = toks.get(i + j);
                    String a = accented ? tok.vi() : tok.ascii();
                    String b = accented ? tok.viSq() : tok.asciiSq();
                    all = a.equals(ph[j]) || b.equals(ph[j]) || b.equals(squeeze(ph[j]));
                }
                if (all) {
                    return e.text();
                }
            }
            return null;
        }

        private static List<Tok> tokens(List<String> words) {
            return words.stream().map(w -> {
                String ascii = ChatRoomQuery.stripMarks(w);
                return new Tok(w, squeeze(w), ascii, squeeze(ascii));
            }).toList();
        }

        // "d m" -> "dm", "f u c k" -> "fuck": chuoi >= 2 chu cai dung rieng le duoc ghep lai
        private static List<String> joinSingleLetters(List<String> words) {
            List<String> out = new java.util.ArrayList<>();
            StringBuilder run = new StringBuilder();
            int runLen = 0;
            for (String w : words) {
                if (w.codePointCount(0, w.length()) == 1 && Character.isLetter(w.codePointAt(0))) {
                    run.append(w);
                    runLen++;
                    continue;
                }
                flush(out, run, runLen);
                run.setLength(0);
                runLen = 0;
                out.add(w);
            }
            flush(out, run, runLen);
            return out;
        }

        private static void flush(List<String> out, StringBuilder run, int runLen) {
            if (runLen > 0) {
                out.add(run.toString());
            }
        }

        // Tu co ca chu lan so: doi so giong chu ("sh1t" -> "shit", "d1t" -> "dit"); tu toan so (gia tien, ngay) giu nguyen
        private static String unLeet(String w) {
            if (!w.chars().anyMatch(Character::isDigit) || !w.chars().anyMatch(Character::isLetter)) {
                return w;
            }
            StringBuilder sb = new StringBuilder(w.length());
            for (char c : w.toCharArray()) {
                sb.append(switch (c) {
                    case '0' -> 'o';
                    case '1' -> 'i';
                    case '3' -> 'e';
                    case '4' -> 'a';
                    case '5' -> 's';
                    case '7' -> 't';
                    case '8' -> 'b';
                    default -> c;
                });
            }
            return sb.toString();
        }

        private static String squeeze(String w) {
            return REPEAT.matcher(w).replaceAll("$1");
        }

        private Profanity() {
        }
    }

    private static long countSpaces(String t) {
        return t.chars().filter(Character::isWhitespace).count();
    }
}

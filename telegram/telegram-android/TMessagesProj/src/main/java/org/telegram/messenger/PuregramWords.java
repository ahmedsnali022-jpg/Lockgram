package org.telegram.messenger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Puregram — the forbidden-title matcher.
 *
 * <p>One word he types is meant to catch the same word in the other languages
 * he might meet it in, and the same word spelled to get past a filter. Three
 * things do that work here:
 *
 * <p>1. A small concept table. The words in the built-in list belong to
 * concepts ("porn", "sex", "nude"…), and a concept carries its usual spellings
 * in Latin, Arabic and Cyrillic — English, French, German, Spanish, Russian and
 * Turkish. Typing سكس therefore catches sex, sexe and секс without him writing
 * any of them.
 *
 * <p>2. Transliteration for a word he adds himself: Arabic to Latin and Latin
 * to Arabic, so one script reaches the other. It is approximate by nature — a
 * word with no written vowels comes out as consonants — which is exactly why the
 * screen shows him every variant before it is saved and lets him remove any of
 * them.
 *
 * <p>3. Obfuscation folding: digits and symbols that stand in for letters
 * (4 for a, 3 for e, 1 for i, 0 for o, 5 and $ for s, 7 for t, @ for a, ! for i)
 * are folded back to letters, and letters that were separated by dots, dashes,
 * underscores, spaces or zero-width characters are read as one word.
 *
 * <p>What it does NOT do is guess. Matching stays whole-word: a variant has to
 * be the whole token, never a piece of a longer one, because a wrong match here
 * blocks a channel for good. The honest limit is that a word which is neither in
 * the table nor transliterable into a spelling he would recognise has to be
 * added by hand in each language he wants covered.
 *
 * <p>4. The adult-content pack (off by default). A switch on the parental screen
 * turns on a large built-in list of adult and pornographic forms in Latin,
 * Arabic and Cyrillic. It is split in two: the forms that are never innocent
 * inside a longer word ("porn", "xxx") are matched anywhere in a token, so
 * pornhub and xxxvideo are caught; the forms that also live in ordinary titles
 * ("sex", "gay", "adult") are matched only as a whole token, so Sussex and
 * SexEducation are not. His own list keeps working exactly as before, on top.
 */
public final class PuregramWords {

    /**
     * Concepts: the first entry is the id, the rest are its spellings. Only
     * unambiguous words belong here — every entry can block a channel forever.
     */
    private static final String[][] CONCEPTS = {
            {"sex", "sex", "sexy", "sexe", "sexo", "seks", "секс", "сексуальный",
                    "سكس", "سكسي"},
            {"porn", "porn", "porno", "pornos", "pornografie", "pornografia",
                    "pornografía", "порно", "порнография", "بورن", "اباحي", "اباحية"},
            {"xxx", "xxx"},
            {"nude", "nude", "nudes", "naked", "nudity", "nudist", "nackt", "desnudo",
                    "çıplak", "голый", "обнаженный", "عاري", "عارية", "عريان", "عريانة",
                    "تعري"},
            {"whore", "whore", "whores", "slut", "sluts", "pute", "hure", "puta",
                    "zorra", "шлюха", "блядь", "orospu", "sürtük", "قحبة", "شرموط",
                    "شرموطة"},
            {"horny", "horny", "cachondo", "azgın", "похотливый", "شهواني"},
    };

    // New built-in terms are explicit, whole-token entries. Do not expand short
    // slang into guessed translations or use emoji alone: a match is permanent.
    private static final String[] EXTRA_DEFAULT_WORDS = {
            "سكسات", "السكسات", "اباحيات", "اباحيه", "بورنوجرافي", "شراميط",
            "قحاب", "دعاره", "خلاعه", "بورنوغرافيا", "بورنوغرافي",
            "seكس", "sكس", "sharmouta", "sharmoota", "sharmout", "sharameet",
            "sharmu6a", "2a7ba", "qa7ba", "ga7ba", "9a7ba", "qa7bah",
            "sexx", "sexxx", "s3xx", "pr0n", "pronhub", "pοrn", "роrn",
            "pornclips", "xxxclips",
    };

    private static final String[] EXTRA_ADULT_WORDS = {
            "g0oning", "gooning", "nsfwchat", "nsfwclips", "nsfwleaks",
            "onlyfansleaks", "fanslyleaks", "jerkoff", "fap", "fapping",
            "lewd", "lewdpics", "lewdvideos", "hentaiart", "hentaimanga", "ecchianime",
            "s3xchat", "s3xting", "sexleaks", "nudeleaks", "nudeswap", "nudeswaps",
            "dickpics", "boobjob", "rimjob", "facesitting", "footfetish",
            "ايروتيك", "ممحون", "ممحونه", "محانين", "نيكات",
            "نودز", "نيودز", "اونليفانز", "اونليفان", "سكستنج", "مشتهيه", "مشتهي",
            "ma7noun", "ma7noon", "ma7noona", "m7noon", "neek", "n33k", "noudz",
    };

    private static final String[] EXTRA_DEFAULT_PHRASES = {
            "افلام للكبار فقط", "فيديوهات اباحية", "سكس مصري", "سكس خليجي", "سكس شامي",
            "مقاطع جنسية صريحة", "جروب سكس", "قناة سكس", "s3x clips", "xxx videos",
    };

    private static final String[] EXTRA_ADULT_PHRASES = {
            "تبادل النودز", "تبادل صور عري", "جروبات نودز", "نودز بنات", "مقاطع للكبار فقط",
            "تسريبات اونلي فانز", "تسريبات اونلي فان", "جروب للكبار فقط",
            "only fans leaks", "nsfw clips", "nsfw leaks", "nude swap",
            "nudes exchange", "lewd pics", "gooning clips", "hentai uncensored",
    };

    // Handle a few literal emoji substitutions inside otherwise explicit words.
    // These do not match an emoji used on its own or embedded in an ordinary word.
    private static final java.util.regex.Pattern CODED_DEFAULT = java.util.regex.Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:p🔞rn|s❌x|س🔞س)(?![\\p{L}\\p{N}])");
    private static final java.util.regex.Pattern CODED_ADULT = java.util.regex.Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:n🍑des|onl🔞fans)(?![\\p{L}\\p{N}])");

    /** Arabic prefixes that glue onto a word; each is tried as its own variant. */
    private static final String[] ARABIC_PREFIXES = {
            "", "ال", "و", "وال", "بال", "لل", "ب", "ف", "ك", "لل",
    };

    /** What a digit or symbol is standing in for. */
    private static final String OBFUSCATED_FROM = "43105$7@!|";
    private static final String OBFUSCATED_TO = "aeiosstatii";

    // ── The adult-content pack ──────────────────────────────────────────────
    //
    // Two lists, because one rule for everything is how an innocent channel ends
    // up blocked for good:
    //
    //   ADULT_PARTS  letter strings that are never innocent inside a longer
    //                word, so they are looked for anywhere in a token: "porn"
    //                finds pornhub and pornstar, "xxx" finds xxxvideo.
    //   ADULT_WORDS  words that also live in ordinary titles ("sex" in Sussex,
    //                "gay" in Gaylord), so they match only as a whole token, and
    //                with the Arabic prefixes as before.
    //
    // Nothing here is fuzzy: a part either appears in the token or it does not.

    private static final String[] ADULT_PARTS = {
            // Latin: the word itself and the site and clip names built on it
            "porn", "xxx", "hentai", "nsfw", "onlyfans", "xvideos", "xhamster",
            "xnxx", "xnnx", "redtube", "youporn", "spankbang", "chaturbate",
            "brazzers", "livejasmin", "camgirl", "camboy", "bdsm", "fetish",
            "orgasm", "orgasmo", "masturb", "dildo", "erotica", "erotic",
            "erotik", "erótico", "nudist", "nudity", "blowjob", "handjob",
            "cumshot", "creampie", "gangbang", "threesome", "bukkake",
            "squirting", "deepthroat", "sexvideo", "sexvideos", "sexchat",
            "sexcam", "sextape", "sexting", "sexstory", "sexstories",
            "ficken", "fotze",
            // the sites and tags people put in a channel name
            "fansly", "manyvids", "clips4sale", "erome", "motherless", "beeg",
            "tnaflix", "hclips", "porntrex", "nhentai", "rule34", "ahegao",
            "ecchi", "nsfl", "camsex", "sexwork", "sexworker", "sexworkers",
            // Cyrillic
            "порно", "эротик", "мастурб", "оргазм", "минет", "сперма", "обнажен",
    };

    private static final String[] ADULT_WORDS = {
            // Latin: English, French, German, Spanish, Turkish
            "sex", "sexy", "sexe", "sexo", "seks", "gay", "adult", "adults",
            "nude", "nudes", "naked", "nackt", "desnudo", "çıplak", "anal",
            "anus", "horny", "tits", "boobs", "boob", "pussy", "dick", "cock",
            "cum", "milf", "escort", "escorts", "whore", "whores", "slut",
            "sluts", "hooker", "pute", "salope", "baise", "puta", "zorra",
            "coño", "tetas", "sikiş", "sevişme", "hure", "orospu", "sürtük",
            "nudismo",
            // Cyrillic
            "секс", "сексуальный", "голый", "голая", "шлюха", "шлюхи", "блядь",
            "бляди", "сиськи",
            "пизда", "хуй", "ебать", "трахать", "интим",
            // Arabic
            "سكس", "سكسي", "اباحي", "اباحية", "عاري", "عارية", "عريان", "عريانة",
            "تعري", "قحبة", "شرموط", "شرموطة", "شهواني", "شهوة", "بورن", "بورنو",
            "جنس", "جنسي", "عاهر", "عاهرة", "دعارة", "مومس", "خليعة", "طيز",
            "نيك", "كس",
    };

    /** The pack, folded the same way a title is, so the comparison is apples to apples. */
    private static final String[] ADULT_PARTS_FOLDED = foldAll(ADULT_PARTS);
    private static final String[] ADULT_WORDS_FOLDED = foldAll(ADULT_WORDS);

    private static String[] foldAll(String[] in) {
        final String[] out = new String[in.length];
        for (int i = 0; i < in.length; i++) {
            out[i] = normalize(fold(in[i]));
        }
        return out;
    }

    private static final Set<String> EXTRA_DEFAULT_EXACT = exactTokens(EXTRA_DEFAULT_WORDS);
    private static final Set<String> EXTRA_ADULT_EXACT = exactTokens(EXTRA_ADULT_WORDS);
    private static final String[] EXTRA_DEFAULT_PHRASES_FOLDED = foldAll(EXTRA_DEFAULT_PHRASES);
    private static final String[] EXTRA_ADULT_PHRASES_FOLDED = foldAll(EXTRA_ADULT_PHRASES);

    private static Set<String> exactTokens(String[] words) {
        final Set<String> out = new HashSet<>();
        for (String word : words) {
            for (String candidate : withPrefixes(normalize(word))) {
                out.add(candidate);
            }
            for (String candidate : withPrefixes(normalize(fold(word)))) {
                out.add(candidate);
            }
        }
        return out;
    }

    private static boolean extraHit(Set<String> tokens, String title, Set<String> exact,
                                    String[] phrases, java.util.regex.Pattern coded) {
        for (String token : tokens) {
            if (exact.contains(token)) {
                return true;
            }
        }
        // Keep an unfolded path for Arabizi digits such as 7 and 9.
        for (String token : normalize(title).split(" ")) {
            if (exact.contains(token)) {
                return true;
            }
        }
        final String folded = " " + normalize(fold(title)) + " ";
        for (String phrase : phrases) {
            if (folded.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return coded.matcher(title.toLowerCase(Locale.ROOT).replace("\uFE0F", "")).find();
    }

    public static boolean isExtraBuiltInForm(String word) {
        if (word == null) {
            return false;
        }
        final String raw = normalize(word);
        final String folded = normalize(fold(word));
        if (EXTRA_DEFAULT_EXACT.contains(raw) || EXTRA_DEFAULT_EXACT.contains(folded)
                || EXTRA_ADULT_EXACT.contains(raw) || EXTRA_ADULT_EXACT.contains(folded)
                || CODED_DEFAULT.matcher(word.toLowerCase(Locale.ROOT).replace("\uFE0F", "")).matches()
                || CODED_ADULT.matcher(word.toLowerCase(Locale.ROOT).replace("\uFE0F", "")).matches()) {
            return true;
        }
        for (String phrase : EXTRA_DEFAULT_PHRASES_FOLDED) {
            if (phrase.equals(folded)) {
                return true;
            }
        }
        for (String phrase : EXTRA_ADULT_PHRASES_FOLDED) {
            if (phrase.equals(folded)) {
                return true;
            }
        }
        return false;
    }

    private PuregramWords() {
    }

    // ── The matcher ─────────────────────────────────────────────────────────

    /**
     * Does this title contain a forbidden word?
     *
     * @param excluded entries of the form "word\tvariant" he chose to leave out
     */
    public static boolean isForbidden(String title, List<String> words, Set<String> excluded) {
        return isForbidden(title, words, excluded, false, null);
    }

    /**
     * The same check, with the adult-content pack on or off.
     *
     * @param adult          the switch on the parental screen
     * @param adultExcluded  the pack forms he unticked, as "p\tpart" or "w\tword"
     */
    public static boolean isForbidden(String title, List<String> words, Set<String> excluded,
                                      boolean adult, Set<String> adultExcluded) {
        if (title == null) {
            return false;
        }
        final Set<String> tokens = titleTokens(title);
        if (tokens.isEmpty()) {
            return false;
        }
        if (extraHit(tokens, title, EXTRA_DEFAULT_EXACT, EXTRA_DEFAULT_PHRASES_FOLDED,
                CODED_DEFAULT)) {
            return true;
        }
        if (adult && (adultHit(tokens, adultExcluded)
                || extraHit(tokens, title, EXTRA_ADULT_EXACT, EXTRA_ADULT_PHRASES_FOLDED,
                        CODED_ADULT))) {
            return true;
        }
        if (words == null || words.isEmpty()) {
            return false;
        }
        for (String word : words) {
            for (String variant : effectiveVariants(word, excluded)) {
                for (String candidate : withPrefixes(variant)) {
                    if (tokens.contains(candidate)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean adultHit(Set<String> tokens, Set<String> excluded) {
        for (int i = 0; i < ADULT_PARTS.length; i++) {
            if (excluded != null && excluded.contains("p\t" + ADULT_PARTS[i])) {
                continue;
            }
            final String folded = ADULT_PARTS_FOLDED[i];
            if (folded.isEmpty()) {
                continue;
            }
            for (String token : tokens) {
                if (token.length() >= folded.length() && token.contains(folded)) {
                    return true;
                }
            }
        }
        for (int i = 0; i < ADULT_WORDS.length; i++) {
            if (excluded != null && excluded.contains("w\t" + ADULT_WORDS[i])) {
                continue;
            }
            final String folded = ADULT_WORDS_FOLDED[i];
            if (folded.isEmpty()) {
                continue;
            }
            for (String candidate : withPrefixes(folded)) {
                if (tokens.contains(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How many forms the pack blocks, for the count on the screen. */
    public static int adultFormCount() {
        return ADULT_PARTS.length + ADULT_WORDS.length;
    }

    /**
     * The forms in the order the screen shows them, as key to label. The key is
     * what gets stored when he unticks one: "p\t" for a part, "w\t" for a word.
     */
    public static java.util.LinkedHashMap<String, String> adultEntries() {
        final java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        for (String part : ADULT_PARTS) {
            out.put("p\t" + part, part);
        }
        for (String word : ADULT_WORDS) {
            out.put("w\t" + word, word);
        }
        return out;
    }

    /** Every spelling this word blocks, minus the ones he removed. */
    public static List<String> effectiveVariants(String word, Set<String> excluded) {
        final List<String> out = new ArrayList<>();
        for (String v : previewVariants(word)) {
            if (excluded != null && excluded.contains(word + "\t" + v)) {
                continue;
            }
            out.add(v);
        }
        return out;
    }

    /** Every spelling this word would block, for the screen to show before saving. */
    public static List<String> previewVariants(String word) {
        final LinkedHashSet<String> out = new LinkedHashSet<>();
        final String base = normalize(fold(word));
        if (base.isEmpty()) {
            return new ArrayList<>(out);
        }
        out.add(base);
        for (String v : conceptVariants(base)) {
            out.add(v);
        }
        for (String v : transliterations(base)) {
            out.add(v);
        }
        return new ArrayList<>(out);
    }

    /** The concept spellings for a word, or an empty list when it has none. */
    public static List<String> conceptVariants(String word) {
        final List<String> out = new ArrayList<>();
        final String base = normalize(fold(word));
        if (base.isEmpty()) {
            return out;
        }
        for (String[] concept : CONCEPTS) {
            boolean hit = false;
            for (int i = 1; i < concept.length; i++) {
                if (normalize(fold(concept[i])).equals(base)) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                for (int i = 1; i < concept.length; i++) {
                    final String v = normalize(fold(concept[i]));
                    if (!v.isEmpty() && !out.contains(v)) {
                        out.add(v);
                    }
                }
                return out;
            }
        }
        return out;
    }

    /**
     * Arabic to Latin, or Latin to Arabic — the spellings worth trying.
     *
     * <p>Two each way, because one is not enough: the letter-by-letter form and
     * the form people actually type. Written Arabic leaves out the short vowels
     * and has no way to tell ط from ت, ص from س or ض from د, so a word he types
     * in one script can still miss a spelling of it in the other. The preview
     * shows him both, and the README says so plainly.
     */
    public static List<String> transliterations(String word) {
        final List<String> out = new ArrayList<>();
        final String base = normalize(fold(word));
        if (base.isEmpty()) {
            return out;
        }
        if (isArabic(base)) {
            addUnlessSame(out, base, arabicToLatin(base));
            addUnlessSame(out, base, arabicToLatin(base, true));
        } else if (isLatin(base)) {
            addUnlessSame(out, base, latinToArabic(base));
            addUnlessSame(out, base, latinToArabic(base, true));
            addUnlessSame(out, base, latinToArabic(base, true, '\u062D'));
        }
        return out;
    }

    private static void addUnlessSame(List<String> out, String base, String candidate) {
        if (candidate != null && !candidate.isEmpty() && !candidate.equals(base)
                && !out.contains(candidate)) {
            out.add(candidate);
        }
    }

    // ── Folding and normalisation ───────────────────────────────────────────

    /**
     * Digits and symbols standing in for letters become letters. Only tokens
     * that already contain a letter are folded, so "2024" stays a number.
     */
    public static String fold(String text) {
        if (text == null) {
            return "";
        }
        final String lower = text.toLowerCase(Locale.ROOT);
        final StringBuilder sb = new StringBuilder(lower.length());
        int start = 0;
        for (int i = 0; i <= lower.length(); i++) {
            final boolean end = i == lower.length();
            if (end || Character.isWhitespace(lower.charAt(i))) {
                sb.append(foldToken(lower.substring(start, i)));
                if (!end) {
                    sb.append(' ');
                }
                start = i + 1;
            }
        }
        return sb.toString();
    }

    private static String foldToken(String token) {
        boolean hasLetter = false;
        for (int i = 0; i < token.length(); i++) {
            if (Character.isLetter(token.charAt(i))) {
                hasLetter = true;
                break;
            }
        }
        if (!hasLetter) {
            return token;
        }
        final StringBuilder sb = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            final char c = token.charAt(i);
            final int idx = OBFUSCATED_FROM.indexOf(c);
            sb.append(idx >= 0 ? OBFUSCATED_TO.charAt(idx) : c);
        }
        return sb.toString();
    }

    /** Lowercase, strip the marks, fold the letter shapes, keep letters and digits. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        final String lower = text.toLowerCase(Locale.ROOT);
        final StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= '\u064B' && c <= '\u065F') {
                continue;                       // harakat
            }
            if (c == '\u0670' || c == '\u0640') {
                continue;                       // superscript alef, tatweel
            }
            if (c >= '\u200B' && c <= '\u200F') {
                continue;                       // zero-width joiners and marks
            }
            if (c == '\u202A' || c == '\u202B' || c == '\u202C' || c == '\u202D'
                    || c == '\u202E' || c == '\uFEFF') {
                continue;                       // bidi controls, BOM
            }
            if (c == '\u0623' || c == '\u0625' || c == '\u0622' || c == '\u0671') {
                c = '\u0627';                   // alef forms -> alef
            } else if (c == '\u0649' || c == '\u0626') {
                c = '\u064A';                   // alef maqsura, ya hamza -> ya
            } else if (c == '\u0624') {
                c = '\u0648';                   // waw hamza -> waw
            } else if (c == '\u0629') {
                c = '\u0647';                   // ta marbuta -> ha
            }
            sb.append(Character.isLetterOrDigit(c) ? c : ' ');
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** How many neighbouring words may be glued back together into one token. */
    private static final int MAX_JOIN_TOKENS = 6;
    /** The longest joined token worth comparing; longer ones cannot be a variant. */
    private static final int MAX_JOIN_LENGTH = 24;

    /**
     * The title as matchable tokens: the words themselves, plus the joins of
     * neighbouring words, so "s.e.x", "s_e_x", "s-e-x" and "s e x" all give
     * "sex". A join is a candidate on its own; matching stays whole-token, so a
     * longer word that merely contains a variant is never a hit.
     */
    public static Set<String> titleTokens(String title) {
        final Set<String> out = new HashSet<>();
        final String norm = normalize(fold(title));
        if (norm.isEmpty()) {
            return out;
        }
        final String[] tokens = norm.split(" ");
        for (int i = 0; i < tokens.length; i++) {
            if (tokens[i].isEmpty()) {
                continue;
            }
            out.add(tokens[i]);
            final StringBuilder join = new StringBuilder(tokens[i]);
            for (int j = i + 1; j < tokens.length && j - i < MAX_JOIN_TOKENS; j++) {
                join.append(tokens[j]);
                if (join.length() > MAX_JOIN_LENGTH) {
                    break;
                }
                out.add(join.toString());
            }
        }
        return out;
    }

    private static String[] withPrefixes(String variant) {
        final String[] out = new String[ARABIC_PREFIXES.length];
        for (int i = 0; i < ARABIC_PREFIXES.length; i++) {
            out[i] = ARABIC_PREFIXES[i] + variant;
        }
        return out;
    }

    // ── Transliteration ─────────────────────────────────────────────────────

    public static boolean isArabic(String text) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c >= '\u0600' && c <= '\u06FF') {
                return true;
            }
        }
        return false;
    }

    public static boolean isLatin(String text) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                return true;
            }
        }
        return false;
    }

    /** Letter by letter. Written Arabic drops short vowels, so they stay out. */
    public static String arabicToLatin(String text) {
        return arabicToLatin(text, false);
    }

    /**
     * @param spoken the way people type it in Latin: و as o, ي as i, and a
     *               final ه dropped, so شرموطة gives shrmot as well as shrmwth
     */
    public static String arabicToLatin(String text, boolean spoken) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            switch (text.charAt(i)) {
                case '\u0627': sb.append('a'); break;   // alef
                case '\u0628': sb.append('b'); break;
                case '\u062A': sb.append('t'); break;
                case '\u062B': sb.append("th"); break;
                case '\u062C': sb.append('j'); break;
                case '\u062D': sb.append('h'); break;
                case '\u062E': sb.append("kh"); break;
                case '\u062F': sb.append('d'); break;
                case '\u0630': sb.append("dh"); break;
                case '\u0631': sb.append('r'); break;
                case '\u0632': sb.append('z'); break;
                case '\u0633': sb.append('s'); break;
                case '\u0634': sb.append("sh"); break;
                case '\u0635': sb.append('s'); break;
                case '\u0636': sb.append('d'); break;
                case '\u0637': sb.append('t'); break;
                case '\u0638': sb.append('z'); break;
                case '\u0639': sb.append('a'); break;
                case '\u063A': sb.append("gh"); break;
                case '\u0641': sb.append('f'); break;
                case '\u0642': sb.append('q'); break;
                case '\u0643': sb.append('k'); break;
                case '\u0644': sb.append('l'); break;
                case '\u0645': sb.append('m'); break;
                case '\u0646': sb.append('n'); break;
                case '\u0647': sb.append('h'); break;
                case '\u0648': sb.append(spoken ? 'o' : 'w'); break;
                case '\u064A': sb.append(spoken ? 'i' : 'y'); break;
                case ' ': sb.append(' '); break;
                default: break;
            }
        }
        final String latin = sb.toString().trim();
        if (spoken && latin.endsWith("h")) {
            return latin.substring(0, latin.length() - 1);
        }
        return latin;
    }

    /** Digraphs first, then letters. "sex" gives سكس, "porn" gives بورن. */
    public static String latinToArabic(String text) {
        return latinToArabic(text, false);
    }

    /**
     * @param dropShortVowels leave a, e, i, o and u out, the way Arabic is
     *                        written, so qahba gives قحبه and not قاهابا
     */
    public static String latinToArabic(String text, boolean dropShortVowels) {
        return latinToArabic(text, dropShortVowels, '\u0647');
    }

    /**
     * @param h what a Latin h stands for: ه by default, or ح for the words that
     *          are written with it — both are "h" in Latin, and Arabic keeps
     *          them apart
     */
    public static String latinToArabic(String text, boolean dropShortVowels, char h) {
        final StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            final String two = i + 1 < text.length() ? text.substring(i, i + 2) : "";
            if (two.equals("kh")) { sb.append('\u062E'); i += 2; continue; }
            if (two.equals("sh")) { sb.append('\u0634'); i += 2; continue; }
            if (two.equals("th")) { sb.append('\u062B'); i += 2; continue; }
            if (two.equals("gh")) { sb.append('\u063A'); i += 2; continue; }
            if (two.equals("ph")) { sb.append('\u0641'); i += 2; continue; }
            if (two.equals("ch")) { sb.append('\u062A').append('\u0634'); i += 2; continue; }
            final char c = text.charAt(i);
            if (dropShortVowels && (c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u')) {
                if (c == 'a' && i == text.length() - 1) {
                    sb.append('\u0647');       // a final a is the ta marbuta sound
                }
                i++;
                continue;
            }
            switch (c) {
                case 'a': sb.append('\u0627'); break;
                case 'b': sb.append('\u0628'); break;
                case 'c': sb.append('\u0643'); break;
                case 'd': sb.append('\u062F'); break;
                case 'e': break;                        // short vowel: not written
                case 'f': sb.append('\u0641'); break;
                case 'g': sb.append('\u063A'); break;
                case 'h': sb.append(h); break;
                case 'i': sb.append('\u064A'); break;
                case 'j': sb.append('\u062C'); break;
                case 'k': sb.append('\u0643'); break;
                case 'l': sb.append('\u0644'); break;
                case 'm': sb.append('\u0645'); break;
                case 'n': sb.append('\u0646'); break;
                case 'o': sb.append('\u0648'); break;
                case 'p': sb.append('\u0628'); break;
                case 'q': sb.append('\u0642'); break;
                case 'r': sb.append('\u0631'); break;
                case 's': sb.append('\u0633'); break;
                case 't': sb.append('\u062A'); break;
                case 'u': sb.append('\u0648'); break;
                case 'v': sb.append('\u0641'); break;
                case 'w': sb.append('\u0648'); break;
                case 'x': sb.append('\u0643').append('\u0633'); break;
                case 'y': sb.append('\u064A'); break;
                case 'z': sb.append('\u0632'); break;
                case ' ': sb.append(' '); break;
                default: break;
            }
            i++;
        }
        return sb.toString().trim();
    }
}

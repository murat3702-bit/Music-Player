package com.mb.music.app.lyrics;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Çevrimiçi söz araması için parça/sanatçı adlarını temizler ve karşılaştırır. Android'e bağımlı değildir. */
public final class TrackNames {
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    // "Live", "Remix", "Akustik" bilerek korunur: sözleri/zamanlaması farklı olabilir
    private static final String NOISE =
            "(?<!\\p{L})(?:official|resmi|video|audio|lyrics?|klip|clip|visuali[sz]er|remaster(?:ed)?|hd|hq|4k|"
            + "\\d{2,3} ?kbps|sözleri|orijinal|explicit|radio edit|(?:single|album) version|feat\\.?|ft\\.?|featuring)(?!\\p{L})";

    private static final Pattern BRACKET = Pattern.compile("[\\(\\[\\{][^\\(\\)\\[\\]\\{\\}]*[\\)\\]\\}]");
    private static final Pattern NOISE_P = Pattern.compile(NOISE, FLAGS);
    private static final Pattern TRACK_NO = Pattern.compile("^\\s*\\d{1,3}\\s*(?:\\.|-|_|\\))\\s+");
    private static final Pattern FEAT_TAIL = Pattern.compile("\\s+(?:feat\\.?|ft\\.|featuring)\\s+.*$", FLAGS);
    private static final Pattern TAIL = Pattern.compile(
            "\\s+(?:-|\\||–)\\s+[^\\-|–]*(?:official|resmi|video|audio|lyrics|klip|remaster|sözleri)[^\\-|–]*$", FLAGS);

    private static final Pattern JUNK_ARTIST = Pattern.compile(
            "(?:unknown(?: artist)?|artist|various(?: artists)?|va|çeşitli(?: sanatçılar)?|sanatçı|"
            + "mp3 ?indir.*|www\\..*|.*\\.(?:com|net|org)(?:\\.tr)?)", FLAGS);

    private TrackNames() {}

    public static String artist(String raw) {
        if (raw == null) return "";
        String a = raw.trim();
        if (a.equalsIgnoreCase("<unknown>") || a.equalsIgnoreCase("Bilinmeyen sanatçı")) return "";
        a = a.replaceAll("(?i)\\s*-\\s*topic$", "");
        // Sanatçı yerine yazılmış anlamsız değerler "bilinmiyor" sayılır
        if (JUNK_ARTIST.matcher(a.trim()).matches()) return "";
        a = FEAT_TAIL.matcher(a).replaceAll("");
        return squash(a);
    }

    /** Birden çok sanatçı yazılmışsa ilki. */
    public static String primaryArtist(String artist) {
        return artist.split("\\s*(?:;|,|&|/| x | X )\\s*")[0].trim();
    }

    public static String title(String raw, String artist) {
        if (raw == null) return "";
        String t = raw.indexOf(' ') < 0 ? raw.replace('_', ' ') : raw;
        t = TRACK_NO.matcher(t).replaceFirst("");
        StringBuffer out = new StringBuffer();
        java.util.regex.Matcher m = BRACKET.matcher(t);
        while (m.find()) {
            m.appendReplacement(out, NOISE_P.matcher(m.group()).find()
                    ? " " : java.util.regex.Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(out);
        t = out.toString();
        for (String previous = null; !t.equals(previous); ) {
            previous = t;
            t = TAIL.matcher(t).replaceFirst("");
        }
        t = FEAT_TAIL.matcher(t).replaceFirst("");
        // "Sanatçı - Parça" biçimindeki başlıkta yinelenen sanatçıyı at
        int dash = t.indexOf(" - ");
        if (dash > 0 && !artist.isEmpty() && same(t.substring(0, dash), artist)) t = t.substring(dash + 3);
        t = squash(t);
        return t.isEmpty() ? raw.trim() : t;
    }

    private static String squash(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    /** Karşılaştırma anahtarı: küçük harf, aksansız, yalnızca harf ve rakam. */
    public static String key(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT).replace('ı', 'i'), Normalizer.Form.NFD);
        return n.replaceAll("[^\\p{L}\\p{N}]", "");
    }

    public static boolean same(String a, String b) {
        String x = key(a);
        return !x.isEmpty() && x.equals(key(b));
    }
}

package com.sade.muzik.lyrics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Eksik etiketli parçalar için arama planı: ad/dosya adından sanatçı-parça adayları, sırayla denenecek
 * sorgular ve sonuç puanlaması. Android'e bağımlı değildir.
 */
public final class LyricsSearch {
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern SITE = Pattern.compile(
            "(?:www\\.\\S+|\\S+\\.(?:com|net|org|info|biz)(?:\\.tr)?(?!\\p{L})|mp3 ?indir\\S*)", FLAGS);
    private static final Pattern EMPTY = Pattern.compile("[\\(\\[\\{]\\s*[\\)\\]\\}]");
    private static final Pattern BRACKETS = Pattern.compile("[\\(\\[\\{][^\\(\\)\\[\\]\\{\\}]*[\\)\\]\\}]");
    private static final String SEPARATOR = "\\s+[-–—|~]+\\s+";

    private final String artist;
    private final List<String> names = new ArrayList<>();
    private final List<String[]> pairs = new ArrayList<>(); // {sanatçı, parça}
    private final long seconds;

    /** Bir istek: q doluysa serbest arama, değilse parça adı (ve varsa sanatçı). */
    public static final class Query {
        public final String q;
        public final String track;
        public final String artist;

        Query(String q, String track, String artist) {
            this.q = q;
            this.track = track;
            this.artist = artist;
        }
    }

    public LyricsSearch(String title, String fileName, String rawArtist, long seconds, Collection<String> known) {
        this.seconds = seconds;
        this.artist = TrackNames.artist(repair(rawArtist));
        for (String raw : new String[] {title, fileName}) {
            String name = name(raw);
            if (!name.isEmpty() && names.stream().noneMatch(n -> TrackNames.same(n, name))) names.add(name);
        }

        List<String> artists = new ArrayList<>();
        for (String k : known) {
            String a = TrackNames.artist(repair(k));
            if (TrackNames.key(a).length() > 1) artists.add(a);
        }
        artists.sort((a, b) -> b.length() - a.length()); // en uzun ad önce

        LinkedHashMap<String, String[]> found = new LinkedHashMap<>();
        if (!artist.isEmpty() && !names.isEmpty()) {
            add(found, artist, names.get(0));
            add(found, artist, bare(names.get(0)));
        }
        for (String name : names) split(found, name, artists);
        pairs.addAll(found.values());
    }

    private void split(LinkedHashMap<String, String[]> found, String name, List<String> artists) {
        String[] parts = name.split(SEPARATOR);
        // "Sanatçı-Parça": boşluksuz tek tire
        if (parts.length < 2 && name.indexOf('-') > 0 && name.indexOf('-') == name.lastIndexOf('-')) {
            parts = name.split("-");
        }
        if (parts.length >= 2) {
            String first = bare(parts[0]);
            String last = bare(parts[parts.length - 1]);
            boolean lastKnown = artists.stream().anyMatch(a -> TrackNames.same(a, last));
            // Biçim belli değilse iki sıra da denenir; kütüphanede bilinen sanatçı olan önce
            if (lastKnown) add(found, last, first);
            add(found, first, last);
            add(found, last, first);
            return;
        }
        // Ayraçsız "Parça Sanatçı" / "Sanatçı Parça": kütüphanedeki sanatçı adlarıyla
        String[] words = bare(name).split(" ");
        for (String a : artists) {
            int n = a.split(" ").length;
            if (n >= words.length) continue;
            String head = String.join(" ", Arrays.copyOfRange(words, 0, n));
            String tail = String.join(" ", Arrays.copyOfRange(words, words.length - n, words.length));
            if (TrackNames.same(head, a)) {
                add(found, a, String.join(" ", Arrays.copyOfRange(words, n, words.length)));
                return;
            }
            if (TrackNames.same(tail, a)) {
                add(found, a, String.join(" ", Arrays.copyOfRange(words, 0, words.length - n)));
                return;
            }
        }
    }

    private static void add(LinkedHashMap<String, String[]> map, String artist, String title) {
        String a = TrackNames.key(artist);
        String t = TrackNames.key(title);
        if (!a.isEmpty() && !t.isEmpty()) map.putIfAbsent(a + "|" + t, new String[] {artist, title});
    }

    /** Sırayla denenecek sorgular: sanatçı+parça, serbest metin, yalnızca parça adı. */
    public List<Query> queries() {
        LinkedHashMap<String, Query> out = new LinkedHashMap<>();
        for (String[] p : pairs.subList(0, Math.min(3, pairs.size()))) {
            put(out, new Query(null, p[1], TrackNames.primaryArtist(p[0])));
        }
        for (String name : names) {
            String text = bare(name).replaceAll(SEPARATOR, " ");
            if (!artist.isEmpty()) text = artist + " " + text;
            put(out, new Query(text, null, null));
            put(out, new Query(fold(text), null, null));
        }
        List<Query> list = new ArrayList<>(out.values());
        list = new ArrayList<>(list.subList(0, Math.min(6, list.size())));
        // Son çare: yalnızca parça adı (sonuç, süre tutarsa kabul edilir)
        LinkedHashMap<String, Query> titles = new LinkedHashMap<>();
        for (String t : titles()) put(titles, new Query(null, t, null));
        titles.values().stream().limit(3).forEach(list::add);
        return list;
    }

    private static void put(LinkedHashMap<String, Query> map, Query q) {
        // Harf farkı olan yazımlar (ı/i, ş/s) ayrı sorgudur: sunucu bunları eşitlemeyebilir
        String key = q.q != null ? "q|" + q.q.toLowerCase(java.util.Locale.ROOT)
                : "t|" + q.track.toLowerCase(java.util.Locale.ROOT) + "|" + q.artist;
        map.putIfAbsent(key, q);
    }

    private List<String> titles() {
        List<String> out = new ArrayList<>();
        // Ayraçlı tam ad parça adı olamaz; parçaları aşağıda adaylardan gelir
        if (!names.isEmpty() && !names.get(0).matches(".*" + SEPARATOR + ".*")) out.add(bare(names.get(0)));
        for (String[] p : pairs) out.add(p[1]);
        return out;
    }

    /** Sonucun puanı; -1 ise kullanılmaz. */
    public int rank(String foundTitle, String foundArtist, long foundSeconds) {
        long diff = seconds > 0 && foundSeconds > 0 ? Math.abs(seconds - foundSeconds) : 99;
        int closeness = (int) Math.min(diff, 30);
        String ft = bare(TrackNames.title(foundTitle, foundArtist));
        String fa = TrackNames.key(TrackNames.primaryArtist(foundArtist));

        // 1) Sanatçı ve parça adı bir adayla tutuyor
        for (String[] p : pairs) {
            String a = TrackNames.key(TrackNames.primaryArtist(p[0]));
            if (TrackNames.same(bare(p[1]), ft) && !a.isEmpty() && !fa.isEmpty()
                    && (fa.equals(a) || (Math.min(a.length(), fa.length()) > 3 && (fa.contains(a) || a.contains(fa))))) {
                return 300 - closeness;
            }
        }
        // 2) Sonucun sanatçısı ve parça adı, dosya adının içinde (sıra önemsiz)
        for (String name : names) {
            if (covers(name, ft, TrackNames.primaryArtist(foundArtist))) return 200 - closeness;
        }
        // 3) Yalnızca parça adı tutuyor: yanlış söz göstermemek için süre çok yakın olmalı
        long limit = artist.isEmpty() ? 3 : 2;
        if (diff <= limit) {
            for (String t : titles()) {
                if (TrackNames.same(t, ft)) return 100 - closeness;
            }
        }
        return -1;
    }

    /**
     * Başka bir sanatçının aynı adlı kaydı (cover): yalnızca hiçbir sonuç kabul edilmediyse, zamanlamasız
     * gösterilir. Tek kelimelik adlar çok yaygın olduğundan kabul edilmez. -1 ise kullanılmaz.
     */
    public int coverRank(String foundTitle, String foundArtist, long foundSeconds) {
        String ft = bare(TrackNames.title(foundTitle, foundArtist));
        if (words(ft).size() < 2) return -1;
        for (String t : titles()) {
            if (TrackNames.same(t, ft)) {
                long diff = seconds > 0 && foundSeconds > 0 ? Math.abs(seconds - foundSeconds) : 99;
                return 100 - (int) Math.min(diff, 99);
            }
        }
        return -1;
    }

    private static boolean covers(String name, String title, String artist) {
        List<String> words = new ArrayList<>(words(bare(name)));
        List<String> t = words(title);
        List<String> a = words(artist);
        if (t.isEmpty() || a.isEmpty()) return false;
        for (String w : t) if (!words.remove(w)) return false;
        for (String w : a) if (!words.remove(w)) return false;
        return words.size() <= 1;
    }

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.split("[^\\p{L}\\p{N}\\p{M}]+")) {
            String k = TrackNames.key(w);
            if (!k.isEmpty()) out.add(k);
        }
        return out;
    }

    private static String name(String raw) {
        String s = repair(raw);
        if (s.indexOf(' ') < 0) s = s.replace('_', ' ');
        s = EMPTY.matcher(SITE.matcher(s).replaceAll(" ")).replaceAll(" ");
        s = s.replaceAll("\\s+", " ").replaceAll("^[\\s\\-–—|]+|[\\s\\-–—|]+$", "");
        return s.isEmpty() ? "" : TrackNames.title(s, "");
    }

    /** Parantezli tüm ekleri atar; geriye bir şey kalmazsa metni korur. */
    static String bare(String s) {
        String t = BRACKETS.matcher(s).replaceAll(" ").replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? s.trim() : t;
    }

    /** Türkçe'ye özgü harfleri sadeleştirir (boşluklar korunur). */
    static String fold(String s) {
        String t = s.replace('ı', 'i').replace('İ', 'I');
        return java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(java.util.Locale.ROOT);
    }

    /** Eski etiketlerde windows-1254 yerine Latin-1 okunmuş harfleri düzeltir (ý→ı, þ→ş, ð→ğ). */
    static String repair(String s) {
        if (s == null) return "";
        return s.replace('ý', 'ı').replace('þ', 'ş').replace('ð', 'ğ')
                .replace('Ý', 'İ').replace('Þ', 'Ş').replace('Ð', 'Ğ').trim();
    }
}

package com.mb.music.app.tags;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.function.Predicate;

/** Başlıktan güvenli dosya adı üretir. Android'e bağımlı değildir. */
public final class FileNames {
    private static final int MAX_BYTES = 255;

    private FileNames() {}

    /**
     * Dosya adı (uzantı dahil) üretir; başlıktan geçerli bir ad çıkmazsa null.
     * / \ | : → "-", ? * " < > silinir, denetim karakterleri atılır. Türkçe harfler (NFC) korunur.
     */
    public static String fileName(String title, String extension) {
        if (title == null) return null;
        String ext = extension == null || extension.isEmpty() ? "" : "." + extension;
        String s = Normalizer.normalize(title, Normalizer.Form.NFC);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 0x20 || cp == 0x7f || (cp >= 0x80 && cp < 0xa0)) continue;
            switch (cp) {
                case '/': case '\\': case '|': case ':':
                    out.append('-');
                    break;
                case '?': case '*': case '"': case '<': case '>':
                    break;
                default:
                    out.appendCodePoint(cp);
            }
        }
        String base = out.toString().replaceAll("\\s+", " ")
                .replaceAll("^[\\s.]+|[\\s.]+$", ""); // baştaki nokta gizli dosya yapar, sondaki nokta/boşluk FAT'ta geçersizdir
        base = fit(base, MAX_BYTES - ext.getBytes(StandardCharsets.UTF_8).length);
        return base.isEmpty() ? null : base + ext;
    }

    /** Aynı klasörde çakışırsa "Ad (2).uzantı" biçiminde benzersiz bir ad seçer. */
    public static String unique(String fileName, Predicate<String> taken) {
        if (!taken.test(fileName)) return fileName;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int n = 2; n < 1000; n++) {
            String suffix = " (" + n + ")";
            String candidate = fit(base, MAX_BYTES - ext.getBytes(StandardCharsets.UTF_8).length
                    - suffix.length()) + suffix + ext;
            if (!taken.test(candidate)) return candidate;
        }
        return fileName;
    }

    /** UTF-8 olarak [maxBytes]'ı aşmayacak şekilde, harfi bölmeden kısaltır. */
    private static String fit(String s, int maxBytes) {
        if (s.getBytes(StandardCharsets.UTF_8).length <= maxBytes) return s;
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + n > maxBytes) break;
            out.appendCodePoint(cp);
            bytes += n;
        }
        return out.toString().trim();
    }
}

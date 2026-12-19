package com.mb.music.app.tags;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Yazılan MP3'ün başındaki ID3v2 etiketini ham baytlardan okuyup doğrular: sürüm ve başlık karesinin (TIT2)
 * kodlaması. Kütüphanenin "yazdım" demesine güvenmeden gerçek dosya içeriğini denetlemek için kullanılır.
 * Android'e bağımlı değildir.
 */
public final class Id3Probe {
    /** ID3v2 ikincil sürümü (3 → v2.3, 4 → v2.4). */
    public final int version;
    /** TIT2 kodlama baytı: 0 ISO-8859-1, 1 UTF-16 (BOM), 2 UTF-16BE, 3 UTF-8; kare yoksa -1. */
    public final int encoding;
    /** TIT2 metni; kare yoksa null. */
    public final String title;

    private Id3Probe(int version, int encoding, String title) {
        this.version = version;
        this.encoding = encoding;
        this.title = title;
    }

    /** Dosyada ID3v2 etiketi yoksa veya okunamazsa null. */
    public static Id3Probe read(File file) {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            byte[] h = new byte[10];
            in.readFully(h);
            if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return null;
            int version = h[3] & 0xff;
            int size = sync(h, 6);
            if (size < 0 || size > 64 * 1024 * 1024) return null;
            byte[] tag = new byte[size];
            in.readFully(tag);
            int p = 0;
            if (version >= 3 && (h[5] & 0x40) != 0 && tag.length >= 4) {
                p = version == 3 ? (int) u32(tag, 0) + 4 : sync(tag, 0);
            }
            int headerLen = version == 2 ? 6 : 10;
            while (p >= 0 && p + headerLen <= tag.length && tag[p] != 0) {
                String id = new String(tag, p, version == 2 ? 3 : 4, StandardCharsets.ISO_8859_1);
                int len = version == 2 ? ((tag[p + 3] & 0xff) << 16 | (tag[p + 4] & 0xff) << 8 | (tag[p + 5] & 0xff))
                        : version == 3 ? (int) u32(tag, p + 4) : sync(tag, p + 4);
                p += headerLen;
                if (len <= 0 || len > tag.length - p) break;
                if (id.equals("TIT2") || id.equals("TT2")) {
                    int enc = tag[p] & 0xff;
                    Charset cs = enc == 1 ? StandardCharsets.UTF_16 : enc == 2 ? StandardCharsets.UTF_16BE
                            : enc == 3 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1;
                    String text = new String(tag, p + 1, len - 1, cs).replace("\u0000", "").replace("\uFEFF", "");
                    return new Id3Probe(version, enc, text);
                }
                p += len;
            }
            return new Id3Probe(version, -1, null);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Dosyanın başındaki ID3v2 bloğunun toplam uzunluğu (başlık + gövde + varsa alt bilgi); etiket yoksa 0.
     * Ses verisi boyutunu (dosya − etiketler) hesaplayıp yazma öncesi/sonrası karşılaştırmak için kullanılır.
     */
    public static long id3v2Length(File file) {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            byte[] h = new byte[10];
            in.readFully(h);
            if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return 0;
            int size = sync(h, 6);
            if (size < 0) return 0;
            long total = 10L + size;
            if ((h[5] & 0x10) != 0) total += 10; // alt bilgi (footer)
            return Math.min(total, file.length());
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static int sync(byte[] b, int p) {
        return (b[p] & 0x7f) << 21 | (b[p + 1] & 0x7f) << 14 | (b[p + 2] & 0x7f) << 7 | (b[p + 3] & 0x7f);
    }

    private static long u32(byte[] b, int p) {
        return ((long) (b[p] & 0xff) << 24) | (b[p + 1] & 0xff) << 16 | (b[p + 2] & 0xff) << 8 | (b[p + 3] & 0xff);
    }
}

package com.mb.music.app.lyrics;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * Ses dosyasının gömülü şarkı sözü etiketini okur: ID3v2 (USLT / TXXX:LYRICS), FLAC ve Ogg
 * (Vorbis/Opus) yorumları, MP4/M4A (©lyr). Android'e bağımlı değildir.
 */
public final class TagLyrics {
    private static final int MAX = 32 * 1024 * 1024;

    private TagLyrics() {}

    /** Söz yoksa veya biçim desteklenmiyorsa null. Akışı kapatmaz. */
    public static String read(InputStream stream) {
        try {
            DataInputStream in = new DataInputStream(stream);
            byte[] head = bytes(in, 4);
            if (starts(head, "ID3")) {
                byte[] rest = bytes(in, 6);
                String found = id3(in, head[3] & 0xff, rest[1] & 0xff, syncsafe(rest, 2));
                if (found != null) return found;
                return starts(bytes(in, 4), "fLaC") ? flac(in) : null;
            }
            if (starts(head, "fLaC")) return flac(in);
            if (starts(head, "OggS")) return ogg(in);
            byte[] type = bytes(in, 4);
            if (starts(type, "ftyp")) {
                skip(in, u32(head, 0) - 8);
                return mp4(in);
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ ID3v2

    private static String id3(DataInputStream in, int version, int flags, int size) throws IOException {
        byte[] tag = bytes(in, size);
        if (version < 2 || version > 4) return null;
        if ((flags & 0x80) != 0 && version < 4) tag = deunsync(tag);
        int p = 0;
        if (version > 2 && (flags & 0x40) != 0) {
            p = version == 3 ? (int) u32(tag, 0) + 4 : syncsafe(tag, 0);
        }
        int idLen = version == 2 ? 3 : 4;
        int headerLen = version == 2 ? 6 : 10;
        String custom = null;
        while (p >= 0 && p + headerLen <= tag.length && tag[p] != 0) {
            String id = new String(tag, p, idLen, StandardCharsets.ISO_8859_1);
            int len = version == 2 ? u24(tag, p + 3)
                    : version == 3 ? (int) u32(tag, p + 4) : syncsafe(tag, p + 4);
            int frameFlags = version == 2 ? 0 : tag[p + 9] & 0xff;
            p += headerLen;
            if (len <= 0 || len > tag.length - p) break;
            boolean uslt = id.equals("USLT") || id.equals("ULT");
            boolean txxx = id.equals("TXXX") || id.equals("TXX");
            if (uslt || txxx) {
                byte[] body = Arrays.copyOfRange(tag, p, p + len);
                if (version == 4) {
                    if ((frameFlags & 0x01) != 0 && body.length >= 4) body = Arrays.copyOfRange(body, 4, body.length);
                    if ((frameFlags & 0x02) != 0 || (flags & 0x80) != 0) body = deunsync(body);
                }
                if (uslt && body.length > 4) {
                    String text = clean(afterDescriptor(body, 4)[1]);
                    if (text != null) return text;
                } else if (txxx && body.length > 1) {
                    String[] pair = afterDescriptor(body, 1);
                    if (isLyricsKey(pair[0])) custom = clean(pair[1]);
                }
            }
            p += len;
        }
        return custom;
    }

    /** [kodlama]...[açıklama]\0[metin] yapısını {açıklama, metin} olarak çözer. */
    private static String[] afterDescriptor(byte[] body, int from) {
        int enc = body[0] & 0xff;
        boolean wide = enc == 1 || enc == 2;
        int end = from;
        if (wide) {
            while (end + 1 < body.length && (body[end] != 0 || body[end + 1] != 0)) end += 2;
        } else {
            while (end < body.length && body[end] != 0) end++;
        }
        int text = Math.min(body.length, end + (wide ? 2 : 1));
        // Etiketlerde "Latin-1" diye yazılan Türkçe metin çoğunlukla windows-1254'tür
        Charset cs = enc == 1 ? StandardCharsets.UTF_16 : enc == 2 ? StandardCharsets.UTF_16BE
                : enc == 3 ? StandardCharsets.UTF_8 : Charset.forName("windows-1254");
        return new String[] {
                new String(body, from, Math.max(0, Math.min(end, body.length) - from), cs),
                new String(body, text, body.length - text, cs)
        };
    }

    private static byte[] deunsync(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        for (int i = 0; i < b.length; i++) {
            out.write(b[i]);
            if (b[i] == (byte) 0xff && i + 1 < b.length && b[i + 1] == 0) i++;
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------ FLAC / Ogg

    private static String flac(DataInputStream in) throws IOException {
        while (true) {
            int header = in.readUnsignedByte();
            byte[] l = bytes(in, 3);
            int len = u24(l, 0);
            if ((header & 0x7f) == 4) return vorbisComment(bytes(in, len), 0);
            if ((header & 0x80) != 0) return null;
            skip(in, len);
        }
    }

    private static String ogg(DataInputStream in) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        int packetIndex = 0;
        long serial = -1;
        boolean first = true;
        while (true) {
            if (!first && !starts(bytes(in, 4), "OggS")) return null;
            first = false;
            byte[] h = bytes(in, 23);
            long s = u32le(h, 10);
            if (serial < 0) serial = s;
            byte[] lacing = bytes(in, h[22] & 0xff);
            for (byte value : lacing) {
                int n = value & 0xff;
                if (s != serial) {
                    skip(in, n);
                    continue;
                }
                packet.write(bytes(in, n));
                if (packet.size() > MAX) return null;
                if (n < 255) {
                    if (packetIndex == 1) {
                        byte[] p = packet.toByteArray();
                        if (p.length > 8 && starts(p, "OpusTags")) return vorbisComment(p, 8);
                        if (p.length > 7 && p[0] == 3) return vorbisComment(p, 7);
                        return null;
                    }
                    packetIndex++;
                    packet.reset();
                }
            }
        }
    }

    private static String vorbisComment(byte[] b, int p) {
        p += 4 + (int) u32le(b, p);
        long count = u32le(b, p);
        p += 4;
        for (long i = 0; i < count && p + 4 <= b.length; i++) {
            int len = (int) u32le(b, p);
            p += 4;
            if (len < 0 || len > b.length - p) break;
            String entry = new String(b, p, len, StandardCharsets.UTF_8);
            p += len;
            int eq = entry.indexOf('=');
            if (eq > 0 && isLyricsKey(entry.substring(0, eq))) {
                String text = clean(entry.substring(eq + 1));
                if (text != null) return text;
            }
        }
        return null;
    }

    // -------------------------------------------------------------------- MP4

    private static String mp4(DataInputStream in) throws IOException {
        while (true) {
            byte[] h = bytes(in, 8);
            long size = u32(h, 0);
            long header = 8;
            if (size == 1) {
                size = in.readLong();
                header = 16;
            }
            if (size < header) return null;
            if (new String(h, 4, 4, StandardCharsets.ISO_8859_1).equals("moov")) {
                if (size - header > MAX) return null;
                byte[] moov = bytes(in, (int) (size - header));
                return atoms(moov, 0, moov.length, new String[] {"udta", "meta", "ilst", "\u00a9lyr", "data"}, 0);
            }
            skip(in, size - header);
        }
    }

    private static String atoms(byte[] b, int from, int to, String[] path, int depth) {
        int p = from;
        while (p + 8 <= to) {
            long size = u32(b, p);
            if (size < 8 || size > to - p) return null;
            int end = p + (int) size;
            if (new String(b, p + 4, 4, StandardCharsets.ISO_8859_1).equals(path[depth])) {
                if (depth == path.length - 1) {
                    if (end - p < 16) return null;
                    Charset cs = (u32(b, p + 8) & 0xffffff) == 2 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8;
                    return clean(new String(b, p + 16, end - p - 16, cs));
                }
                // "meta" atomunda çocuklardan önce 4 baytlık sürüm alanı bulunur
                int child = p + 8 + (path[depth].equals("meta") ? 4 : 0);
                return atoms(b, child, end, path, depth + 1);
            }
            p = end;
        }
        return null;
    }

    // ------------------------------------------------------------ yardımcılar

    private static boolean isLyricsKey(String key) {
        String k = key.trim().toUpperCase(Locale.ROOT);
        return k.equals("LYRICS") || k.equals("UNSYNCEDLYRICS") || k.equals("UNSYNCED LYRICS")
                || k.equals("SYNCEDLYRICS");
    }

    private static String clean(String s) {
        String t = s.replace("\u0000", "").replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').trim();
        return t.isEmpty() ? null : t;
    }

    private static byte[] bytes(DataInputStream in, int n) throws IOException {
        if (n < 0 || n > MAX) throw new IOException("boyut");
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    private static void skip(InputStream in, long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) throw new IOException("son");
                s = 1;
            }
            n -= s;
        }
    }

    private static boolean starts(byte[] b, String s) {
        if (b.length < s.length()) return false;
        for (int i = 0; i < s.length(); i++) if (b[i] != (byte) s.charAt(i)) return false;
        return true;
    }

    private static int syncsafe(byte[] b, int p) {
        return (b[p] & 0x7f) << 21 | (b[p + 1] & 0x7f) << 14 | (b[p + 2] & 0x7f) << 7 | (b[p + 3] & 0x7f);
    }

    private static int u24(byte[] b, int p) {
        return (b[p] & 0xff) << 16 | (b[p + 1] & 0xff) << 8 | (b[p + 2] & 0xff);
    }

    private static long u32(byte[] b, int p) {
        return ((long) (b[p] & 0xff) << 24) | u24(b, p + 1);
    }

    private static long u32le(byte[] b, int p) {
        return (b[p] & 0xffL) | (b[p + 1] & 0xffL) << 8 | (b[p + 2] & 0xffL) << 16 | (b[p + 3] & 0xffL) << 24;
    }
}

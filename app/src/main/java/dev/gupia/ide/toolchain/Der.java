package dev.gupia.ide.toolchain;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Minimal DER encoder used for the generated signing certificate and the
 * PKCS#7 block in the v1 JAR signature. Keeping it here avoids pulling
 * BouncyCastle into the app.
 */
public final class Der {

    private Der() {
    }

    public static byte[] sequence(byte[]... parts) {
        return tlv(0x30, concat(parts));
    }

    public static byte[] set(byte[]... parts) {
        return tlv(0x31, setContent(parts));
    }

    public static byte[] setContent(byte[]... parts) {
        List<byte[]> sorted = new ArrayList<>(Arrays.asList(parts));
        sorted.sort(Der::compare);
        return concat(sorted.toArray(new byte[0][]));
    }

    public static byte[] explicit(int tag, byte[] content) {
        return tlv(0xA0 | tag, content);
    }

    public static byte[] integer(long value) {
        return integer(BigInteger.valueOf(value));
    }

    public static byte[] integer(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return tlv(0x02, bytes);
    }

    public static byte[] oid(String dotted) {
        String[] parts = dotted.split("\\.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int first = Integer.parseInt(parts[0]) * 40 + Integer.parseInt(parts[1]);
        writeBase128(out, first);
        for (int i = 2; i < parts.length; i++) {
            writeBase128(out, Long.parseLong(parts[i]));
        }
        return tlv(0x06, out.toByteArray());
    }

    public static byte[] utf8(String value) {
        return tlv(0x0C, value.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] printable(String value) {
        return tlv(0x13, value.getBytes(StandardCharsets.US_ASCII));
    }

    public static byte[] time(Date date) {
        java.util.Calendar calendar = java.util.Calendar.getInstance(
                TimeZone.getTimeZone("UTC"), Locale.US);
        calendar.setTime(date);
        int year = calendar.get(java.util.Calendar.YEAR);
        SimpleDateFormat format = new SimpleDateFormat(
                year >= 1950 && year <= 2049 ? "yyMMddHHmmss'Z'" : "yyyyMMddHHmmss'Z'",
                Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(year >= 1950 && year <= 2049 ? 0x17 : 0x18,
                format.format(date).getBytes(StandardCharsets.US_ASCII));
    }

    public static byte[] bitString(byte[] data) {
        byte[] content = new byte[data.length + 1];
        content[0] = 0;
        System.arraycopy(data, 0, content, 1, data.length);
        return tlv(0x03, content);
    }

    public static byte[] octetString(byte[] data) {
        return tlv(0x04, data);
    }

    public static byte[] nullValue() {
        return new byte[]{0x05, 0x00};
    }

    public static byte[] bool(boolean value) {
        return new byte[]{0x01, 0x01, (byte) (value ? 0xFF : 0x00)};
    }

    public static byte[] raw(byte[] bytes) {
        return bytes;
    }

    public static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            if (part != null) {
                size += part.length;
            }
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            if (part != null) {
                System.arraycopy(part, 0, out, offset, part.length);
                offset += part.length;
            }
        }
        return out;
    }

    public static byte[] tlv(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(content.length + 6);
        out.write(tag);
        writeLength(out, content.length);
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static void writeLength(ByteArrayOutputStream out, int length) {
        if (length < 0x80) {
            out.write(length);
            return;
        }
        int bytes = 0;
        int value = length;
        while (value > 0) {
            bytes++;
            value >>>= 8;
        }
        out.write(0x80 | bytes);
        for (int i = bytes - 1; i >= 0; i--) {
            out.write((length >>> (8 * i)) & 0xFF);
        }
    }

    private static void writeBase128(ByteArrayOutputStream out, long value) {
        int groups = 1;
        long temp = value;
        while (temp > 0x7F) {
            groups++;
            temp >>>= 7;
        }
        for (int i = groups - 1; i >= 0; i--) {
            int b = (int) ((value >>> (7 * i)) & 0x7F);
            if (i != 0) {
                b |= 0x80;
            }
            out.write(b);
        }
    }

    private static int compare(byte[] a, byte[] b) {
        int min = Math.min(a.length, b.length);
        for (int i = 0; i < min; i++) {
            int cmp = (a[i] & 0xFF) - (b[i] & 0xFF);
            if (cmp != 0) {
                return cmp;
            }
        }
        return a.length - b.length;
    }
}

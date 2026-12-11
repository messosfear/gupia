package dev.gupia.ide.util;

/**
 * Small RFC 4648 encoder. java.util.Base64 is only available from API 26 and
 * android.util.Base64 cannot be used in desktop unit tests.
 */
public final class Base64Util {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private Base64Util() {
    }

    public static String encode(byte[] data) {
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 3 <= data.length) {
            int value = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8)
                    | (data[i + 2] & 0xFF);
            out.append(ALPHABET[(value >>> 18) & 0x3F]);
            out.append(ALPHABET[(value >>> 12) & 0x3F]);
            out.append(ALPHABET[(value >>> 6) & 0x3F]);
            out.append(ALPHABET[value & 0x3F]);
            i += 3;
        }
        int remaining = data.length - i;
        if (remaining == 1) {
            int value = (data[i] & 0xFF) << 16;
            out.append(ALPHABET[(value >>> 18) & 0x3F]);
            out.append(ALPHABET[(value >>> 12) & 0x3F]);
            out.append("==");
        } else if (remaining == 2) {
            int value = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            out.append(ALPHABET[(value >>> 18) & 0x3F]);
            out.append(ALPHABET[(value >>> 12) & 0x3F]);
            out.append(ALPHABET[(value >>> 6) & 0x3F]);
            out.append('=');
        }
        return out.toString();
    }
}

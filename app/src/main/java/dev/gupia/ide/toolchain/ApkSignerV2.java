package dev.gupia.ide.toolchain;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the APK Signature Scheme v2 block. v2 signs the whole archive, so it
 * also protects the manifest and resources that the v1 JAR signature does not
 * cover.
 */
public final class ApkSignerV2 {

    private static final int V2_BLOCK_ID = 0x7109871a;
    private static final byte[] MAGIC = "APK Sig Block 42".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final int CHUNK_SIZE = 1024 * 1024;

    private ApkSignerV2() {
    }

    public static File sign(File input, File output, SigningConfig config, LineConsumer log)
            throws Exception {
        long length = input.length();
        try (RandomAccessFile raf = new RandomAccessFile(input, "r")) {
            Eocd eocd = findEocd(raf, length);
            if (eocd.cdOffset == 0xFFFFFFFFL || eocd.cdSize == 0xFFFFFFFFL) {
                throw new IOException("ZIP64 APKs are not supported");
            }
            List<byte[]> chunks = new ArrayList<>();
            digestChunks(raf, 0, eocd.cdOffset, chunks);
            digestChunks(raf, eocd.cdOffset, eocd.cdSize, chunks);

            byte[] eocdBytes = readRange(raf, eocd.offset, (int) (length - eocd.offset));
            writeLe32(eocdBytes, 16, (int) eocd.cdOffset);
            chunks.add(chunkDigest(eocdBytes));
            byte[] topDigest = topDigest(chunks);

            byte[] signedData = signedData(config, topDigest);
            Signature signature = Signature.getInstance(
                    SigningAlgorithms.jcaSignature(config.privateKey));
            signature.initSign(config.privateKey);
            signature.update(signedData);
            byte[] signatureBytes = signature.sign();

            byte[] v2Value = v2Value(config, signedData, signatureBytes);
            byte[] signingBlock = signingBlock(v2Value);
            long newCdOffset = eocd.cdOffset + signingBlock.length;

            try (BufferedOutputStream out = new BufferedOutputStream(
                    new FileOutputStream(output))) {
                copyRange(raf, 0, eocd.cdOffset, out);
                out.write(signingBlock);
                copyRange(raf, eocd.cdOffset, eocd.cdSize, out);
                writeLe32(eocdBytes, 16, (int) newCdOffset);
                out.write(eocdBytes);
            }
            if (log != null) {
                log.line("v2 signature written");
            }
        }
        return output;
    }

    private static byte[] signedData(SigningConfig config, byte[] digest) throws Exception {
        int algorithm = SigningAlgorithms.apkSignatureSchemeId(config.privateKey);
        byte[] digests = pair(algorithm, digest);
        byte[] certificates = lengthPrefixed(config.certificate.getEncoded());
        byte[] attributes = new byte[0];
        return sequence(digests, certificates, attributes, new byte[0]);
    }

    private static byte[] v2Value(SigningConfig config, byte[] signedData,
                                  byte[] signatureBytes) {
        int algorithm = SigningAlgorithms.apkSignatureSchemeId(config.privateKey);
        byte[] signatures = pair(algorithm, signatureBytes);
        byte[] publicKey = config.certificate.getPublicKey().getEncoded();
        byte[] signer = sequence(signedData, signatures, publicKey);
        return sequence(sequence(signer));
    }

    private static byte[] pair(int algorithm, byte[] value) {
        byte[] out = new byte[12 + value.length];
        writeLe32(out, 0, 8 + value.length);
        writeLe32(out, 4, algorithm);
        writeLe32(out, 8, value.length);
        System.arraycopy(value, 0, out, 12, value.length);
        return out;
    }

    private static byte[] sequence(byte[]... elements) {
        int size = 0;
        for (byte[] element : elements) {
            size += 4 + element.length;
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] element : elements) {
            writeLe32(out, offset, element.length);
            offset += 4;
            System.arraycopy(element, 0, out, offset, element.length);
            offset += element.length;
        }
        return out;
    }

    private static byte[] signingBlock(byte[] v2Value) {
        byte[] pair = concat(le64(4 + v2Value.length), le32(V2_BLOCK_ID), v2Value);
        long size = pair.length + 8 + MAGIC.length;
        return concat(le64(size), pair, le64(size), MAGIC);
    }

    private static byte[] topDigest(List<byte[]> chunks) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((byte) 0x5a);
        digest.update(le32(chunks.size()));
        for (byte[] chunk : chunks) {
            digest.update(chunk);
        }
        return digest.digest();
    }

    private static void digestChunks(RandomAccessFile raf, long start, long length,
                                     List<byte[]> out) throws Exception {
        byte[] buffer = new byte[CHUNK_SIZE];
        long offset = start;
        long end = start + length;
        while (offset < end) {
            int size = (int) Math.min(CHUNK_SIZE, end - offset);
            raf.seek(offset);
            raf.readFully(buffer, 0, size);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((byte) 0xa5);
            digest.update(le32(size));
            digest.update(buffer, 0, size);
            out.add(digest.digest());
            offset += size;
        }
    }

    private static Eocd findEocd(RandomAccessFile raf, long length) throws IOException {
        int tailSize = (int) Math.min(65557, length);
        byte[] tail = new byte[tailSize];
        raf.seek(length - tailSize);
        raf.readFully(tail);
        for (int i = tailSize - 22; i >= 0; i--) {
            if (readLe32(tail, i) != 0x06054b50) {
                continue;
            }
            int commentLength = readLe16(tail, i + 20);
            if (i + 22 + commentLength != tailSize) {
                continue;
            }
            long cdSize = readLe32(tail, i + 12) & 0xFFFFFFFFL;
            long cdOffset = readLe32(tail, i + 16) & 0xFFFFFFFFL;
            Eocd eocd = new Eocd();
            eocd.offset = length - tailSize + i;
            eocd.cdSize = cdSize;
            eocd.cdOffset = cdOffset;
            return eocd;
        }
        throw new IOException("End of central directory not found");
    }

    private static void copyRange(RandomAccessFile raf, long start, long length,
                                  java.io.OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long offset = start;
        long end = start + length;
        while (offset < end) {
            int size = (int) Math.min(buffer.length, end - offset);
            raf.seek(offset);
            raf.readFully(buffer, 0, size);
            out.write(buffer, 0, size);
            offset += size;
        }
    }

    private static byte[] readRange(RandomAccessFile raf, long start, int length)
            throws IOException {
        byte[] bytes = new byte[length];
        raf.seek(start);
        raf.readFully(bytes);
        return bytes;
    }

    private static byte[] chunkDigest(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((byte) 0xa5);
        digest.update(le32(data.length));
        digest.update(data);
        return digest.digest();
    }

    private static byte[] lengthPrefixed(byte[] data) {
        return concat(le32(data.length), data);
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static byte[] le32(int value) {
        return new byte[]{(byte) value, (byte) (value >>> 8), (byte) (value >>> 16),
                (byte) (value >>> 24)};
    }

    private static byte[] le64(long value) {
        byte[] out = new byte[8];
        for (int i = 0; i < 8; i++) {
            out[i] = (byte) (value >>> (8 * i));
        }
        return out;
    }

    private static int readLe32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static int readLe16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static void writeLe32(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
        data[offset + 2] = (byte) (value >>> 16);
        data[offset + 3] = (byte) (value >>> 24);
    }

    private static final class Eocd {
        long offset;
        long cdSize;
        long cdOffset;
    }
}

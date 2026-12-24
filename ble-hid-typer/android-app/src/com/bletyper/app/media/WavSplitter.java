package com.bletyper.app.media;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java 16kHz / 16-bit / Mono PCM WAV validator and auto-splitter.
 * Keeps every chunk strictly below DeepSeek {@code /v1/tools/asr} limits (120s / 8 MiB)
 * by capping at 110 seconds and 7.5 MiB (aligned to 2-byte PCM frame boundaries).
 * Strictly zero Android SDK dependencies.
 */
public final class WavSplitter {

    public static final int SAMPLE_RATE = 16000;
    public static final int CHANNELS = 1;
    public static final int BITS_PER_SAMPLE = 16;
    public static final int BYTES_PER_SAMPLE = CHANNELS * (BITS_PER_SAMPLE / 8); // 2 bytes
    public static final int BYTES_PER_SECOND = SAMPLE_RATE * BYTES_PER_SAMPLE;   // 32,000 bytes/s
    public static final int WAV_HEADER_SIZE = 44;

    public static final int MAX_CHUNK_DURATION_SECONDS = 110;
    public static final int MAX_CHUNK_PCM_BYTES_BY_DURATION = MAX_CHUNK_DURATION_SECONDS * BYTES_PER_SECOND; // 3,520,000
    public static final int MAX_CHUNK_FILE_BYTES = (7 * 1024 * 1024) + (512 * 1024); // 7.5 MiB = 7,864,320
    public static final int MAX_CHUNK_PCM_BYTES_BY_SIZE = MAX_CHUNK_FILE_BYTES - WAV_HEADER_SIZE; // 7,864,276

    /**
     * Effective maximum PCM bytes per chunk: min(110s, 7.5 MiB - 44B), aligned down to 2-byte frame boundary.
     */
    public static final int MAX_CHUNK_PCM_BYTES =
            alignDownToFrame(Math.min(MAX_CHUNK_PCM_BYTES_BY_DURATION, MAX_CHUNK_PCM_BYTES_BY_SIZE));

    private WavSplitter() {
    }

    /**
     * Validated PCM data location within a WAV byte buffer or file.
     */
    public static final class PcmRange {
        public final long dataOffset;
        public final long dataLength;
        public final int sampleRate;
        public final int channels;
        public final int bitsPerSample;

        public PcmRange(long dataOffset, long dataLength, int sampleRate, int channels, int bitsPerSample) {
            this.dataOffset = dataOffset;
            this.dataLength = dataLength;
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.bitsPerSample = bitsPerSample;
        }

        public long durationMs() {
            return (dataLength * 1000L) / BYTES_PER_SECOND;
        }
    }

    /**
     * Creates a standard 44-byte RIFF/WAVE header for 16kHz / 16-bit / Mono PCM audio.
     */
    public static byte[] createWavHeader(int pcmDataLength) {
        if (pcmDataLength < 0) {
            throw new IllegalArgumentException("PCM data length must be non-negative: " + pcmDataLength);
        }
        if (pcmDataLength % BYTES_PER_SAMPLE != 0) {
            throw new IllegalArgumentException("PCM data length must be aligned to 2-byte frames: " + pcmDataLength);
        }
        long riffChunkSize = 36L + pcmDataLength;
        if (riffChunkSize > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("PCM data length exceeds 32-bit RIFF limit");
        }

        byte[] header = new byte[WAV_HEADER_SIZE];
        // RIFF chunk descriptor
        header[0] = 'R';
        header[1] = 'I';
        header[2] = 'F';
        header[3] = 'F';
        writeIntLE(header, 4, (int) riffChunkSize);
        header[8] = 'W';
        header[9] = 'A';
        header[10] = 'V';
        header[11] = 'E';

        // fmt sub-chunk
        header[12] = 'f';
        header[13] = 'm';
        header[14] = 't';
        header[15] = ' ';
        writeIntLE(header, 16, 16); // Subchunk1Size for PCM
        writeShortLE(header, 20, 1); // AudioFormat = 1 (PCM)
        writeShortLE(header, 22, CHANNELS);
        writeIntLE(header, 24, SAMPLE_RATE);
        writeIntLE(header, 28, BYTES_PER_SECOND);
        writeShortLE(header, 32, BYTES_PER_SAMPLE); // BlockAlign
        writeShortLE(header, 34, BITS_PER_SAMPLE);

        // data sub-chunk
        header[36] = 'd';
        header[37] = 'a';
        header[38] = 't';
        header[39] = 'a';
        writeIntLE(header, 40, pcmDataLength);
        return header;
    }

    /**
     * Wraps raw 16kHz / 16-bit / Mono PCM bytes with a valid 44-byte WAV header.
     */
    public static byte[] wrapPcmAsWav(byte[] pcmBytes) {
        if (pcmBytes == null) {
            throw new IllegalArgumentException("PCM bytes must not be null");
        }
        byte[] header = createWavHeader(pcmBytes.length);
        byte[] out = new byte[WAV_HEADER_SIZE + pcmBytes.length];
        System.arraycopy(header, 0, out, 0, WAV_HEADER_SIZE);
        System.arraycopy(pcmBytes, 0, out, WAV_HEADER_SIZE, pcmBytes.length);
        return out;
    }

    /**
     * Validates a 16kHz / 16-bit / Mono PCM WAV buffer (including optional extra chunks like LIST/JUNK)
     * and locates the raw PCM data range. Throws {@link IllegalArgumentException} on invalid or truncated data.
     */
    public static PcmRange validateAndFindPcmRange(byte[] wavBytes) {
        if (wavBytes == null || wavBytes.length < WAV_HEADER_SIZE) {
            throw new IllegalArgumentException("Invalid WAV data: buffer shorter than 44-byte header");
        }
        if (!matchesAscii(wavBytes, 0, "RIFF")) {
            throw new IllegalArgumentException("Invalid WAV header: missing RIFF signature");
        }
        if (!matchesAscii(wavBytes, 8, "WAVE")) {
            throw new IllegalArgumentException("Invalid WAV header: missing WAVE signature");
        }
        long riffSize = readUnsignedIntLE(wavBytes, 4);
        if (riffSize < 36) {
            throw new IllegalArgumentException("Invalid WAV header: RIFF chunk size too small (" + riffSize + ")");
        }
        if (riffSize + 8L > wavBytes.length) {
            throw new IllegalArgumentException(
                    "Truncated WAV data: RIFF declares " + (riffSize + 8L) + " bytes, actual " + wavBytes.length);
        }

        long riffEnd = Math.min(wavBytes.length, riffSize + 8L);
        int pos = 12;
        boolean fmtFound = false;
        boolean dataFound = false;
        int dataOffset = -1;
        int dataLength = -1;

        while (pos < riffEnd) {
            if (pos + 8L > riffEnd) {
                throw new IllegalArgumentException("Truncated WAV sub-chunk header at offset " + pos);
            }
            String chunkId = new String(wavBytes, pos, 4, StandardCharsets.US_ASCII);
            long chunkSize = readUnsignedIntLE(wavBytes, pos + 4);
            long chunkDataStart = pos + 8L;
            long chunkDataEnd = chunkDataStart + chunkSize;
            if (chunkDataEnd > wavBytes.length) {
                throw new IllegalArgumentException(
                        "Truncated WAV chunk '" + chunkId + "': declares " + chunkSize + " bytes");
            }

            if ("fmt ".equals(chunkId)) {
                if (chunkSize < 16) {
                    throw new IllegalArgumentException("Invalid WAV fmt chunk size: " + chunkSize);
                }
                int audioFormat = readUnsignedShortLE(wavBytes, pos + 8);
                int channels = readUnsignedShortLE(wavBytes, pos + 10);
                int sampleRate = (int) readUnsignedIntLE(wavBytes, pos + 12);
                int byteRate = (int) readUnsignedIntLE(wavBytes, pos + 16);
                int blockAlign = readUnsignedShortLE(wavBytes, pos + 20);
                int bitsPerSample = readUnsignedShortLE(wavBytes, pos + 22);

                validateFormat(audioFormat, channels, sampleRate, byteRate, blockAlign, bitsPerSample);
                fmtFound = true;
            } else if ("data".equals(chunkId)) {
                if (chunkSize > Integer.MAX_VALUE - WAV_HEADER_SIZE) {
                    throw new IllegalArgumentException("WAV data chunk too large for in-memory buffer");
                }
                if (chunkSize % BYTES_PER_SAMPLE != 0) {
                    throw new IllegalArgumentException("WAV data length not aligned to 16-bit mono frames: " + chunkSize);
                }
                dataOffset = (int) chunkDataStart;
                dataLength = (int) chunkSize;
                dataFound = true;
                break;
            }

            long nextPos = chunkDataEnd + ((chunkSize & 1L) != 0 ? 1L : 0L);
            if (nextPos > riffEnd && (chunkSize & 1L) != 0 && chunkDataEnd == riffEnd) {
                nextPos = riffEnd;
            }
            pos = (int) nextPos;
        }

        if (!fmtFound) {
            throw new IllegalArgumentException("Invalid WAV data: missing fmt chunk");
        }
        if (!dataFound) {
            throw new IllegalArgumentException("Invalid WAV data: missing data chunk");
        }
        return new PcmRange(dataOffset, dataLength, SAMPLE_RATE, CHANNELS, BITS_PER_SAMPLE);
    }

    /**
     * Validates a WAV file on disk using streaming header inspection without loading full PCM into memory.
     */
    public static PcmRange validateAndFindPcmRange(File wavFile) throws IOException {
        if (wavFile == null || !wavFile.exists() || !wavFile.isFile()) {
            throw new IllegalArgumentException("WAV file does not exist: " + wavFile);
        }
        try (RandomAccessFile raf = new RandomAccessFile(wavFile, "r")) {
            return validateAndFindPcmRange(raf);
        }
    }

    public static long getDurationMs(byte[] wavBytes) {
        return validateAndFindPcmRange(wavBytes).durationMs();
    }

    public static long getDurationMs(File wavFile) throws IOException {
        return validateAndFindPcmRange(wavFile).durationMs();
    }

    /**
     * Splits a validated 16kHz/16-bit/Mono WAV byte array into valid WAV chunks,
     * each strictly &lt;= 110 seconds and &lt;= 7.5 MiB.
     */
    public static List<byte[]> splitBytes(byte[] wavBytes) {
        return splitBytes(wavBytes, MAX_CHUNK_PCM_BYTES);
    }

    /**
     * Splits a validated WAV byte array using a custom max PCM chunk size (clamped to {@link #MAX_CHUNK_PCM_BYTES}
     * and aligned down to 2-byte frame boundary).
     */
    public static List<byte[]> splitBytes(byte[] wavBytes, int maxChunkPcmBytes) {
        int effectiveMax = resolveEffectiveMaxPcmBytes(maxChunkPcmBytes);
        PcmRange range = validateAndFindPcmRange(wavBytes);
        int dataOffset = (int) range.dataOffset;
        int totalPcm = (int) range.dataLength;

        if (totalPcm == 0) {
            return Collections.singletonList(createWavHeader(0));
        }

        if (totalPcm <= effectiveMax
                && dataOffset == WAV_HEADER_SIZE
                && wavBytes.length == WAV_HEADER_SIZE + totalPcm) {
            byte[] copy = new byte[wavBytes.length];
            System.arraycopy(wavBytes, 0, copy, 0, wavBytes.length);
            return Collections.singletonList(copy);
        }

        List<byte[]> chunks = new ArrayList<>();
        int offset = 0;
        while (offset < totalPcm) {
            int chunkPcmLen = Math.min(effectiveMax, totalPcm - offset);
            byte[] header = createWavHeader(chunkPcmLen);
            byte[] chunk = new byte[WAV_HEADER_SIZE + chunkPcmLen];
            System.arraycopy(header, 0, chunk, 0, WAV_HEADER_SIZE);
            System.arraycopy(wavBytes, dataOffset + offset, chunk, WAV_HEADER_SIZE, chunkPcmLen);
            chunks.add(chunk);
            offset += chunkPcmLen;
        }
        return chunks;
    }

    /**
     * Streams and splits a WAV file on disk into one or more valid WAV files in {@code outDir}.
     */
    public static List<File> splitFile(File wavFile, File outDir) throws IOException {
        return splitFile(wavFile, outDir, MAX_CHUNK_PCM_BYTES);
    }

    public static List<File> splitFile(File wavFile, File outDir, int maxChunkPcmBytes) throws IOException {
        if (wavFile == null || !wavFile.exists() || !wavFile.isFile()) {
            throw new IllegalArgumentException("WAV file does not exist: " + wavFile);
        }
        if (outDir == null) {
            throw new IllegalArgumentException("Output directory must not be null");
        }
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("Failed to create output directory: " + outDir.getAbsolutePath());
        }

        int effectiveMax = resolveEffectiveMaxPcmBytes(maxChunkPcmBytes);
        String baseName = stripExtension(wavFile.getName());
        List<File> outFiles = new ArrayList<>();

        try (RandomAccessFile raf = new RandomAccessFile(wavFile, "r")) {
            PcmRange range = validateAndFindPcmRange(raf);
            long totalPcm = range.dataLength;
            long remaining = totalPcm;
            long currentOffset = range.dataOffset;
            int partIndex = 1;
            byte[] ioBuf = new byte[32 * 1024];

            if (totalPcm == 0) {
                File partFile = new File(outDir, String.format("%s_part%02d.wav", baseName, partIndex));
                try (FileOutputStream fos = new FileOutputStream(partFile)) {
                    fos.write(createWavHeader(0));
                }
                outFiles.add(partFile);
                return outFiles;
            }

            while (remaining > 0) {
                int chunkPcmLen = (int) Math.min(effectiveMax, remaining);
                File partFile = new File(outDir, String.format("%s_part%02d.wav", baseName, partIndex++));
                raf.seek(currentOffset);
                try (FileOutputStream fos = new FileOutputStream(partFile)) {
                    fos.write(createWavHeader(chunkPcmLen));
                    int left = chunkPcmLen;
                    while (left > 0) {
                        int toRead = Math.min(ioBuf.length, left);
                        int read = raf.read(ioBuf, 0, toRead);
                        if (read <= 0) {
                            throw new IOException("Unexpected EOF while splitting WAV file");
                        }
                        fos.write(ioBuf, 0, read);
                        left -= read;
                    }
                }
                outFiles.add(partFile);
                currentOffset += chunkPcmLen;
                remaining -= chunkPcmLen;
            }
        }
        return outFiles;
    }

    /**
     * Joins chunked ASR transcripts into a single coherent string without dropping text.
     */
    public static String joinTranscripts(List<String> parts) {
        if (parts == null || parts.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part == null) {
                continue;
            }
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                char prev = sb.charAt(sb.length() - 1);
                char next = trimmed.charAt(0);
                if (isAsciiWordChar(prev) && isAsciiWordChar(next)) {
                    sb.append(' ');
                }
            }
            sb.append(trimmed);
        }
        return sb.toString();
    }

    private static PcmRange validateAndFindPcmRange(RandomAccessFile raf) throws IOException {
        long fileLen = raf.length();
        if (fileLen < WAV_HEADER_SIZE) {
            throw new IllegalArgumentException("Invalid WAV file: shorter than 44 bytes");
        }
        byte[] riffHead = new byte[12];
        raf.seek(0);
        raf.readFully(riffHead);
        if (!matchesAscii(riffHead, 0, "RIFF")) {
            throw new IllegalArgumentException("Invalid WAV file: missing RIFF signature");
        }
        if (!matchesAscii(riffHead, 8, "WAVE")) {
            throw new IllegalArgumentException("Invalid WAV file: missing WAVE signature");
        }
        long riffSize = readUnsignedIntLE(riffHead, 4);
        if (riffSize < 36) {
            throw new IllegalArgumentException("Invalid WAV file: RIFF size too small (" + riffSize + ")");
        }
        if (riffSize + 8L > fileLen) {
            throw new IllegalArgumentException(
                    "Truncated WAV file: RIFF declares " + (riffSize + 8L) + " bytes, actual " + fileLen);
        }

        long riffEnd = Math.min(fileLen, riffSize + 8L);
        long pos = 12L;
        boolean fmtFound = false;
        boolean dataFound = false;
        long dataOffset = -1L;
        long dataLength = -1L;
        byte[] chunkHead = new byte[8];

        while (pos < riffEnd) {
            if (pos + 8L > riffEnd) {
                throw new IllegalArgumentException("Truncated WAV sub-chunk header at offset " + pos);
            }
            raf.seek(pos);
            raf.readFully(chunkHead);
            String chunkId = new String(chunkHead, 0, 4, StandardCharsets.US_ASCII);
            long chunkSize = readUnsignedIntLE(chunkHead, 4);
            long chunkDataStart = pos + 8L;
            long chunkDataEnd = chunkDataStart + chunkSize;
            if (chunkDataEnd > fileLen) {
                throw new IllegalArgumentException(
                        "Truncated WAV chunk '" + chunkId + "': declares " + chunkSize + " bytes");
            }

            if ("fmt ".equals(chunkId)) {
                if (chunkSize < 16) {
                    throw new IllegalArgumentException("Invalid WAV fmt chunk size: " + chunkSize);
                }
                byte[] fmt = new byte[16];
                raf.readFully(fmt);
                int audioFormat = readUnsignedShortLE(fmt, 0);
                int channels = readUnsignedShortLE(fmt, 2);
                int sampleRate = (int) readUnsignedIntLE(fmt, 4);
                int byteRate = (int) readUnsignedIntLE(fmt, 8);
                int blockAlign = readUnsignedShortLE(fmt, 12);
                int bitsPerSample = readUnsignedShortLE(fmt, 14);
                validateFormat(audioFormat, channels, sampleRate, byteRate, blockAlign, bitsPerSample);
                fmtFound = true;
            } else if ("data".equals(chunkId)) {
                if (chunkSize % BYTES_PER_SAMPLE != 0) {
                    throw new IllegalArgumentException("WAV data length not aligned to 16-bit mono frames: " + chunkSize);
                }
                dataOffset = chunkDataStart;
                dataLength = chunkSize;
                dataFound = true;
                break;
            }

            long nextPos = chunkDataEnd + ((chunkSize & 1L) != 0 ? 1L : 0L);
            if (nextPos > riffEnd && (chunkSize & 1L) != 0 && chunkDataEnd == riffEnd) {
                nextPos = riffEnd;
            }
            pos = nextPos;
        }

        if (!fmtFound) {
            throw new IllegalArgumentException("Invalid WAV file: missing fmt chunk");
        }
        if (!dataFound) {
            throw new IllegalArgumentException("Invalid WAV file: missing data chunk");
        }
        return new PcmRange(dataOffset, dataLength, SAMPLE_RATE, CHANNELS, BITS_PER_SAMPLE);
    }

    private static void validateFormat(
            int audioFormat,
            int channels,
            int sampleRate,
            int byteRate,
            int blockAlign,
            int bitsPerSample) {
        if (audioFormat != 1) {
            throw new IllegalArgumentException("Unsupported WAV audio format (expected PCM=1): " + audioFormat);
        }
        if (channels != CHANNELS) {
            throw new IllegalArgumentException("Unsupported WAV channel count (expected mono=1): " + channels);
        }
        if (sampleRate != SAMPLE_RATE) {
            throw new IllegalArgumentException("Unsupported WAV sample rate (expected 16000Hz): " + sampleRate);
        }
        if (bitsPerSample != BITS_PER_SAMPLE) {
            throw new IllegalArgumentException("Unsupported WAV bit depth (expected 16-bit): " + bitsPerSample);
        }
        if (blockAlign != BYTES_PER_SAMPLE || byteRate != BYTES_PER_SECOND) {
            throw new IllegalArgumentException(
                    "Inconsistent WAV fmt parameters: blockAlign=" + blockAlign + ", byteRate=" + byteRate);
        }
    }

    private static int resolveEffectiveMaxPcmBytes(int requested) {
        if (requested < BYTES_PER_SAMPLE) {
            throw new IllegalArgumentException("Max chunk PCM bytes must be >= " + BYTES_PER_SAMPLE);
        }
        int clamped = Math.min(requested, MAX_CHUNK_PCM_BYTES);
        return alignDownToFrame(clamped);
    }

    private static int alignDownToFrame(int bytes) {
        return bytes - (bytes % BYTES_PER_SAMPLE);
    }

    private static boolean matchesAscii(byte[] buf, int offset, String ascii) {
        for (int i = 0; i < ascii.length(); i++) {
            if (buf[offset + i] != (byte) ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int readUnsignedShortLE(byte[] buf, int offset) {
        return (buf[offset] & 0xFF) | ((buf[offset + 1] & 0xFF) << 8);
    }

    private static long readUnsignedIntLE(byte[] buf, int offset) {
        return (buf[offset] & 0xFFL)
                | ((buf[offset + 1] & 0xFFL) << 8)
                | ((buf[offset + 2] & 0xFFL) << 16)
                | ((buf[offset + 3] & 0xFFL) << 24);
    }

    private static void writeShortLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
    }

    private static void writeIntLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private static boolean isAsciiWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}

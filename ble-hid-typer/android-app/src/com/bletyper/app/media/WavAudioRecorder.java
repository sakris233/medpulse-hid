package com.bletyper.app.media;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Native Android {@link AudioRecord} recorder capturing 16kHz / 16-bit / Mono PCM directly
 * into {@code cacheDir/audio/*.wav} with real-time disk persistence and final RIFF/WAVE header patching.
 */
public class WavAudioRecorder {

    public static final String AUDIO_SUBDIR = "audio";
    private static final long PROGRESS_INTERVAL_MS = 100L;
    private static final long FLUSH_INTERVAL_BYTES = WavSplitter.BYTES_PER_SECOND; // flush ~every 1 second

    public interface OnProgressListener {
        void onProgress(long durationMs, float amplitudeNormalized);
        void onError(String message);
    }

    private AudioRecord audioRecord;
    private Thread recordThread;
    private File outputFile;
    private volatile boolean recording = false;
    private volatile long totalPcmBytes = 0L;
    private OnProgressListener listener;

    public static File getAudioDir(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("Context must not be null");
        }
        File dir = new File(context.getCacheDir(), AUDIO_SUBDIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Starts recording into a fresh {@code .wav} file under {@code cacheDir/audio/}.
     * Returns {@code true} if recording started, or {@code false} after reporting an error via {@code listener}.
     */
    public synchronized boolean start(Context context, OnProgressListener progressListener) {
        if (recording) {
            return true;
        }
        if (context == null) {
            notifyError(progressListener, "录音启动失败：上下文为空");
            return false;
        }
        this.listener = progressListener;
        this.totalPcmBytes = 0L;

        int minBuf = AudioRecord.getMinBufferSize(
                WavSplitter.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) {
            notifyError(progressListener, "当前设备不支持 16kHz 单声道 PCM 录音");
            return false;
        }
        int bufferSize = Math.max(minBuf * 2, 4096);
        if (bufferSize % WavSplitter.BYTES_PER_SAMPLE != 0) {
            bufferSize += WavSplitter.BYTES_PER_SAMPLE - (bufferSize % WavSplitter.BYTES_PER_SAMPLE);
        }

        File targetFile;
        try {
            File dir = getAudioDir(context);
            targetFile = new File(dir, "rec_" + System.currentTimeMillis() + ".wav");
            try (FileOutputStream initOut = new FileOutputStream(targetFile)) {
                initOut.write(WavSplitter.createWavHeader(0));
                initOut.flush();
            }
        } catch (IOException e) {
            notifyError(progressListener, "无法创建录音文件：" + e.getMessage());
            return false;
        }

        AudioRecord recorder;
        try {
            recorder = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    WavSplitter.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize);
        } catch (SecurityException se) {
            safeDelete(targetFile);
            notifyError(progressListener, "未授予麦克风录音权限，请在系统设置中允许录音");
            return false;
        } catch (Exception e) {
            safeDelete(targetFile);
            notifyError(progressListener, "初始化录音设备失败：" + e.getMessage());
            return false;
        }

        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            recorder.release();
            safeDelete(targetFile);
            notifyError(progressListener, "麦克风初始化失败，可能正被其他应用占用");
            return false;
        }

        try {
            recorder.startRecording();
        } catch (SecurityException se) {
            recorder.release();
            safeDelete(targetFile);
            notifyError(progressListener, "未授予麦克风录音权限，无法开始录音");
            return false;
        } catch (IllegalStateException ise) {
            recorder.release();
            safeDelete(targetFile);
            notifyError(progressListener, "启动录音失败：" + ise.getMessage());
            return false;
        }

        this.audioRecord = recorder;
        this.outputFile = targetFile;
        this.recording = true;

        final int readBufSize = bufferSize;
        this.recordThread = new Thread(() -> runRecordLoop(recorder, targetFile, readBufSize), "WavAudioRecorder");
        this.recordThread.start();
        return true;
    }

    /**
     * Stops recording cleanly, patches the 44-byte RIFF/WAVE header with final PCM length,
     * and returns the finalized {@code .wav} file (or {@code null} if not recording).
     */
    public synchronized File stop() {
        if (!recording && audioRecord == null) {
            return outputFile;
        }
        recording = false;
        stopAndReleaseRecorder();
        joinRecordThread();

        File finished = outputFile;
        if (finished != null && finished.exists()) {
            try {
                patchWavHeader(finished, totalPcmBytes);
            } catch (IOException e) {
                notifyError(listener, "写入 WAV 文件头失败：" + e.getMessage());
            }
        }
        return finished;
    }

    /**
     * Cancels the current recording and deletes the incomplete temporary file.
     */
    public synchronized void cancel() {
        recording = false;
        stopAndReleaseRecorder();
        joinRecordThread();
        if (outputFile != null) {
            safeDelete(outputFile);
            outputFile = null;
        }
        totalPcmBytes = 0L;
    }

    public boolean isRecording() {
        return recording;
    }

    public long getCurrentDurationMs() {
        return (totalPcmBytes * 1000L) / WavSplitter.BYTES_PER_SECOND;
    }

    public synchronized File getOutputFile() {
        return outputFile;
    }

    private void runRecordLoop(AudioRecord recorder, File targetFile, int readBufSize) {
        byte[] buffer = new byte[readBufSize];
        long bytesSinceFlush = 0L;
        long lastProgressAt = 0L;

        try (FileOutputStream fos = new FileOutputStream(targetFile, true)) {
            while (recording) {
                int read = recorder.read(buffer, 0, buffer.length);
                if (read > 0) {
                    int alignedRead = read - (read % WavSplitter.BYTES_PER_SAMPLE);
                    if (alignedRead > 0) {
                        fos.write(buffer, 0, alignedRead);
                        totalPcmBytes += alignedRead;
                        bytesSinceFlush += alignedRead;
                        if (bytesSinceFlush >= FLUSH_INTERVAL_BYTES) {
                            fos.flush();
                            bytesSinceFlush = 0L;
                        }
                        long now = System.currentTimeMillis();
                        if (now - lastProgressAt >= PROGRESS_INTERVAL_MS) {
                            lastProgressAt = now;
                            float amp = computeNormalizedAmplitude(buffer, alignedRead);
                            OnProgressListener cb = listener;
                            if (cb != null) {
                                cb.onProgress(getCurrentDurationMs(), amp);
                            }
                        }
                    }
                } else if (read < 0) {
                    if (recording) {
                        notifyError(listener, "录音读取异常 (code=" + read + ")");
                        recording = false;
                    }
                    break;
                }
            }
            fos.flush();
        } catch (IOException e) {
            if (recording) {
                notifyError(listener, "录音写入本地磁盘失败：" + e.getMessage());
                recording = false;
            }
        }
    }

    private void stopAndReleaseRecorder() {
        AudioRecord rec = this.audioRecord;
        this.audioRecord = null;
        if (rec != null) {
            try {
                if (rec.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop();
                }
            } catch (IllegalStateException ignored) {
            } finally {
                try {
                    rec.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void joinRecordThread() {
        Thread t = this.recordThread;
        this.recordThread = null;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(2000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void patchWavHeader(File wavFile, long recordedPcmBytes) throws IOException {
        long actualPcm = Math.max(0L, wavFile.length() - WavSplitter.WAV_HEADER_SIZE);
        long pcmLen = recordedPcmBytes > 0 ? Math.min(recordedPcmBytes, actualPcm) : actualPcm;
        pcmLen = pcmLen - (pcmLen % WavSplitter.BYTES_PER_SAMPLE);
        if (pcmLen > Integer.MAX_VALUE - WavSplitter.WAV_HEADER_SIZE) {
            throw new IOException("录音文件超出 WAV 长度上限");
        }
        byte[] header = WavSplitter.createWavHeader((int) pcmLen);
        try (RandomAccessFile raf = new RandomAccessFile(wavFile, "rw")) {
            raf.seek(0L);
            raf.write(header);
            if (wavFile.length() > WavSplitter.WAV_HEADER_SIZE + pcmLen) {
                raf.setLength(WavSplitter.WAV_HEADER_SIZE + pcmLen);
            }
        }
    }

    private static float computeNormalizedAmplitude(byte[] pcmBytes, int length) {
        if (length < 2) {
            return 0f;
        }
        double sumSquares = 0.0;
        int sampleCount = length / 2;
        for (int i = 0; i + 1 < length; i += 2) {
            short sample = (short) ((pcmBytes[i] & 0xFF) | (pcmBytes[i + 1] << 8));
            double norm = sample / 32768.0;
            sumSquares += norm * norm;
        }
        double rms = Math.sqrt(sumSquares / sampleCount);
        // Scale gently for visual voice-meter responsiveness and clamp to [0, 1]
        float scaled = (float) Math.min(1.0, rms * 3.0);
        return Math.max(0f, scaled);
    }

    private static void notifyError(OnProgressListener cb, String message) {
        if (cb != null) {
            cb.onError(message);
        }
    }

    private static void safeDelete(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}

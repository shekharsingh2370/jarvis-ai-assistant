package com.jarvis.assistant.core;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pure on-device MFCC + Pitch + Spectral voiceprint engine for JARVIS Voice Lock.
 */
public class VoiceBiometrics {
    private static final int SAMPLE_RATE = 16000;
    private static final int FFT_SIZE = 512;
    private static final int HOP_SIZE = 160;
    private static final int NUM_MEL = 24;
    private static final int NUM_MFCC = 13;

    private static final float[][] MEL_FILTERS = buildMelFilterbank();
    private static final float[] HAMMING = buildHamming();

    public interface LevelCallback { void onLevel(float level); }

    public static class FeatureVector {
        public final float[] vector;
        public final float pitchHz;
        public FeatureVector(float[] vector, float pitchHz) {
            this.vector = vector;
            this.pitchHz = pitchHz;
        }
    }

    public static class CaptureResult {
        public final int voicedFrames;
        public final FeatureVector features;
        public CaptureResult(int voicedFrames, FeatureVector features) {
            this.voicedFrames = voicedFrames;
            this.features = features;
        }
    }

    public static class MatchResult {
        public final boolean matched;
        public final float finalScore;
        public final float pitchScore;
        public final String reason;
        public MatchResult(boolean matched, float finalScore, float pitchScore, String reason) {
            this.matched = matched;
            this.finalScore = finalScore;
            this.pitchScore = pitchScore;
            this.reason = reason;
        }
    }

    public static CaptureResult recordSample(long durationMs, LevelCallback cb) {
        int minBuf = Math.max(FFT_SIZE * 4,
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
        int totalSamples = (int) ((SAMPLE_RATE * durationMs) / 1000L);
        short[] output = new short[totalSamples];
        int written = 0;

        AudioRecord recorder = null;
        int[] sources = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        for (int src : sources) {
            try {
                AudioRecord candidate = new AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                );
                if (candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                    recorder = candidate;
                    break;
                } else {
                    candidate.release();
                }
            } catch (Exception ignored) {}
        }
        if (recorder == null) {
            return new CaptureResult(0, null);
        }

        short[] chunk = new short[512];
        try {
            recorder.startRecording();
            while (written < totalSamples) {
                int read = recorder.read(chunk, 0, Math.min(chunk.length, totalSamples - written));
                if (read > 0) {
                    double sumSq = 0;
                    for (int i = 0; i < read; i++) {
                        short s = chunk[i];
                        output[written + i] = s;
                        float norm = Math.abs(s / 32768f);
                        sumSq += norm * norm;
                    }
                    written += read;
                    float rms = (float) Math.sqrt(sumSq / read);
                    if (cb != null) cb.onLevel(Math.min(1f, rms * 4.5f));
                } else break;
            }
        } finally {
            try { recorder.stop(); } catch (Exception ignored) {}
            recorder.release();
        }
        short[] actual = (written == output.length) ? output : Arrays.copyOf(output, written);
        return extractFeatures(actual);
    }

    public static FeatureVector averageProfiles(List<FeatureVector> samples) {
        int dim = samples.get(0).vector.length;
        float[] mean = new float[dim];
        float pitchSum = 0f;
        int pitchCount = 0;
        for (FeatureVector s : samples) {
            for (int i = 0; i < dim; i++) mean[i] += s.vector[i];
            if (s.pitchHz >= 55f && s.pitchHz <= 420f) { pitchSum += s.pitchHz; pitchCount++; }
        }
        for (int i = 0; i < dim; i++) mean[i] /= samples.size();
        l2Normalize(mean);
        return new FeatureVector(mean, pitchCount > 0 ? pitchSum / pitchCount : 0f);
    }

    public static MatchResult verify(CaptureResult cand, Prefs.VoiceProfile enrolled, float threshold) {
        if (cand.features == null || cand.voicedFrames < 6) {
            return new MatchResult(false, 0f, 0f, "Aawaz saaf sunai nahi di. Thoda zor se bolo.");
        }
        float cosSim = Math.max(0f, Math.min(1f, cosine(cand.features.vector, enrolled.vector)));
        float pitchScore = cosSim;
        if (enrolled.pitchHz > 55f && cand.features.pitchHz > 55f) {
            pitchScore = Math.min(enrolled.pitchHz, cand.features.pitchHz) / Math.max(enrolled.pitchHz, cand.features.pitchHz);
        }
        float finalScore = Math.max(0f, Math.min(1f, cosSim * 0.82f + pitchScore * 0.18f));
        boolean ok = finalScore >= threshold && cosSim >= (threshold - 0.05f);
        String msg = ok
            ? "Voice Verified (" + (int) (finalScore * 100) + "%)"
            : "Voice Mismatch (" + (int) (finalScore * 100) + "% < " + (int) (threshold * 100) + "%)";
        return new MatchResult(ok, finalScore, pitchScore, msg);
    }

    private static CaptureResult extractFeatures(short[] pcm) {
        if (pcm.length < FFT_SIZE * 2) return new CaptureResult(0, null);
        float[] sig = new float[pcm.length];
        float maxAbs = 1e-5f;
        for (int i = 0; i < pcm.length; i++) {
            float v = pcm[i] / 32768f;
            sig[i] = v;
            if (Math.abs(v) > maxAbs) maxAbs = Math.abs(v);
        }
        if (maxAbs < 0.015f) return new CaptureResult(0, null);

        float[] pre = new float[sig.length];
        pre[0] = sig[0];
        for (int i = 1; i < sig.length; i++) pre[i] = sig[i] - 0.97f * sig[i - 1];

        List<Float> energies = new ArrayList<>();
        for (int idx = 0; idx + FFT_SIZE <= pre.length; idx += HOP_SIZE) {
            float e = 0f;
            for (int j = 0; j < FFT_SIZE; j++) e += sig[idx + j] * sig[idx + j];
            energies.add((float) Math.sqrt(e / FFT_SIZE));
        }
        if (energies.isEmpty()) return new CaptureResult(0, null);
        List<Float> sorted = new ArrayList<>(energies);
        Collections.sort(sorted);
        float floor = sorted.get(Math.min(sorted.size() - 1, (int) (sorted.size() * 0.2f)));
        float peak = sorted.get(sorted.size() - 1);
        float thresh = Math.max(0.018f, Math.max(floor * 2.1f, peak * 0.16f));

        List<float[]> mfccList = new ArrayList<>();
        List<Float> pitches = new ArrayList<>();
        float zcrSum = 0f, centSum = 0f;
        float[] real = new float[FFT_SIZE], imag = new float[FFT_SIZE], power = new float[FFT_SIZE / 2 + 1];

        int frameIdx = 0;
        for (int idx = 0; idx + FFT_SIZE <= pre.length; idx += HOP_SIZE, frameIdx++) {
            if (energies.get(frameIdx) >= thresh) {
                int zcr = 0;
                for (int j = 0; j < FFT_SIZE; j++) {
                    real[j] = pre[idx + j] * HAMMING[j];
                    imag[j] = 0f;
                    if (j > 0 && ((sig[idx + j] >= 0) != (sig[idx + j - 1] >= 0))) zcr++;
                }
                zcrSum += (float) zcr / FFT_SIZE;
                fft(real, imag);
                float num = 0f, den = 1e-9f;
                for (int k = 0; k <= FFT_SIZE / 2; k++) {
                    float p = real[k] * real[k] + imag[k] * imag[k];
                    power[k] = p;
                    float mag = (float) Math.sqrt(p);
                    num += k * mag;
                    den += mag;
                }
                centSum += (num / den) / (FFT_SIZE / 2f);

                float[] melLog = new float[NUM_MEL];
                for (int m = 0; m < NUM_MEL; m++) {
                    float sum = 1e-9f;
                    for (int k = 0; k <= FFT_SIZE / 2; k++) sum += power[k] * MEL_FILTERS[m][k];
                    melLog[m] = (float) Math.log(sum);
                }
                float[] mfcc = new float[NUM_MFCC];
                for (int c = 1; c <= NUM_MFCC; c++) {
                    double s = 0;
                    for (int m = 0; m < NUM_MEL; m++) s += melLog[m] * Math.cos(Math.PI * c * (m + 0.5) / NUM_MEL);
                    mfcc[c - 1] = (float) s;
                }
                mfccList.add(mfcc);

                float f0 = estimatePitch(sig, idx, FFT_SIZE);
                if (f0 >= 60f && f0 <= 400f) pitches.add(f0);
            }
        }

        int count = mfccList.size();
        if (count < 5) return new CaptureResult(count, null);
        float[] mean = new float[NUM_MFCC], std = new float[NUM_MFCC];
        for (float[] f : mfccList) for (int c = 0; c < NUM_MFCC; c++) mean[c] += f[c];
        for (int c = 0; c < NUM_MFCC; c++) mean[c] /= count;
        for (float[] f : mfccList) for (int c = 0; c < NUM_MFCC; c++) { float d = f[c] - mean[c]; std[c] += d * d; }
        for (int c = 0; c < NUM_MFCC; c++) std[c] = (float) Math.sqrt(std[c] / count);

        float[] combined = new float[NUM_MFCC * 2 + 2];
        for (int c = 0; c < NUM_MFCC; c++) {
            combined[c] = mean[c];
            combined[NUM_MFCC + c] = std[c] * 0.55f;
        }
        combined[NUM_MFCC * 2] = (zcrSum / count) * 6f;
        combined[NUM_MFCC * 2 + 1] = (centSum / count) * 4f;
        l2Normalize(combined);

        float medianPitch = 0f;
        if (!pitches.isEmpty()) {
            Collections.sort(pitches);
            medianPitch = pitches.get(pitches.size() / 2);
        }
        return new CaptureResult(count, new FeatureVector(combined, medianPitch));
    }

    private static float estimatePitch(float[] sig, int offset, int len) {
        int minLag = SAMPLE_RATE / 400, maxLag = Math.min(len - 1, SAMPLE_RATE / 65);
        float zero = 0f;
        for (int i = 0; i < len; i++) zero += sig[offset + i] * sig[offset + i];
        if (zero < 1e-4f) return 0f;
        int bestLag = -1;
        float bestCorr = 0f;
        for (int lag = minLag; lag <= maxLag; lag++) {
            float corr = 0f;
            for (int i = 0; i < len - lag; i++) corr += sig[offset + i] * sig[offset + i + lag];
            float norm = corr / zero;
            if (norm > bestCorr) { bestCorr = norm; bestLag = lag; }
        }
        return (bestLag > 0 && bestCorr > 0.35f) ? ((float) SAMPLE_RATE / bestLag) : 0f;
    }

    private static float[] buildHamming() {
        float[] h = new float[FFT_SIZE];
        for (int i = 0; i < FFT_SIZE; i++) h[i] = (float) (0.54 - 0.46 * Math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1)));
        return h;
    }

    private static float[][] buildMelFilterbank() {
        double lowMel = 2595.0 * Math.log10(1.0 + 80.0 / 700.0);
        double highMel = 2595.0 * Math.log10(1.0 + 7600.0 / 700.0);
        int[] bins = new int[NUM_MEL + 2];
        for (int i = 0; i < bins.length; i++) {
            double mel = lowMel + (highMel - lowMel) * i / (NUM_MEL + 1);
            double hz = 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0);
            bins[i] = Math.max(0, Math.min(FFT_SIZE / 2, (int) ((FFT_SIZE + 1) * hz / SAMPLE_RATE)));
        }
        float[][] bank = new float[NUM_MEL][FFT_SIZE / 2 + 1];
        for (int m = 0; m < NUM_MEL; m++) {
            for (int k = bins[m]; k < bins[m + 1]; k++)
                if (bins[m + 1] > bins[m]) bank[m][k] = (float) (k - bins[m]) / (bins[m + 1] - bins[m]);
            for (int k = bins[m + 1]; k <= bins[m + 2]; k++)
                if (bins[m + 2] > bins[m + 1]) bank[m][k] = (float) (bins[m + 2] - k) / (bins[m + 2] - bins[m + 1]);
        }
        return bank;
    }

    private static void fft(float[] real, float[] imag) {
        int n = real.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float tr = real[i]; real[i] = real[j]; real[j] = tr;
                float ti = imag[i]; imag[i] = imag[j]; imag[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            float wLenR = (float) Math.cos(ang), wLenI = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float wr = 1f, wi = 0f;
                for (int k = 0; k < len / 2; k++) {
                    float ur = real[i + k], ui = imag[i + k];
                    float vr = real[i + k + len / 2] * wr - imag[i + k + len / 2] * wi;
                    float vi = real[i + k + len / 2] * wi + imag[i + k + len / 2] * wr;
                    real[i + k] = ur + vr; imag[i + k] = ui + vi;
                    real[i + k + len / 2] = ur - vr; imag[i + k + len / 2] = ui - vi;
                    float nwr = wr * wLenR - wi * wLenI;
                    wi = wr * wLenI + wi * wLenR;
                    wr = nwr;
                }
            }
        }
    }

    private static void l2Normalize(float[] v) {
        float sum = 0f;
        for (float x : v) sum += x * x;
        float norm = Math.max(1e-7f, (float) Math.sqrt(sum));
        for (int i = 0; i < v.length; i++) v[i] /= norm;
    }

    private static float cosine(float[] a, float[] b) {
        if (a.length != b.length) return 0f;
        float dot = 0f, na = 0f, nb = 0f;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        float denom = (float) Math.sqrt(na * nb);
        return denom > 1e-7f ? dot / denom : 0f;
    }
}

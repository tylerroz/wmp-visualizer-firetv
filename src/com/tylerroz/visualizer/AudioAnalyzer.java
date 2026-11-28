package com.tylerroz.visualizer;

import android.media.audiofx.Visualizer;
import android.util.Log;

/**
 * Taps the global output mix (audio session 0) and turns each capture into a
 * log-spaced, perceptually-weighted spectrum plus a raw waveform.
 *
 * Captures arrive at ~20 Hz on a binder thread; the renderer pulls the latest
 * snapshot every frame and does its own smoothing.
 */
public class AudioAnalyzer {
    static final String TAG = "Visualizer";
    static final int BINS = 64;      // display spectrum bins
    static final int WAVE = 1024;    // waveform samples (8-bit unsigned, 128 = silence)
    static final float F_LO = 40f, F_HI = 16000f;

    private Visualizer vis;
    private final Object lock = new Object();
    private final float[] spec = new float[BINS];
    private final byte[] wave = new byte[WAVE];
    private volatile String error;

    // Cached FFT bin mapping, rebuilt when capture size / sample rate change
    private int mapSize = -1, mapRate = -1;
    private final int[] kLo = new int[BINS], kHi = new int[BINS];
    private final float[] kCenter = new float[BINS], weight = new float[BINS];
    private float[] mags = new float[0];

    private static final double LOG_FLOOR = Math.log1p(1.5), LOG_CEIL = Math.log1p(128.0);

    public AudioAnalyzer() {
        java.util.Arrays.fill(wave, (byte) 128);
    }

    public String getError() { return error; }

    public synchronized boolean start() {
        if (vis != null) return true;
        try {
            vis = new Visualizer(0); // 0 = global output mix
            vis.setEnabled(false);
            int[] range = Visualizer.getCaptureSizeRange();
            vis.setCaptureSize(Math.min(WAVE, range[1]));
            vis.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            vis.setDataCaptureListener(captureListener, Visualizer.getMaxCaptureRate(), true, true);
            vis.setEnabled(true);
            error = null;
            Log.i(TAG, "audio capture started (size=" + vis.getCaptureSize() + ")");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "audio capture failed", t);
            error = "Audio capture unavailable: " + t.getMessage();
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        if (vis != null) {
            try { vis.setEnabled(false); } catch (Throwable ignored) {}
            vis.release();
            vis = null;
        }
    }

    /** Copies the latest spectrum (0..1 per bin) and waveform into the caller's arrays. */
    public void snapshot(float[] specOut, byte[] waveOut) {
        synchronized (lock) {
            System.arraycopy(spec, 0, specOut, 0, BINS);
            System.arraycopy(wave, 0, waveOut, 0, WAVE);
        }
    }

    private final Visualizer.OnDataCaptureListener captureListener = new Visualizer.OnDataCaptureListener() {
        @Override
        public void onWaveFormDataCapture(Visualizer v, byte[] w, int samplingRate) {
            synchronized (lock) {
                int n = Math.min(w.length, WAVE);
                System.arraycopy(w, 0, wave, 0, n);
                // If capture is shorter than WAVE, stretch the tail so it isn't stale
                for (int i = n; i < WAVE; i++) wave[i] = w[(i * n) / WAVE];
            }
        }

        @Override
        public void onFftDataCapture(Visualizer v, byte[] fft, int samplingRateMilliHz) {
            processFft(fft, samplingRateMilliHz);
        }
    };

    private void processFft(byte[] fft, int rateMilliHz) {
        int size = fft.length;          // capture size N
        int n = size / 2;               // usable bins 1..n-1
        if (size != mapSize || rateMilliHz != mapRate) buildMap(size, rateMilliHz);

        if (mags.length != n) mags = new float[n];
        for (int k = 1; k < n; k++) {
            int re = fft[2 * k], im = fft[2 * k + 1];
            mags[k] = (float) Math.sqrt(re * re + im * im);
        }

        float[] out = new float[BINS];
        for (int b = 0; b < BINS; b++) {
            float m;
            if (kHi[b] < kLo[b]) {
                // Display bin narrower than one FFT bin: interpolate at its center
                float kc = kCenter[b];
                int i = Math.max(1, Math.min(n - 2, (int) kc));
                float f = Math.max(0f, Math.min(1f, kc - i));
                m = mags[i] * (1 - f) + mags[i + 1] * f;
            } else {
                m = 0;
                for (int k = kLo[b]; k <= kHi[b]; k++) m = Math.max(m, mags[k]);
            }
            m *= weight[b];
            double val = (Math.log1p(m) - LOG_FLOOR) / (LOG_CEIL - LOG_FLOOR);
            out[b] = (float) Math.max(0, Math.min(1, val));
        }
        synchronized (lock) {
            System.arraycopy(out, 0, spec, 0, BINS);
        }
    }

    private void buildMap(int size, int rateMilliHz) {
        float binHz = (rateMilliHz / 1000f) / size;
        int n = size / 2;
        double ratio = F_HI / F_LO;
        for (int b = 0; b < BINS; b++) {
            double fLo = F_LO * Math.pow(ratio, (double) b / BINS);
            double fHi = F_LO * Math.pow(ratio, (double) (b + 1) / BINS);
            double fc = F_LO * Math.pow(ratio, (b + 0.5) / BINS);
            kLo[b] = clamp((int) Math.ceil(fLo / binHz), 1, n - 1);
            kHi[b] = clamp((int) Math.floor(fHi / binHz), 1, n - 1);
            kCenter[b] = (float) (fc / binHz);
            // Gentle high-frequency tilt: music energy falls off with frequency
            weight[b] = (float) Math.pow(fc / 200.0, 0.35);
        }
        mapSize = size;
        mapRate = rateMilliHz;
        Log.i(TAG, "fft map: size=" + size + " binHz=" + binHz);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}

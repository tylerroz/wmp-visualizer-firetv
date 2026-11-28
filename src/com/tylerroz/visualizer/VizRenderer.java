package com.tylerroz.visualizer;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Feedback renderer: each preset is a fragment shader that reads the previous
 * frame (uPrev) plus audio uniforms and writes the next frame into a ping-pong
 * framebuffer, which is then blitted to the screen.
 */
public class VizRenderer implements GLSurfaceView.Renderer {
    interface Listener { void onPresetChanged(String name, boolean auto, String error); }

    static final String TAG = "Visualizer";
    static final String[][] PRESETS = {
            {"tunnel.frag", "Spectral Tunnel"},
            {"plasma.frag", "Plasma Pulse"},
            {"scope.frag", "Scope Bloom"},
            {"kaleido.frag", "Kaleido Bars"},
            {"starburst.frag", "Starburst"},
    };
    static final String[] UNIFORMS = {
            "uPrev", "uSpec", "uWave", "uRes", "uTime", "uPhase",
            "uBass", "uMid", "uTreb", "uLevel", "uBeat"};
    static final float AUTO_CYCLE_SEC = 45f;

    private final Context ctx;
    private final AudioAnalyzer audio;
    private final Listener listener;

    private final int[] programs = new int[PRESETS.length];
    private final int[][] locs = new int[PRESETS.length][];
    private final String[] errors = new String[PRESETS.length];
    private int blitProg, blitTexLoc, vbo;
    private final int[] fbo = new int[2], tex = new int[2];
    private int specTex, waveTex, width, height, src;
    private boolean fbosReady;

    private int current = 0;
    private volatile boolean auto = true;
    private final AtomicInteger pendingStep = new AtomicInteger(0);
    private boolean announce = true;
    private float time, phase, sinceSwitch;
    private long lastNanos;

    // Audio state (GL thread only)
    private final float[] rawSpec = new float[AudioAnalyzer.BINS], spec = new float[AudioAnalyzer.BINS];
    private final byte[] rawWave = new byte[AudioAnalyzer.WAVE];
    private final float[] wave = new float[AudioAnalyzer.WAVE];
    private final ByteBuffer specBuf = ByteBuffer.allocateDirect(AudioAnalyzer.BINS);
    private final ByteBuffer waveBuf = ByteBuffer.allocateDirect(AudioAnalyzer.WAVE);
    private final float[] bandPeak = {0.3f, 0.3f, 0.3f};
    private final float[] bands = new float[3];
    private int bassEnd, midEnd;
    private float level, beat, bassAvg, sinceBeat;

    public VizRenderer(Context ctx, AudioAnalyzer audio, Listener listener) {
        this.ctx = ctx;
        this.audio = audio;
        this.listener = listener;
        java.util.Arrays.fill(wave, 0.5f);
        // Band split points on the log-spaced display bins: bass < 250 Hz, mid < 2 kHz
        double ratio = AudioAnalyzer.F_HI / AudioAnalyzer.F_LO;
        bassEnd = (int) Math.round(AudioAnalyzer.BINS * Math.log(250 / AudioAnalyzer.F_LO) / Math.log(ratio));
        midEnd = (int) Math.round(AudioAnalyzer.BINS * Math.log(2000 / AudioAnalyzer.F_LO) / Math.log(ratio));
    }

    // ---- controls (any thread) ----
    public void step(int dir) { pendingStep.addAndGet(dir); }
    public void toggleAuto() { auto = !auto; announce = true; }

    // ---- GL lifecycle ----
    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        fbosReady = false;
        String common = readAsset("shaders/common.glsl");
        String vert = readAsset("shaders/quad.vert");
        for (int i = 0; i < PRESETS.length; i++) {
            String[] err = new String[1];
            programs[i] = buildProgram(vert, common + "\n" + readAsset("shaders/" + PRESETS[i][0]), err);
            errors[i] = err[0];
            locs[i] = new int[UNIFORMS.length];
            if (programs[i] != 0) {
                for (int u = 0; u < UNIFORMS.length; u++)
                    locs[i][u] = GLES30.glGetUniformLocation(programs[i], UNIFORMS[u]);
            }
        }
        blitProg = buildProgram(vert, readAsset("shaders/blit.frag"), new String[1]);
        blitTexLoc = GLES30.glGetUniformLocation(blitProg, "uTex");

        float[] quad = {-1, -1, 1, -1, -1, 1, 1, 1};
        FloatBuffer fb = ByteBuffer.allocateDirect(quad.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(quad).position(0);
        int[] ids = new int[1];
        GLES30.glGenBuffers(1, ids, 0);
        vbo = ids[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.length * 4, fb, GLES30.GL_STATIC_DRAW);

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        specTex = makeDataTexture(AudioAnalyzer.BINS);
        waveTex = makeDataTexture(AudioAnalyzer.WAVE);

        if (programs[current] == 0) current = nextValid(current, 1);
        announce = true;
        lastNanos = System.nanoTime();
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        width = w;
        height = h;
        if (fbosReady) {
            GLES30.glDeleteFramebuffers(2, fbo, 0);
            GLES30.glDeleteTextures(2, tex, 0);
        }
        GLES30.glGenFramebuffers(2, fbo, 0);
        GLES30.glGenTextures(2, tex, 0);
        for (int i = 0; i < 2; i++) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[i]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            setLinearClamp();
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[i]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                    GLES30.GL_TEXTURE_2D, tex[i], 0);
            GLES30.glClearColor(0, 0, 0, 1);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        fbosReady = true;
        Log.i(TAG, "surface " + w + "x" + h);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        long now = System.nanoTime();
        float dt = Math.max(0f, Math.min(0.1f, (now - lastNanos) / 1e9f));
        lastNanos = now;

        updateAudio(dt);
        time += dt;
        phase += dt * (0.3f + 1.5f * bands[0]);
        sinceSwitch += dt;

        int stepReq = pendingStep.getAndSet(0);
        if (stepReq != 0) switchTo(nextValid(current, stepReq > 0 ? 1 : -1));
        else if (auto && sinceSwitch > AUTO_CYCLE_SEC) switchTo(nextValid(current, 1));
        if (announce) {
            announce = false;
            String err = programs[current] == 0 ? errors[current] : null;
            listener.onPresetChanged(PRESETS[current][1], auto, err);
        }

        int dst = 1 - src;
        int prog = programs[current];
        if (prog != 0 && fbosReady) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[dst]);
            GLES30.glViewport(0, 0, width, height);
            GLES30.glUseProgram(prog);
            bindTex(0, tex[src]);
            bindTex(1, specTex);
            bindTex(2, waveTex);
            int[] l = locs[current];
            GLES30.glUniform1i(l[0], 0);
            GLES30.glUniform1i(l[1], 1);
            GLES30.glUniform1i(l[2], 2);
            GLES30.glUniform2f(l[3], width, height);
            GLES30.glUniform1f(l[4], time);
            GLES30.glUniform1f(l[5], phase);
            GLES30.glUniform1f(l[6], bands[0]);
            GLES30.glUniform1f(l[7], bands[1]);
            GLES30.glUniform1f(l[8], bands[2]);
            GLES30.glUniform1f(l[9], level);
            GLES30.glUniform1f(l[10], beat);
            drawQuad();
            src = dst;
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, width, height);
        GLES30.glUseProgram(blitProg);
        bindTex(0, tex[src]);
        GLES30.glUniform1i(blitTexLoc, 0);
        drawQuad();
    }

    // ---- audio smoothing / features ----
    private void updateAudio(float dt) {
        audio.snapshot(rawSpec, rawWave);

        // Fast attack, slower release so 20 Hz captures animate smoothly at 60 fps
        float attack = Math.min(1f, dt * 25f), release = Math.min(1f, dt * 5f);
        specBuf.position(0);
        for (int i = 0; i < spec.length; i++) {
            float t = rawSpec[i];
            spec[i] += (t - spec[i]) * (t > spec[i] ? attack : release);
            specBuf.put((byte) (int) (Math.max(0f, Math.min(1f, spec[i])) * 255f));
        }
        float wk = Math.min(1f, dt * 15f);
        waveBuf.position(0);
        for (int i = 0; i < wave.length; i++) {
            wave[i] += (((rawWave[i] & 0xFF) / 255f) - wave[i]) * wk;
            waveBuf.put((byte) (int) (wave[i] * 255f));
        }
        specBuf.position(0);
        waveBuf.position(0);
        uploadRow(specTex, AudioAnalyzer.BINS, specBuf);
        uploadRow(waveTex, AudioAnalyzer.WAVE, waveBuf);

        // Bands with a slow auto-gain so quiet and loud tracks both move
        float[] raw = {avg(spec, 0, bassEnd), avg(spec, bassEnd, midEnd), avg(spec, midEnd, spec.length)};
        float sum = 0;
        for (int b = 0; b < 3; b++) {
            bandPeak[b] = Math.max(raw[b], Math.max(0.15f, bandPeak[b] - dt * 0.04f));
            float x = Math.min(1f, raw[b] / bandPeak[b]);
            bands[b] = x * x * (3 - 2 * x) * smoothstep(0.02f, 0.12f, raw[b]); // gate near silence
            sum += bands[b];
        }
        level = sum / 3f;

        // Beat: raw bass energy jumping above its running average
        float rb = avg(rawSpec, 0, bassEnd);
        bassAvg += (rb - bassAvg) * Math.min(1f, dt * 1.2f);
        sinceBeat += dt;
        if (rb > bassAvg * 1.25f + 0.03f && rb > 0.1f && sinceBeat > 0.28f) {
            beat = 1f;
            sinceBeat = 0f;
        }
        beat *= (float) Math.exp(-dt * 5.0);
    }

    private static float avg(float[] a, int from, int to) {
        if (to <= from) return 0;
        float s = 0;
        for (int i = from; i < to; i++) s += a[i];
        return s / (to - from);
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    // ---- preset switching ----
    private void switchTo(int idx) {
        current = idx;
        sinceSwitch = 0;
        announce = true;
    }

    private int nextValid(int from, int dir) {
        int n = PRESETS.length;
        for (int i = 1; i <= n; i++) {
            int idx = ((from + dir * i) % n + n) % n;
            if (programs[idx] != 0) return idx;
        }
        return from;
    }

    // ---- GL helpers ----
    private void drawQuad() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void bindTex(int unit, int id) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id);
    }

    private static void setLinearClamp() {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    private static int makeDataTexture(int len) {
        int[] ids = new int[1];
        GLES30.glGenTextures(1, ids, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0]);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, len, 1, 0,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, null);
        setLinearClamp();
        return ids[0];
    }

    private static void uploadRow(int texId, int len, ByteBuffer data) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId);
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, len, 1,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, data);
    }

    private static int compile(int type, String src, String[] err) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            err[0] = GLES30.glGetShaderInfoLog(s);
            GLES30.glDeleteShader(s);
            return 0;
        }
        return s;
    }

    private static int buildProgram(String vert, String frag, String[] err) {
        int vs = compile(GLES30.GL_VERTEX_SHADER, vert, err);
        if (vs == 0) { Log.e(TAG, "vertex shader: " + err[0]); return 0; }
        int fs = compile(GLES30.GL_FRAGMENT_SHADER, frag, err);
        if (fs == 0) { Log.e(TAG, "fragment shader: " + err[0]); return 0; }
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, vs);
        GLES30.glAttachShader(p, fs);
        GLES30.glBindAttribLocation(p, 0, "aPos");
        GLES30.glLinkProgram(p);
        GLES30.glDeleteShader(vs);
        GLES30.glDeleteShader(fs);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            err[0] = GLES30.glGetProgramInfoLog(p);
            Log.e(TAG, "link: " + err[0]);
            GLES30.glDeleteProgram(p);
            return 0;
        }
        return p;
    }

    private String readAsset(String path) {
        try (InputStream in = ctx.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            return out.toString("UTF-8");
        } catch (IOException e) {
            Log.e(TAG, "missing asset " + path, e);
            return "";
        }
    }
}

package com.tylerroz.visualizer;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Remote controls:
 *   Left / Right   previous / next preset
 *   Center (OK)    toggle auto-cycle
 *   Up / Menu      show current preset
 *   Play/Pause     passed through to the playing app (e.g. Spotify)
 */
public class MainActivity extends Activity implements VizRenderer.Listener {
    static final int REQ_AUDIO = 1;
    static final int RENDER_W = 1280, RENDER_H = 720; // TV scaler upsamples to the panel

    private GLSurfaceView gl;
    private VizRenderer renderer;
    private AudioAnalyzer audio;
    private TextView hud;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideHud = new Runnable() {
        @Override public void run() { hud.animate().alpha(0f).setDuration(800); }
    };
    private String lastHud = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        audio = new AudioAnalyzer();
        renderer = new VizRenderer(this, audio, this);

        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(3);
        gl.setPreserveEGLContextOnPause(true);
        gl.getHolder().setFixedSize(RENDER_W, RENDER_H);
        gl.setRenderer(renderer);

        hud = new TextView(this);
        hud.setTextColor(Color.WHITE);
        hud.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        hud.setShadowLayer(8f, 0f, 0f, Color.BLACK);
        hud.setAlpha(0f);

        FrameLayout root = new FrameLayout(this);
        root.addView(gl, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        int m = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 40, getResources().getDisplayMetrics());
        lp.setMargins(m, m, m, m);
        root.addView(hud, lp);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        gl.onResume();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAudio();
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        audio.stop();
        gl.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_AUDIO) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startAudio();
        else showHud("Microphone/audio permission is needed to react to music", 8000);
    }

    private void startAudio() {
        if (!audio.start()) showHud(audio.getError(), 8000);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                renderer.step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                renderer.step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                renderer.toggleAuto();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_MENU:
                showHud(lastHud, 2500);
                return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onPresetChanged(final String name, final boolean auto, final String error) {
        ui.post(new Runnable() {
            @Override public void run() {
                lastHud = name + (auto ? "   ·   auto" : "   ·   locked");
                if (error != null) showHud(name + " failed to compile:\n" + error, 6000);
                else showHud(lastHud, 2500);
            }
        });
    }

    private void showHud(String text, long ms) {
        hud.setText(text);
        hud.animate().cancel();
        hud.setAlpha(1f);
        ui.removeCallbacks(hideHud);
        ui.postDelayed(hideHud, ms);
    }
}

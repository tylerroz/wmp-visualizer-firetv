package com.tylerroz.visualizer;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Remote controls:
 *   Left / Right   previous / next preset
 *   Center (OK)    toggle auto-cycle
 *   Up / Menu      show current preset
 *   Down           show now playing
 *   Play/Pause     passed through to the playing app (e.g. Spotify)
 */
public class MainActivity extends Activity implements VizRenderer.Listener, NowPlaying.Listener {
    static final int REQ_AUDIO = 1;
    static final int RENDER_W = 1280, RENDER_H = 720; // TV scaler upsamples to the panel
    static final long NOW_PLAYING_MS = 8000;

    private GLSurfaceView gl;
    private VizRenderer renderer;
    private AudioAnalyzer audio;
    private NowPlaying nowPlaying;
    private TextView hud;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideHud = new Runnable() {
        @Override public void run() { hud.animate().alpha(0f).setDuration(800); }
    };
    private String lastHud = "";

    // Now-playing card
    private LinearLayout npCard;
    private ImageView npArt;
    private TextView npTitle, npArtist, npAlbum;
    private boolean hasTrack;
    private final Runnable hideCard = new Runnable() {
        @Override public void run() { npCard.animate().alpha(0f).setDuration(1000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        audio = new AudioAnalyzer();
        renderer = new VizRenderer(this, audio, this);
        nowPlaying = new NowPlaying(this, this);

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
        int m = dp(40);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(m, m, m, m);
        root.addView(hud, lp);

        buildNowPlayingCard();
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        int cm = dp(16); // tucked close to the corner
        cardLp.setMargins(cm, cm, cm, cm);
        root.addView(npCard, cardLp);
        setContentView(root);
    }

    private void buildNowPlayingCard() {
        npCard = new LinearLayout(this);
        npCard.setOrientation(LinearLayout.HORIZONTAL);
        npCard.setGravity(Gravity.CENTER_VERTICAL);
        npCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        npCard.setBackgroundColor(0xB0000000);
        npCard.setAlpha(0f);

        npArt = new ImageView(this);
        npArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(104), dp(104));
        artLp.setMarginEnd(dp(18));
        npCard.addView(npArt, artLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        npTitle = cardText(21, Color.WHITE, true);
        npArtist = cardText(17, 0xDDFFFFFF, false);
        npAlbum = cardText(14, 0x99FFFFFF, false);
        texts.addView(npTitle);
        texts.addView(npArtist);
        texts.addView(npAlbum);
        npCard.addView(texts);
    }

    private TextView cardText(int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(520));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        gl.onResume();
        nowPlaying.start();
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
        nowPlaying.stop();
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
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (hasTrack) showCard();
                return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---- VizRenderer.Listener (GL thread) ----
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

    // ---- NowPlaying.Listener (main thread) ----
    @Override
    public void onTrack(NowPlaying.Track t, boolean announce) {
        hasTrack = t != null && t.title != null;
        if (!hasTrack) {
            ui.removeCallbacks(hideCard);
            npCard.animate().alpha(0f).setDuration(600);
            return;
        }
        npTitle.setText(t.title);
        setOrHide(npArtist, t.artist);
        setOrHide(npAlbum, t.album);
        if (t.art != null) {
            npArt.setImageBitmap(t.art);
            npArt.setVisibility(View.VISIBLE);
        } else {
            npArt.setImageDrawable(null);
            npArt.setVisibility(View.GONE);
        }
        if (announce) showCard();
    }

    @Override
    public void onUnavailable(String reason) {
        showHud(reason, 10000);
    }

    private static void setOrHide(TextView v, String s) {
        v.setText(s);
        v.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showCard() {
        npCard.animate().cancel();
        npCard.animate().alpha(1f).setDuration(400);
        ui.removeCallbacks(hideCard);
        ui.postDelayed(hideCard, NOW_PLAYING_MS);
    }

    private void showHud(String text, long ms) {
        hud.setText(text);
        hud.animate().cancel();
        hud.setAlpha(1f);
        ui.removeCallbacks(hideHud);
        ui.postDelayed(hideHud, ms);
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}

package com.tylerroz.visualizer;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Follows the system's active media sessions (Spotify, etc.) and reports the
 * current track: title, artist, album, album art and play state.
 * All callbacks are delivered on the main thread.
 */
public class NowPlaying {
    static final String TAG = "Visualizer";

    public static final class Track {
        public final String pkg, title, artist, album;
        public final Bitmap art;
        public final boolean playing;

        Track(String pkg, String title, String artist, String album, Bitmap art, boolean playing) {
            this.pkg = pkg; this.title = title; this.artist = artist; this.album = album;
            this.art = art; this.playing = playing;
        }

        String key() { return pkg + "|" + title + "|" + artist + "|" + album; }
    }

    public interface Listener {
        /** track is null when nothing is available. announce = track changed or playback resumed. */
        void onTrack(Track track, boolean announce);
        void onUnavailable(String reason);
    }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<MediaController> controllers = new ArrayList<>();
    private MediaSessionManager msm;
    private ComponentName component;

    private String lastKey, lastPkg;
    private boolean lastPlaying;
    private Bitmap lastArt;
    private String artKey;      // key the cached art belongs to
    private Bitmap artCache;
    private String artLoading;  // key currently being fetched

    public NowPlaying(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        component = new ComponentName(ctx, NowPlayingService.class);
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, main);
            setControllers(msm.getActiveSessions(component));
        } catch (SecurityException e) {
            Log.w(TAG, "now playing unavailable: notification listener not enabled");
            msm = null;
            listener.onUnavailable("Track info needs notification access. Run:\nadb shell cmd notification allow_listener "
                    + component.flattenToString());
        }
    }

    public void stop() {
        if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        setControllers(null);
        main.removeCallbacks(refreshRunnable);
        msm = null;
        lastKey = null;
        lastArt = null;
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) { setControllers(list); }
            };

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { scheduleRefresh(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { scheduleRefresh(); }
        @Override public void onSessionDestroyed() {
            if (msm != null) {
                try { setControllers(msm.getActiveSessions(component)); } catch (SecurityException ignored) {}
            }
        }
    };

    private void setControllers(List<MediaController> list) {
        for (MediaController c : controllers) c.unregisterCallback(controllerCallback);
        controllers.clear();
        if (list != null) {
            for (MediaController c : list) {
                c.registerCallback(controllerCallback, main);
                controllers.add(c);
            }
        }
        scheduleRefresh();
    }

    private static boolean isPlaying(MediaController c) {
        PlaybackState s = c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    /** Apps send bursts of metadata updates on a track change (text, then low- and
     *  high-res art); wait for them to settle so stale art never flashes. */
    private static final long SETTLE_MS = 350;
    private final Runnable refreshRunnable = new Runnable() {
        @Override public void run() { refresh(); }
    };

    private void scheduleRefresh() {
        main.removeCallbacks(refreshRunnable);
        main.postDelayed(refreshRunnable, SETTLE_MS);
    }

    /** Pick the playing session (or the last one we showed) and report it. */
    private void refresh() {
        MediaController best = null;
        for (MediaController c : controllers) {
            if (isPlaying(c) && c.getMetadata() != null) { best = c; break; }
        }
        if (best == null) {
            for (MediaController c : controllers) {
                if (c.getPackageName().equals(lastPkg) && c.getMetadata() != null) { best = c; break; }
            }
        }
        if (best == null || best.getMetadata() == null) {
            if (lastKey != null) {
                lastKey = null;
                listener.onTrack(null, false);
            }
            return;
        }

        MediaMetadata md = best.getMetadata();
        MediaDescription desc = md.getDescription();
        String title = first(md.getString(MediaMetadata.METADATA_KEY_TITLE),
                md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE), str(desc.getTitle()));
        String artist = first(md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), str(desc.getSubtitle()));
        String album = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
        boolean playing = isPlaying(best);
        String pkg = best.getPackageName();

        Track probe = new Track(pkg, title, artist, album, null, playing);
        String key = probe.key();

        Bitmap art = first(md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                md.getBitmap(MediaMetadata.METADATA_KEY_ART),
                md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON), desc.getIconBitmap());
        if (art != null) {
            artKey = key;
            artCache = art;
        } else if (key.equals(artKey)) {
            art = artCache;
        } else {
            String uri = first(md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI),
                    md.getString(MediaMetadata.METADATA_KEY_ART_URI),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI),
                    desc.getIconUri() != null ? desc.getIconUri().toString() : null);
            if (uri != null && !key.equals(artLoading)) loadArt(key, uri);
        }

        boolean announce = !key.equals(lastKey) || (playing && !lastPlaying);
        // Apps often send new text first and the new artwork in a later update
        boolean artChanged = (art == null) != (lastArt == null)
                || (art != null && art != lastArt && !art.sameAs(lastArt));
        boolean changed = announce || playing != lastPlaying || artChanged;
        lastKey = key;
        lastPkg = pkg;
        lastPlaying = playing;
        lastArt = art;
        if (changed) {
            Log.i(TAG, "now playing: " + title + " / " + artist + " / " + album
                    + " playing=" + playing + " art=" + (art != null ? art.getWidth() + "x" + art.getHeight() : "none"));
            listener.onTrack(new Track(pkg, title, artist, album, art, playing), announce);
        }
    }

    /** Fetch album art from a URI on a background thread, then re-report the track. */
    private void loadArt(final String key, final String uri) {
        artLoading = key;
        io.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = null;
                try {
                    Uri u = Uri.parse(uri);
                    String scheme = u.getScheme();
                    InputStream in;
                    if ("http".equals(scheme) || "https".equals(scheme)) {
                        HttpURLConnection conn = (HttpURLConnection) new URL(uri).openConnection();
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        in = conn.getInputStream();
                    } else {
                        in = ctx.getContentResolver().openInputStream(u);
                    }
                    try { bmp = BitmapFactory.decodeStream(in); } finally { in.close(); }
                } catch (Exception e) {
                    Log.w(TAG, "album art load failed: " + uri, e);
                }
                final Bitmap result = bmp;
                main.post(new Runnable() {
                    @Override public void run() {
                        artLoading = null;
                        if (result == null) return;
                        artKey = key;
                        artCache = result;
                        if (key.equals(lastKey)) {
                            lastArt = result;
                            Log.i(TAG, "album art loaded " + result.getWidth() + "x" + result.getHeight());
                            // Re-report so the overlay picks up the art, without re-announcing
                            String[] parts = key.split("\\|", -1);
                            listener.onTrack(new Track(parts[0], nul(parts[1]), nul(parts[2]), nul(parts[3]),
                                    result, lastPlaying), false);
                        }
                    }
                });
            }
        });
    }

    @SafeVarargs
    private static <T> T first(T... vals) {
        for (T v : vals) {
            if (v instanceof String ? !((String) v).isEmpty() : v != null) return v;
        }
        return null;
    }

    private static String str(CharSequence cs) { return cs == null ? null : cs.toString(); }
    private static String nul(String s) { return "null".equals(s) ? null : s; }
}

package com.tylerroz.visualizer;

import android.service.notification.NotificationListenerService;

/**
 * Intentionally empty. Android only lets an app read other apps' media
 * sessions (MediaSessionManager.getActiveSessions) if it is an enabled
 * notification listener. Enable once with:
 *
 *   adb shell cmd notification allow_listener com.tylerroz.visualizer/com.tylerroz.visualizer.NowPlayingService
 */
public class NowPlayingService extends NotificationListenerService {
}

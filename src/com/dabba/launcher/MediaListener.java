package com.dabba.launcher;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Android lets the launcher see which song is playing (media sessions are
 * visible to enabled notification listeners). It doesn't read or act on notifications.
 */
public class MediaListener extends NotificationListenerService { }

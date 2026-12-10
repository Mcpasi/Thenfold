package de.thenfold.android;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import de.thenfold.core.Journal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.UUID;

final class MemoryRecapNotifications {
    private static final String CHANNEL = "memory_recaps";
    private static final String PERMISSION_REQUESTED = "recap_permission_requested";
    private static final int NOTIFICATION_ID = 1;
    private static final String OPEN = "de.thenfold.android.OPEN_MEMORY_RECAP";
    private static final String DISMISS = "de.thenfold.android.DISMISS_MEMORY_RECAP";
    private static final String RECAP_SCHEME = "thenfold-recap";

    private MemoryRecapNotifications() { }

    static boolean allowed(Context context) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = notifications.getNotificationChannel(CHANNEL);
        return notifications.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void requestOnFirstEnable(Activity activity, int requestCode) {
        if (lacksPermission(activity) && !permissionRequested(activity)) {
            requestPermission(activity, requestCode);
        }
    }

    static void enable(Activity activity, int requestCode) {
        if (lacksPermission(activity) && (!permissionRequested(activity)
                || activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            requestPermission(activity, requestCode);
            return;
        }
        try {
            activity.startActivity(settingsIntent(activity));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(activity, R.string.error_memory_recap_notification_settings, Toast.LENGTH_LONG).show();
        }
    }

    private static boolean lacksPermission(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    private static boolean permissionRequested(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(PERMISSION_REQUESTED, false);
    }

    private static void requestPermission(Activity activity, int requestCode) {
        activity.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(PERMISSION_REQUESTED, true)
                .apply();
        activity.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, requestCode);
    }

    private static Intent settingsIntent(Context context) {
        createChannel(context);
        if (context.getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL);
        }
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
    }

    static void cancel(Context context) {
        context.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
    }

    static Bitmap loadPhoto(Context context, Path photo) {
        if (photo == null || !allowed(context) || !canShowContent(context)) {
            return null;
        }
        try {
            return PhotoPreview.decode(photo, 320);
        } catch (IOException | RuntimeException error) {
            Log.w("Thenfold", "Could not display the memory recap photo", error);
            return null;
        }
    }

    static void show(Context context, MemoryRecapController.Recap recap, Bitmap photo) {
        if (!allowed(context)) {
            return;
        }
        createChannel(context);
        Context local = localized(context);
        Uri data = Uri.fromParts(RECAP_SCHEME, recap.id.toString(), null);
        Intent open = new Intent(context, MainActivity.class).setAction(OPEN).setData(data)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent dismiss = new Intent(context, MemoryRecapDismissal.class).setAction(DISMISS).setData(data);
        PendingIntent revisit = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent discard = PendingIntent.getBroadcast(context, 0, dismiss, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder notification = neutral(local)
                .setContentIntent(revisit)
                .setDeleteIntent(discard)
                .setAutoCancel(true)
                .setPublicVersion(neutral(local).build())
                .addAction(new Notification.Action.Builder((Icon) null, local.getText(R.string.revisit_prompt),
                        revisit).build());
        if (canShowContent(context)) {
            addPreview(local, notification, recap, photo);
        }
        try {
            context.getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification.build());
        } catch (SecurityException denied) {
            Log.w("Thenfold", "Memory recap notification permission is unavailable", denied);
        }
    }

    static UUID openId(Intent intent) {
        return id(intent, OPEN);
    }

    static UUID dismissId(Intent intent) {
        return id(intent, DISMISS);
    }

    private static UUID id(Intent intent, String action) {
        if (intent == null || !action.equals(intent.getAction())) {
            return null;
        }
        Uri data = intent.getData();
        if (data == null || !RECAP_SCHEME.equals(data.getScheme())) {
            return null;
        }
        try {
            return UUID.fromString(data.getSchemeSpecificPart());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static Context localized(Context context) {
        Configuration configuration = new Configuration();
        configuration.setLocale(AppLanguage.load(context).resolve(context.getResources().getConfiguration().getLocales()));
        return context.createConfigurationContext(configuration);
    }

    private static void createChannel(Context context) {
        Context local = localized(context);
        NotificationChannel channel = new NotificationChannel(CHANNEL, local.getString(R.string.memory_recaps),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private static boolean canShowContent(Context context) {
        return Files.notExists(AppAccess.passwordFile(context));
    }

    private static Notification.Builder neutral(Context local) {
        return new Notification.Builder(local, CHANNEL)
                .setSmallIcon(R.drawable.ic_recap_notification)
                .setColor(local.getColor(R.color.accent))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentTitle(local.getString(R.string.memory_recap))
                .setContentText(local.getString(R.string.memory_recap_notification));
    }

    private static void addPreview(Context local, Notification.Builder notification, MemoryRecapController.Recap recap,
                                   Bitmap photo) {
        String text = recap.excerpt;
        // Check the saved text because shortening an invisible excerpt can add a visible ellipsis.
        if (text.isEmpty() || !Journal.hasRevisitText(recap.revision.text())) {
            text = local.getString(photo == null ? R.string.memory_recap_notification : R.string.photo_entry);
        }
        String date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(local.getResources().getConfiguration().getLocales().get(0))
                .withZone(ZoneId.systemDefault()).format(recap.revision.recordedAt());
        String version = local.getString(R.string.version_label, recap.revision.number(), date);
        notification.setSubText(version).setContentText(text);
        if (photo == null) {
            notification.setStyle(new Notification.BigTextStyle().bigText(text));
        } else {
            notification.setLargeIcon(photo)
                    .setStyle(new Notification.BigPictureStyle().bigPicture(photo).setSummaryText(text));
        }
    }
}

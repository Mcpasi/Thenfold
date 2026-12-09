package de.thenfold.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.UUID;

public final class MemoryRecapDismissal extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        UUID id = MemoryRecapNotifications.dismissId(intent);
        if (id != null) {
            PendingResult result = goAsync();
            MemoryRecapController.get(context).dismissNotification(id, result::finish);
        }
    }
}

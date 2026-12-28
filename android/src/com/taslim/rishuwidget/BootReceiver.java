package com.taslim.rishuwidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After reboot: redraw widgets, reschedule alarms, refetch, restart falling cards. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        WidgetProvider.updateAll(context);
        WidgetProvider.scheduleAlarms(context);
        FallService.startIfEnabled(context);
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ContentStore.fetch(context);
                } finally {
                    WidgetProvider.updateAll(context);
                    WidgetProvider.scheduleAlarms(context);
                    if (pending != null) pending.finish();
                }
            }
        }).start();
    }
}

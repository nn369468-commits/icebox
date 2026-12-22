package com.abdullah.icebox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Safety net: if the watcher service died while apps are still open, bring it back. */
public class KeepAlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (!Store.afterUse(context) || Store.temp(context).isEmpty()) {
                return;
            }
            Intent s = new Intent(context, KeepService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(s);
            } else {
                context.startService(s);
            }
        } catch (Throwable ignored) {
            // Android may refuse a background foreground-service start; the screen restart covers it
        }
    }
}

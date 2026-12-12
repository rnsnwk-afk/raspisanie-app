package kz.ras.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Звонок, перезагрузка телефона, смена времени. */
public class TickReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Auto.WARN.equals(i.getAction())) { Auto.warn(c); return; }
        Updater.update(c);
        Sync.schedule(c);
    }
}

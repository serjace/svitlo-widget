package ua.mk.svitlo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Wakes up on schedule (and after phone restart) to refresh widgets and notifications. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (Notifier.ACTION_TEST.equals(intent.getAction())) {
            String channel = intent.getStringExtra("channel");
            if (Notifier.CH_OUTAGE.equals(channel) || Notifier.CH_SCHEDULE.equals(channel)) {
                Notifier.showTest(ctx, channel);
            }
            return;
        }
        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                Updater.tick(app, false);
                Store st = new Store(app);
                if (st.autoFetchDue(System.currentTimeMillis())) {
                    Updater.requestFetch(app);
                }
            } finally {
                pr.finish();
            }
        }).start();
    }
}

package ua.mk.svitlo;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The big 4×2 widget (SmallWidget reuses this for the square one).
 * Background colour = status. Widgets share the app's selected address.
 * ⇄ switches that selection. Tapping opens the main screen for that address.
 */
public class PowerWidget extends AppWidgetProvider {
    static final String ACTION_SWITCH = "ua.mk.svitlo.SWITCH";
    static final String ACTION_OPEN = "ua.mk.svitlo.WIDGET_OPEN";
    private static final int[] ROWS = {R.id.w_row1, R.id.w_row2, R.id.w_row3, R.id.w_row4};

    /** Tap on ⇄: show the next saved address on this widget. */
    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (ACTION_SWITCH.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return;
            new Store(ctx).cycleWidget(id);
            redrawAll(ctx);
            Updater.notifyListener();
        } else if (ACTION_OPEN.equals(intent.getAction())) {
            try {
                ctx.startActivity(openIntent(ctx, intent.getLongExtra(MainActivity.EXTRA_DOM, 0)));
            } catch (Exception ignored) {
            }
        }
    }

    /** Open the main screen and select the address shown by the tapped widget. */
    private static Intent openIntent(Context ctx, long dom) {
        Intent open = new Intent(ctx, MainActivity.class)
                .setAction("ua.mk.svitlo.OPEN")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (dom > 0) open.putExtra(MainActivity.EXTRA_DOM, dom);
        return open;
    }

    protected boolean small() {
        return false;
    }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        Store st = new Store(ctx);
        Schedule sch = Schedule.load(st);
        ZonedDateTime now = ZonedDateTime.now(Schedule.ZONE);
        for (int id : ids) mgr.updateAppWidget(id, build(ctx, st, sch, now, id, small()));
        Updater.scheduleNext(ctx, st, sch, now);
        Updater.ensurePeriodic(ctx);
        if (st.autoFetchDue(System.currentTimeMillis())) Updater.requestFetch(ctx);
    }

    /** The widget was resized: redraw it. */
    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr, int id, Bundle options) {
        Store st = new Store(ctx);
        mgr.updateAppWidget(id, build(ctx, st, Schedule.load(st), ZonedDateTime.now(Schedule.ZONE), id, small()));
    }

    @Override
    public void onDeleted(Context ctx, int[] ids) {
        Store st = new Store(ctx);
        for (int id : ids) st.removeWidget(id);
    }

    static void updateAll(Context ctx, Store st, Schedule sch, ZonedDateTime now, boolean refreshing) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        for (int id : mgr.getAppWidgetIds(new ComponentName(ctx, PowerWidget.class))) {
            mgr.updateAppWidget(id, build(ctx, st, sch, now, id, false));
        }
        for (int id : mgr.getAppWidgetIds(new ComponentName(ctx, SmallWidget.class))) {
            mgr.updateAppWidget(id, build(ctx, st, sch, now, id, true));
        }
    }

    static void redrawAll(Context ctx) {
        Store st = new Store(ctx);
        updateAll(ctx, st, Schedule.load(st), ZonedDateTime.now(Schedule.ZONE), false);
    }

    /** Redraws one widget (after it was set up). */
    static void updateOne(Context ctx, int id) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        android.appwidget.AppWidgetProviderInfo info = mgr.getAppWidgetInfo(id);
        boolean small = info != null && info.provider != null
                && info.provider.getClassName().endsWith("SmallWidget");
        Store st = new Store(ctx);
        mgr.updateAppWidget(id, build(ctx, st, Schedule.load(st), ZonedDateTime.now(Schedule.ZONE), id, small));
    }

    private static void size(RemoteViews v, int viewId, float dp) {
        v.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_DIP, dp);
    }

    /** On older MIUI, let TextView wrap in the actual host rather than relying on
     * the launcher's height estimate to cap primary text size or force one line. */
    private static boolean legacyMiui() {
        return Build.VERSION.SDK_INT < 29 && ("Xiaomi".equalsIgnoreCase(Build.MANUFACTURER)
                || "Redmi".equalsIgnoreCase(Build.MANUFACTURER)
                || "Redmi".equalsIgnoreCase(Build.BRAND));
    }

    static RemoteViews build(Context ctx, Store st, Schedule sch, ZonedDateTime now, int id, boolean small) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), small ? R.layout.widget_small : R.layout.widget_power);

        Address a = st.widgetAddress(id);

        // Tap = open the app on this widget's address
        long dom = a != null ? a.domId : 0;
        PendingIntent openPi;
        if (Build.VERSION.SDK_INT < 29) {
            // Android 9 and older (MIUI 11 + Nova): opening an activity straight from the widget
            // is silently blocked there, while broadcasts (⇄) work — so go through our receiver.
            Intent o = new Intent(ctx, PowerWidget.class).setAction(ACTION_OPEN)
                    .putExtra(MainActivity.EXTRA_DOM, dom);
            openPi = PendingIntent.getBroadcast(ctx, 3000 + id, o,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        } else {
            openPi = PendingIntent.getActivity(ctx, 1000 + id, openIntent(ctx, dom),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        }
        v.setOnClickPendingIntent(R.id.w_root, openPi);

        Status s = Status.compute(sch, a, now);
        // Status colours are the same in light and dark theme, so fixed values are safe here.
        int on = ctx.getColor(Timeline.contentColor(s.level));
        v.setInt(R.id.w_root, "setBackgroundResource", Timeline.widgetBgRes(s.level));
        v.setInt(R.id.w_pin, "setColorFilter", on);
        v.setTextColor(R.id.w_address, on);
        v.setTextColor(R.id.w_status, on);
        v.setTextColor(R.id.w_detail, on);

        // Which place this is — always clearly visible
        String place = a == null ? "Світло" : a.name;
        if (a != null && !a.queueName().isEmpty() && !place.equals("Черга " + a.queueName())) {
            place += " · " + a.queueName();
        }
        if (a != null && a.uncertain) place += " ?";
        long f = st.fetchedAt();
        if (f > 0 && (st.lastError() > f || System.currentTimeMillis() - f > 45 * 60 * 1000L)) {
            place += " · дані на " + Instant.ofEpochMilli(f).atZone(Schedule.ZONE)
                    .format(DateTimeFormatter.ofPattern("HH:mm"));
        }
        v.setTextViewText(R.id.w_address, place);
        v.setTextViewText(R.id.w_status, widgetTitle(s, small));

        // ⇄ switch: only the ⇄ icon switches the address
        boolean several = st.addresses().size() > 1;
        v.setViewVisibility(R.id.w_switch, several ? View.VISIBLE : View.GONE);
        if (several) {
            boolean lightText = (on & 0x00FFFFFF) == 0x00FFFFFF;
            v.setInt(R.id.w_switch, "setBackgroundResource",
                    lightText ? R.drawable.switch_pill_light : R.drawable.switch_pill_dark);
            v.setInt(R.id.w_switch, "setColorFilter", on);
            Intent sw = new Intent(ctx, PowerWidget.class).setAction(ACTION_SWITCH)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            PendingIntent swPi = PendingIntent.getBroadcast(ctx, 2000 + id, sw,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            v.setOnClickPendingIntent(R.id.w_switch, swPi);
        }

        float k = st.widgetScale();
        if (k <= 0) k = WidgetText.scale(0,ctx.getResources().getConfiguration().fontScale);
        Bundle opts = AppWidgetManager.getInstance(ctx).getAppWidgetOptions(id);
        boolean landscape = ctx.getResources().getConfiguration().orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int width = opts.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH :
                AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int height = opts.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT :
                AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
        if (height <= 0) height = small ? 150 : 160;
        float inner = Math.max(50, (width > 0 ? width : small ? 150 : 300) - (small ? 24 : 28));
        float nameW = Math.max(24, inner - (small ? 21 : 24) - (several ? (small ? 44 : 50) : 0));
        float density = ctx.getResources().getDisplayMetrics().density;
        int pad = height < 120 ? 3 : height < 150 ? 6 : 10;
        v.setViewPadding(R.id.w_root, Math.round((small ? 14 : 16)*density), Math.round(pad*density),
                Math.round((small ? 10 : 12)*density), Math.round(pad*density));
        boolean header = height >= 107 || several;
        v.setViewVisibility(R.id.w_header,header ? View.VISIBLE : View.GONE);
        float name = Fit.size(ctx,place,(small ? 16*k : WidgetText.body(k)),Math.max(12,WidgetText.body(k)*.8f),nameW,true,1);
        // Keep the queue and stale-data warning visible even with a long nickname.
        if (a != null && !Fit.fits(ctx,place,name,nameW,true,1)) {
            String suffix = place.substring(a.name.length());
            String label = a.name;
            while (!label.isEmpty() && !Fit.fits(ctx,label + "…" + suffix,name,nameW,true,1))
                label = label.substring(0,label.offsetByCodePoints(label.length(),-1));
            String compact = label.isEmpty() ? suffix.replaceFirst("^ · ","") : label + "…" + suffix;
            if (compact.isEmpty() || !Fit.fits(ctx,compact,name,nameW,true,1))
                compact = a.queueName() + (a.uncertain ? " ?" : "") + (suffix.contains("дані на") ? " !" : "");
            if (!compact.isEmpty()) v.setTextViewText(R.id.w_address,compact);
        }
        size(v,R.id.w_address,name);
        float available = height - 2*pad - (header ? Math.max(small ? 32 : 34,Fit.lineDp(name)) : 0) - 4;
        if (small) {
            square(ctx,v,s,k,inner,available);
        } else {
            wide(ctx,v,s,k,inner,available,on);
        }
        v.setContentDescription(R.id.w_root, place + ". " + s.title + ". " + s.line1 + ". " + s.line2);
        return v;
    }

    private static void wide(Context ctx, RemoteViews v, Status s, float k, float width, float height, int color) {
        String title = s.level == Timeline.RISK ? "Можуть вимкнути" : s.title;
        if (s.work != null && s.work.emergency()) title = "Аварія";
        float body = WidgetText.body(k);
        float goal = Math.max(12,Math.min(WidgetText.heading(k),
                (height-6)/1.22f * WidgetText.heading(k)/(WidgetText.heading(k)+body)));
        boolean icon = height >= 56 && Fit.fits(ctx,title,goal*.96f,width-42,true,1);
        v.setImageViewResource(R.id.w_icon,Timeline.iconRes(s.level));
        v.setViewVisibility(R.id.w_icon,icon ? View.VISIBLE : View.GONE);
        v.setInt(R.id.w_status_row,"setMinimumHeight",0);
        float titleW = width - (icon ? 42 : 8);
        if (!Fit.fits(ctx,title,12,titleW,true,1)) title = s.level == Timeline.RISK ? "Є ризик" :
                s.level == Timeline.UNKNOWN ? "Немає даних" : title;
        float heading = Fit.size(ctx,title,goal,12,titleW,true,1);
        v.setTextViewText(R.id.w_status,title);
        size(v,R.id.w_status,heading);
        float left = height - Math.max(icon ? 34 : 0,Fit.lineDp(heading));
        float wanted = Math.max(12,Math.min(body,(left-4)/1.22f));
        int count = WidgetText.capacity(left,wanted);
        List<String> rows = new ArrayList<>();
        if (s.work == null && s.shown == 2 && s.level != Timeline.UNKNOWN) {
            for (int i=1; i<s.next.size() && rows.size()<count; i++) {
                int[] period = s.next.get(i);
                if (period[2] == Timeline.UNKNOWN) break;
                String text = WidgetText.period(period,count == 1 || k >= 1.25f);
                if (!Fit.fits(ctx,text,wanted,width,true,1)) text = WidgetText.period(period,true);
                if (!Fit.fits(ctx,text,Math.max(12,wanted*.95f),width,true,1)) {
                    if (!rows.isEmpty()) break;
                    text = s.shortDetail;
                }
                rows.add(text);
            }
        }
        if (rows.isEmpty()) {
            String detail = s.line1;
            if (s.level == Timeline.ON && s.shown == 1 && s.work == null && !s.next.isEmpty())
                detail = "До кінця доби без відключень";
            if (!Fit.fits(ctx,detail,wanted*.9f,width,true,1) && !s.shortDetail.isEmpty()
                    && s.shortDetail.length() < detail.length()) detail = s.shortDetail;
            if (!Fit.fits(ctx,detail,12,width,true,1)) detail = WidgetText.untilChange(s);
            if (!Fit.fits(ctx,detail,12,width,true,1)) detail = "Деталі в застосунку";
            rows.add(detail);
            if (s.work != null && count > 1 && !s.work.reason.isEmpty()
                    && Fit.fits(ctx,s.work.reason,wanted,width,true,1)) rows.add(s.work.reason);
            if (s.work != null && !s.work.emergency()) {
                for (int[] period : s.after(count)) {
                    if (rows.size() >= count) break;
                    String line = WidgetText.period(period,false);
                    if (!Fit.fits(ctx,line,wanted,width,true,1)) break;
                    rows.add(line);
                }
            }
        }
        float common = wanted;
        for (String row : rows) common = Fit.size(ctx,row,common,12,width,true,1);
        int gap = WidgetText.spacing(left,common,rows.size());
        int pixels = Math.round(gap * ctx.getResources().getDisplayMetrics().density);
        for (int i=0; i<=ROWS.length; i++) {
            int id = i == 0 ? R.id.w_detail : ROWS[i-1];
            v.setViewVisibility(id,i<rows.size() ? View.VISIBLE : View.GONE);
            if (i>=rows.size()) continue;
            v.setTextViewText(id,rows.get(i));
            v.setTextColor(id,color);
            v.setViewPadding(id,0,pixels,0,0);
            size(v,id,common);
        }
    }

    private static void square(Context ctx, RemoteViews v, Status s, float k, float inner, float available) {
        String title = widgetTitle(s,true);
        float desired = WidgetText.heading(k);
        WidgetText.Measure measure = (text, size, lines) -> Fit.fits(ctx, text, size, inner, true, lines);
        float titleBudget = Math.min(available - 18, Math.max(40, available * 0.55f));
        WidgetText.Block heading = WidgetText.fit(title, desired, titleBudget, 2, measure);
        if (heading == null && s.work != null && s.work.emergency()) title = "Аварія";
        if (heading == null && s.level == Timeline.RISK) title = "Є ризик";
        if (heading == null) heading = WidgetText.fit(title, desired, available - 18, 2, measure);
        if (heading == null) heading = new WidgetText.Block(title, 2, 12);
        v.setInt(R.id.w_status, "setMaxLines", heading.lines);
        v.setTextViewText(R.id.w_status, heading.text);
        size(v, R.id.w_status, heading.size);

        float remaining = available - heading.height();
        float wanted = WidgetText.body(k);
        WidgetText.Block detail = WidgetText.fit(s.shortDetail, wanted, remaining, legacyMiui() ? 3 : 2, measure);
        if (detail == null || detail.size < 14) {
            WidgetText.Block time = WidgetText.fit(WidgetText.untilChange(s), wanted, remaining, 2, measure);
            if (time != null && (detail == null || time.size > detail.size)) detail = time;
        }
        if (detail == null) detail = new WidgetText.Block(s.shortDetail, 1, 12);
        v.setInt(R.id.w_detail, "setMaxLines", detail.lines);
        v.setTextViewText(R.id.w_detail, detail.text);
        size(v, R.id.w_detail, detail.size);
        float left = remaining - detail.height() - 4;
        smallNext(ctx,v,s,inner,left,wanted);
    }

    private static String widgetTitle(Status s, boolean small) {
        if (small && s.level == Timeline.RISK) return "Ризик вимкнення";
        return s.title;
    }

    /** The square widget gains a next-period row when the user makes it tall enough. */
    private static void smallNext(Context ctx, RemoteViews v, Status s, float width, float height, float size) {
        List<int[]> next = s.after(1);
        v.setViewVisibility(R.id.w_row1, View.GONE);
        if (next.isEmpty()) return;
        int[] p = next.get(0);
        String text = WidgetText.period(p,false);
        int lines = Fit.fits(ctx, text, size, width, false, 1) ? 1 : 2;
        if (height < lines * Fit.lineDp(size) || !Fit.fits(ctx, text, size, width, false, lines)) return;
        v.setViewVisibility(R.id.w_row1, View.VISIBLE);
        v.setInt(R.id.w_row1, "setMaxLines", lines);
        v.setTextViewText(R.id.w_row1, text);
        v.setTextColor(R.id.w_row1, ctx.getColor(Timeline.contentColor(s.level)));
        size(v, R.id.w_row1, size);
    }
}

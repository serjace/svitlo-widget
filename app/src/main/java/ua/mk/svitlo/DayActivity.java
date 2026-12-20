package ua.mk.svitlo;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * A whole day for one address: what was, what is now and what will be.
 * Two tabs, "Сьогодні" and "Завтра"; swipe or tap to switch.
 */
public class DayActivity extends AppCompatActivity {
    static final String EXTRA_DOM = "dom";
    static final String EXTRA_DAY = "day";   // 0 = today, 1 = tomorrow
    static final String EXTRA_WIDGET = "from_widget";
    static final String EXTRA_NOTIFICATION = "from_notification";
    static final String EXTRA_DATE = "date";

    private long domId;
    private boolean directEntry, selectAddress;
    private int openGeneration;
    private int bottomInset;
    private final DaysAdapter adapter = new DaysAdapter();

    // refreshed in onResume
    private Address address;
    private Schedule sch;
    private ZonedDateTime now;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_day);
        Bars.apply(this, findViewById(R.id.day_root), bottom -> {
            bottomInset = bottom;
            adapter.notifyDataSetChanged();
        });
        readEntryIntent(getIntent());
        int day = requestedDay(getIntent());

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> closeDay());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { closeDay(); }
        });

        // onResume loads the cached day once, before the first draw.
        ViewPager2 pager = findViewById(R.id.day_pager);
        pager.setAdapter(adapter);
        Bars.smoothPager(pager);
        TabLayout tabs = findViewById(R.id.day_tabs);
        if (getResources().getConfiguration().fontScale > 1.05f) tabs.setTabMode(TabLayout.MODE_SCROLLABLE);
        new TabLayoutMediator(tabs, pager, (tab, pos) -> tab.setText(dayLabel(pos))).attach();
        pager.setCurrentItem(day, false);
    }

    private void readEntryIntent(Intent intent) {
        openGeneration++;
        domId = intent.getLongExtra(EXTRA_DOM, 0);
        directEntry = intent.getBooleanExtra(EXTRA_WIDGET, false)
                || intent.getBooleanExtra(EXTRA_NOTIFICATION, false);
        selectAddress = directEntry;
    }

    private int requestedDay(Intent intent) {
        return ScheduleLink.day(intent.getStringExtra(EXTRA_DATE),
                LocalDate.now(Schedule.ZONE), intent.getIntExtra(EXTRA_DAY, 0));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readEntryIntent(intent);
        // A new notification can point to another house/date while this screen is already open.
        ((ViewPager2) findViewById(R.id.day_pager)).setCurrentItem(requestedDay(intent), false);
    }

    private void closeDay() {
        if (directEntry || isTaskRoot()) {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.setListener(this::render);
        render();
        if (directEntry && !isFinishing()) {
            // Keep the normal shared fetch deadline and alarms, without holding up the UI thread.
            android.content.Context app = getApplicationContext();
            new Thread(() -> Updater.tickDue(app)).start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Updater.setListener(null);
    }

    private void render() {
        load();
        adapter.notifyDataSetChanged();
        ViewPager2 pager = findViewById(R.id.day_pager);
        pager.post(pager::requestTransform);
        TabLayout tabs = findViewById(R.id.day_tabs);
        for (int i = 0; i < tabs.getTabCount(); i++) {
            TabLayout.Tab tab = tabs.getTabAt(i);
            if (tab != null) tab.setText(dayLabel(i));
        }
    }

    private void load() {
        Store st = new Store(this);
        address = st.find(domId);
        if (address == null) {
            finish();
            return;
        }
        if (selectAddress) {
            st.setActiveDom(domId);
            selectAddress = false;
        }
        sch = Schedule.load(st);
        now = ZonedDateTime.now(Schedule.ZONE);
        ((MaterialToolbar) findViewById(R.id.toolbar)).setTitle(address.name);
    }

    private String dayLabel(int pos) {
        LocalDate d = ZonedDateTime.now(Schedule.ZONE).toLocalDate().plusDays(pos);
        return (pos == 0 ? "Сьогодні, " : "Завтра, ") + d.format(DateTimeFormatter.ofPattern("dd.MM"));
    }

    private class DaysAdapter extends RecyclerView.Adapter<DayPage> {
        @NonNull
        @Override
        public DayPage onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new DayPage(getLayoutInflater().inflate(R.layout.page_day, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull DayPage holder, int position) {
            holder.bind(position);
        }

        @Override
        public int getItemCount() {
            return 2;
        }
    }

    private class DayPage extends RecyclerView.ViewHolder {
        final View content, card;
        final NestedScrollView scroll;
        final TextView full, summary;
        final HourGridView grid;
        final LinearLayout list;
        private int boundGeneration = -1, boundDay = -1;
        private boolean focusPending;
        private OneShotPreDrawListener focusListener;

        DayPage(View v) {
            super(v);
            scroll = (NestedScrollView) v;
            content = v.findViewById(R.id.day_content);
            card = v.findViewById(R.id.d_card);
            full = v.findViewById(R.id.d_full);
            summary = v.findViewById(R.id.d_summary);
            grid = v.findViewById(R.id.d_grid);
            list = v.findViewById(R.id.d_list);
        }

        void bind(int day) {
            if (focusListener != null) { focusListener.removeListener(); focusListener = null; }
            if (boundGeneration != openGeneration || boundDay != day) {
                boundGeneration = openGeneration;
                boundDay = day;
                focusPending = day == 0;
                scroll.scrollTo(0, 0);
            }
            Bars.padBottom(content, bottomInset);
            if (address == null || sch == null) return;
            LocalDate date = now.toLocalDate().plusDays(day);
            Address a = address.forDay(date);
            full.setText(a.queueOnly ? a.queuesText() : a.full + (a.queueId() > 0 ? " · черга " + a.queueName() + a.note() : ""));

            java.util.List<DayOutages.Entry> entries = DayOutages.entries(sch, a, date, now);
            int[] slots = a.queueId() > 0 ? sch.slots(date, a.queueId()) : null;
            if (slots == null) slots = Works.knownDay(sch.works(a.domId), date, now);
            else slots = Works.paint(slots, sch.works(a.domId), date, now);
            boolean risk = slots != null && !Status.runs(slots, Schedule.RISK, Schedule.RISK).isEmpty();
            summary.setTextSize(entries.isEmpty() ? 21 : 14);
            summary.setText(entries.isEmpty() ? DayOutages.emptyText(sch, a, date)
                    : "Світло-жовтий · відключення можливе за посилення обмежень\nПомаранчевий · світло можливе");
            summary.setVisibility(entries.isEmpty() || risk ? View.VISIBLE : View.GONE);
            grid.setVisibility(slots == null ? View.GONE : View.VISIBLE);
            if (slots != null) grid.setData(slots, day == 0 ? now.getHour() : -1);
            card.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
            list.removeAllViews();
            LayoutInflater inf = getLayoutInflater();
            int pad = (int) (8 * getResources().getDisplayMetrics().density);
            View currentRow = null;
            int currentLevel = Integer.MIN_VALUE;
            for (DayOutages.Entry entry : entries) {
                View row = inf.inflate(R.layout.item_period, list, false);
                row.findViewById(R.id.p_pill).setBackgroundResource(Timeline.pillRes(entry.level));
                ((TextView) row.findViewById(R.id.p_time)).setText(entry.time);
                String label = entry.label;
                if (entry.past) label += " · минуло";
                if (entry.current) label += " · зараз";
                ((TextView) row.findViewById(R.id.p_label)).setText(label);
                if (entry.past) row.setAlpha(0.45f);
                if (entry.current) {
                    row.setBackgroundResource(R.drawable.row_now_bg);
                    row.setPadding(pad, pad, pad, pad);
                    if (day == 0 && entry.level > currentLevel) {
                        currentRow = row;
                        currentLevel = entry.level;
                    }
                }
                list.addView(row);
            }
            if (focusPending) {
                if (currentRow == null) focusPending = false;
                else focusCurrent(currentRow);
            }
        }

        private void focusCurrent(View row) {
            int generation = boundGeneration;
            focusListener = OneShotPreDrawListener.add(scroll, () -> {
                focusListener = null;
                if (!focusPending || generation != openGeneration) return;
                Rect bounds = new Rect(0, 0, row.getWidth(), row.getHeight());
                ((ViewGroup) content).offsetDescendantRectToMyCoords(row, bounds);
                int offset = DayScroll.initial(scroll.getHeight(), content.getHeight(),
                        bounds.top, row.getHeight());
                applyFocus(generation, offset);
            });
        }

        private void applyFocus(int generation, int offset) {
            focusListener = null;
            if (!focusPending || generation != openGeneration) return;
            focusPending = false;
            scroll.scrollTo(0, offset);
        }
    }
}

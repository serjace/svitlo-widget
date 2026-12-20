package ua.mk.svitlo;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pick Дільниця → Населений пункт → Вулиця → Будинок, same as on the website. */
public class AddAddressActivity extends AppCompatActivity {

    static final class Item {
        final long id;
        final String name;

        Item(long id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static final String[] ID_KEY = {"idfilial", "idnaspunkt", "idstreet", "iddom"};
    private static final String[] NAME_KEY = {"fullname", "naznaspunkt", "nazstreet", "nazdom"};

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final int[] generation = new int[4];
    private final Item[] sel = new Item[4];
    private final MaterialAutoCompleteTextView[] fields = new MaterialAutoCompleteTextView[4];
    private final TextInputLayout[] boxes = new TextInputLayout[4];
    private boolean settingText;
    /** Houses of the chosen street (to suggest a neighbour when a house has no queues). */
    private List<Item> houses = new ArrayList<>();
    /** When editing: the address being replaced (0 = adding a new one). */
    private long replaceDom;
    /** When editing: what to pre-select in each field once its list has loaded (by id or by name). */
    private final long[] pendingId = new long[4];
    private final String[] pendingName = new String[4];
    private final List<List<Item>> loaded = new ArrayList<>(java.util.Collections.nCopies(4, (List<Item>) null));

    static final String EXTRA_REPLACE = "replace_dom";

    private EditText etName;
    // notification hours chosen on this screen (see Address.nfMode …)
    private volatile int nfMode, nfFrom = 8 * 60, nfTo = 18 * 60, nfDays = 0b0011111;
    private Button btnSave;
    private TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add);
        android.view.View content = findViewById(R.id.add_content);
        Bars.apply(this, findViewById(R.id.add_root), bottom -> Bars.padBottom(content, bottom));
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        replaceDom = getIntent().getLongExtra(EXTRA_REPLACE, 0);

        fields[0] = findViewById(R.id.ac_fil);
        fields[1] = findViewById(R.id.ac_ns);
        fields[2] = findViewById(R.id.ac_st);
        fields[3] = findViewById(R.id.ac_dom);
        boxes[0] = findViewById(R.id.til_fil);
        boxes[1] = findViewById(R.id.til_ns);
        boxes[2] = findViewById(R.id.til_st);
        boxes[3] = findViewById(R.id.til_dom);
        etName = findViewById(R.id.et_name);
        btnSave = findViewById(R.id.btn_save);
        tvStatus = findViewById(R.id.tv_status);

        for (int i = 0; i < 4; i++) {
            final int lvl = i;
            fields[i].setOnItemClickListener((parent, view, position, id) -> {
                Object o = parent.getItemAtPosition(position);
                if (o instanceof Item) select(lvl, (Item) o);
            });
            fields[i].addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    if (settingText) return;
                    if (sel[lvl] != null && !s.toString().equals(sel[lvl].name)) {
                        sel[lvl] = null;
                        resetBelow(lvl);
                        updateSave();
                    }
                }
            });
        }
        Address old = replaceDom > 0 ? new Store(this).find(replaceDom) : null;
        if (replaceDom > 0) {
            toolbar.setTitle("Редагувати адресу");
            btnSave.setText("Зберегти зміни");
        }
        if (old != null) {
            // Start from the current address: every field is filled in, change only what you need
            etName.setText(old.name);
            pendingId[0] = old.filId;
            pendingId[1] = old.nsId;
            pendingId[2] = old.stId;
            pendingId[3] = old.domId;
            pendingName[1] = old.nsName.isEmpty() ? null : old.nsName;
            pendingName[2] = old.stName.isEmpty() ? null : old.stName;
            pendingName[3] = old.domName.isEmpty() ? null : old.domName;
            tvStatus.setText("Змініть те, що потрібно, і натисніть «Зберегти зміни».");
            nfMode = old.nfMode;
            nfFrom = old.nfFrom;
            nfTo = old.nfTo;
            nfDays = old.nfDays;
        }
        setupNotifyHours();
        boolean queue = old != null ? old.queueOnly : getIntent().getBooleanExtra("queueOnly",false);
        if (queue) {
            toolbar.setTitle(old == null ? "Додати чергу" : "Редагувати чергу");
            setupQueue(old);
        } else {
            resetBelow(0);
            load(0, "/api/addr/filii");
            if (old != null && old.filId == 0 && !old.nsName.isEmpty()) findDistrict(old.nsName);
            btnSave.setOnClickListener(v -> save());
        }

        // Editing: the address can also be deleted here
        View del = findViewById(R.id.btn_delete);
        if (old != null) {
            if (queue) ((TextView)del).setText("Видалити чергу");
            del.setVisibility(View.VISIBLE);
            del.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                    .setTitle(queue ? "Видалити чергу?" : "Видалити адресу?")
                    .setMessage(old.name + "\n" + old.full)
                    .setPositiveButton("Видалити", (d, w) -> {
                        new Store(this).removeAddress(old.domId);
                        Context app = getApplicationContext();
                        new Thread(() -> Updater.tick(app, false)).start();
                        finish();
                    })
                    .setNegativeButton("Скасувати", null)
                    .show());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bg.shutdown();
    }

    private String selectedQueue = "";

    private void setupQueue(Address old) {
        for (TextInputLayout box : boxes) box.setVisibility(View.GONE);
        ((TextView)findViewById(R.id.add_help)).setText("Лише графік ГПВ. Без аварій та ремонтів за адресою.");
        ((TextInputLayout)findViewById(R.id.name_box)).setHelperText("Без назви показуватимемо номер черги.");
        Button select = findViewById(R.id.queue_select);
        select.setVisibility(View.VISIBLE);
        if (old != null) {
            selectedQueue = old.gpvName;
            select.setText("Черга " + selectedQueue);
            if (old.name.equals("Черга " + selectedQueue)) etName.setText("");
        }
        Store store = new Store(this);
        java.util.Map<String,Integer> groups = QueueEvidence.groups(store.cache("q3"));
        Runnable choose = () -> {
            String[] options = groups.keySet().toArray(new String[0]);
            new MaterialAlertDialogBuilder(this).setTitle("Оберіть чергу ГПВ")
                    .setItems(options, (dialog,i) -> {
                        selectedQueue = options[i];
                        select.setText("Черга " + selectedQueue);
                        tvStatus.setText("");
                        btnSave.setEnabled(true);
                    }).show();
        };
        select.setOnClickListener(v -> {
            if (!groups.isEmpty()) { choose.run(); return; }
            select.setEnabled(false);
            tvStatus.setText("Завантажуємо черги…");
            bg.execute(() -> {
                java.util.Map<String,Integer> loaded = new java.util.TreeMap<>();
                try { loaded.putAll(QueueEvidence.groups(Api.getArray("/api/outage-queue/by-type/3").toString())); }
                catch (Exception ignored) {}
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    select.setEnabled(true);
                    groups.putAll(loaded);
                    tvStatus.setText(groups.isEmpty() ? "Не вдалося завантажити черги. Спробуйте ще раз." : "");
                    if (!groups.isEmpty()) choose.run();
                });
            });
        });
        btnSave.setEnabled(groups.containsKey(selectedQueue));
        btnSave.setOnClickListener(v -> {
            Address a = Address.forQueue(selectedQueue, groups.get(selectedQueue));
            if (a.domId != replaceDom && store.find(a.domId) != null) {
                tvStatus.setText("Цю чергу вже додано.");
                return;
            }
            String name = etName.getText().toString().trim();
            if (!name.isEmpty()) a.name = name;
            a.nfMode = nfMode;
            a.nfFrom = nfFrom;
            a.nfTo = nfTo;
            a.nfDays = nfDays;
            List<Address> list = store.addresses();
            if (old == null) list.add(a);
            else {
                for (int i=0; i<list.size(); i++) if (list.get(i).domId == replaceDom) {
                    a.notify = list.get(i).notify;
                    list.set(i,a);
                }
                if (replaceDom != a.domId) store.replaceDomRefs(replaceDom,a.domId);
            }
            store.saveAddresses(list);
            store.setActiveDom(a.domId);
            Context app = getApplicationContext();
            new Thread(() -> Updater.tick(app,true)).start();
            finish();
        });
        if (old == null) select.performClick();
    }

    private void select(int lvl, Item it) {
        sel[lvl] = it;
        resetBelow(lvl);
        if (lvl == 0) load(1, "/api/addr/filii/" + it.id + "/ns");
        else if (lvl == 1) load(2, "/api/addr/ns/" + it.id + "/street");
        else if (lvl == 2) load(3, "/api/addr/street/" + it.id + "/dom");
        updateSave();
    }

    /** Empties and disables every field below the given level. */
    private void resetBelow(int lvl) {
        for (int i = lvl + 1; i < 4; i++) {
            generation[i]++;
            sel[i] = null;
            settingText = true;
            fields[i].setText("", false);
            settingText = false;
            fields[i].setAdapter(new ArrayAdapter<Item>(this, android.R.layout.simple_list_item_1, new ArrayList<>()));
            boxes[i].setEnabled(false);
            boxes[i].setHelperText(null);
        }
        updateSave();
    }

    /** "Коли сповіщати": Завжди (default) / Лише в певні години / Крім певних годин → from, to, days. */
    private void setupNotifyHours() {
        String[] modes = {"Завжди", "Лише в певні години", "Крім певних годин"};
        MaterialAutoCompleteTextView ac = findViewById(R.id.ac_nf);
        View box = findViewById(R.id.nf_box);
        TextView hint = findViewById(R.id.nf_hint);
        Runnable showMode = () -> {
            box.setVisibility(nfMode == 0 ? View.GONE : View.VISIBLE);
            hint.setText(nfMode == 2
                    ? "У ці дні й години сповіщень з цієї адреси не буде (наприклад, поки ви на роботі). "
                    + "Зміни графіка чи черги, що трапились у цей час, прийдуть після нього."
                    : "В інший час сповіщень з цієї адреси не буде. Зміни графіка чи черги, "
                    + "що трапились поза цими годинами, прийдуть, коли години почнуться.");
        };
        if (nfMode < 0 || nfMode > 2) nfMode = 0;
        ac.setSimpleItems(modes);
        ac.setText(modes[nfMode], false);
        showMode.run();
        ac.setOnItemClickListener((parent, view, position, id) -> {
            nfMode = Math.max(0, Math.min(2, position));
            showMode.run();
        });

        MaterialButton from = findViewById(R.id.btn_nf_from);
        MaterialButton to = findViewById(R.id.btn_nf_to);
        Runnable label = () -> {
            from.setText("з " + Address.hm(nfFrom));
            to.setText("до " + Address.hm(nfTo));
        };
        label.run();
        from.setOnClickListener(v -> pickTime("З якої години", nfFrom, m -> {
            nfFrom = m;
            label.run();
        }));
        to.setOnClickListener(v -> pickTime("До якої години", nfTo, m -> {
            nfTo = m;
            label.run();
        }));

        // Пн … Нд as seven equal buttons: filled = chosen
        DayButtons days = findViewById(R.id.nf_days);
        String[] names = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд"};
        float dp = getResources().getDisplayMetrics().density;
        int onBg = MaterialColors.getColor(days, com.google.android.material.R.attr.colorSecondaryContainer);
        int onText = MaterialColors.getColor(days, com.google.android.material.R.attr.colorOnSecondaryContainer);
        int offText = MaterialColors.getColor(days, com.google.android.material.R.attr.colorOnSurfaceVariant);
        int line = MaterialColors.getColor(days, com.google.android.material.R.attr.colorOutline);
        TextView[] cells = new TextView[7];
        Runnable paint = () -> {
            for (int i = 0; i < 7; i++) {
                boolean on = (nfDays & (1 << i)) != 0;
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(14 * dp);
                bg.setColor(on ? onBg : 0);
                bg.setStroke((int) (1 * dp + 0.5f), on ? onBg : line);
                cells[i].setBackground(bg);
                cells[i].setTextColor(on ? onText : offText);
                cells[i].setSelected(on);
            }
        };
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            TextView c = new TextView(this);
            c.setText(names[i]);
            c.setGravity(Gravity.CENTER);
            c.setTextSize(16);
            c.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            c.setMinHeight((int) (48 * dp));
            c.setContentDescription(names[i]);
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.setMargins((int) (2 * dp), 0, (int) (2 * dp), 0);
            c.setOnClickListener(v -> {
                int d = nfDays ^ bit;
                if (d != 0) nfDays = d;   // at least one day stays chosen
                paint.run();
            });
            cells[i] = c;
            days.addView(c, lp);
        }
        paint.run();
    }

    private void pickTime(String title, int minutes, java.util.function.IntConsumer done) {
        MaterialTimePicker p = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(minutes / 60)
                .setMinute(minutes % 60)
                .setTitleText(title)
                .build();
        p.addOnPositiveButtonClickListener(v -> done.accept(p.getHour() * 60 + p.getMinute()));
        p.show(getSupportFragmentManager(), "time");
    }

    private void updateSave() {
        btnSave.setEnabled(sel[3] != null);
    }

    private void load(int lvl, String path) {
        generation[lvl]++;
        final int gen = generation[lvl];
        boxes[lvl].setEnabled(false);
        boxes[lvl].setHelperText("Завантаження…");
        bg.execute(() -> {
            try {
                JSONArray arr = Api.getArray(path);
                List<Item> items = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    items.add(new Item(o.getLong(ID_KEY[lvl]), o.optString(NAME_KEY[lvl]).trim()));
                }
                sort(items, lvl == 2, lvl == 3);
                ui.post(() -> {
                    if (generation[lvl] != gen || isFinishing()) return;
                    if (lvl == 3) houses = items;
                    loaded.set(lvl, items);
                    fields[lvl].setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items));
                    boxes[lvl].setEnabled(!items.isEmpty());
                    boxes[lvl].setHelperText(items.isEmpty() ? "Нічого не знайдено" : null);
                    if (applyPending(lvl)) return;
                    if (items.size() == 1) {
                        settingText = true;
                        fields[lvl].setText(items.get(0).name, false);
                        settingText = false;
                        select(lvl, items.get(0));
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (generation[lvl] != gen || isFinishing()) return;
                    boxes[lvl].setHelperText("Не вдалося завантажити. Перевірте інтернет і відкрийте екран знову.");
                });
            }
        });
    }

    /** Editing: pick the remembered choice in this field (which then loads the next field). */
    private boolean applyPending(int lvl) {
        List<Item> items = loaded.get(lvl);
        if (items == null || (pendingId[lvl] == 0 && pendingName[lvl] == null)) return false;
        Item match = null;
        for (Item it : items) {
            if ((pendingId[lvl] > 0 && it.id == pendingId[lvl])
                    || (pendingName[lvl] != null && it.name.equals(pendingName[lvl]))) {
                match = it;
                break;
            }
        }
        pendingId[lvl] = 0;
        pendingName[lvl] = null;
        if (match == null) {
            for (int i = lvl + 1; i < 4; i++) {
                pendingId[i] = 0;
                pendingName[i] = null;
            }
            return false;
        }
        settingText = true;
        fields[lvl].setText(match.name, false);
        settingText = false;
        select(lvl, match);
        return true;
    }

    /** Older saved addresses don't remember their дільниця: find it by the settlement name. */
    private void findDistrict(String nsName) {
        bg.execute(() -> {
            try {
                JSONArray fil = Api.getArray("/api/addr/filii");
                for (int i = 0; i < fil.length(); i++) {
                    long filId = fil.getJSONObject(i).getLong("idfilial");
                    JSONArray ns = Api.getArray("/api/addr/filii/" + filId + "/ns");
                    for (int j = 0; j < ns.length(); j++) {
                        JSONObject o = ns.getJSONObject(j);
                        if (nsName.equals(o.optString("naznaspunkt").trim())) {
                            long nsId = o.getLong("idnaspunkt");
                            ui.post(() -> {
                                if (sel[0] != null || isFinishing()) return;
                                pendingId[0] = filId;
                                pendingId[1] = nsId;
                                applyPending(0);
                            });
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    private static void sort(List<Item> items, boolean streets, boolean houses) {
        Collator col = Collator.getInstance(new Locale("uk", "UA"));
        if (houses) {
            items.sort(Comparator.comparingInt((Item i) -> leadingNumber(i.name))
                    .thenComparing(i -> i.name, col));
        } else if (streets) {
            items.sort(Comparator.comparing((Item i) -> withoutPrefix(i.name), col));
        } else {
            items.sort(Comparator.comparing((Item i) -> i.name, col));
        }
    }

    /** "вул. Українська" → "Українська", so streets are sorted by their real name. */
    private static String withoutPrefix(String s) {
        int dot = s.indexOf(". ");
        return dot > 0 && dot <= 8 ? s.substring(dot + 2) : s;
    }

    private static int leadingNumber(String s) {
        int n = 0, i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i)) && i < 7) {
            n = n * 10 + (s.charAt(i) - '0');
            i++;
        }
        return i == 0 ? Integer.MAX_VALUE : n;
    }

    private static String queuePath(long domId) {
        return "/api/addr/dom/" + domId + "/outage-queue";
    }

    /** Houses with a close number (36 for 36А, then 35, 37…), best first. */
    private static List<Item> neighbours(Item dom, List<Item> all) {
        List<Item> r = new ArrayList<>();
        int n = leadingNumber(dom.name);
        if (n == Integer.MAX_VALUE) return r;
        for (Item h : all) {
            int hn = leadingNumber(h.name);
            if (h.id != dom.id && hn != Integer.MAX_VALUE && Math.abs(hn - n) <= 2) r.add(h);
        }
        String plain = String.valueOf(n);
        r.sort(Comparator.comparingInt((Item h) -> Math.abs(leadingNumber(h.name) - n))
                .thenComparingInt(h -> h.name.equals(plain) ? 0 : 1)
                .thenComparingInt(h -> h.name.length()));
        return r.size() > 4 ? new ArrayList<>(r.subList(0, 4)) : r;
    }

    private void saveFailed(String msg) {
        btnSave.setEnabled(sel[3] != null);
        tvStatus.setText(msg);
    }

    private void save() {
        Item ns = sel[1], st = sel[2], dom = sel[3];
        if (ns == null || st == null || dom == null) return;
        Context app = getApplicationContext();
        if (dom.id != replaceDom && new Store(app).find(dom.id) != null) {
            Toast.makeText(this, "Ця адреса вже є у списку", Toast.LENGTH_LONG).show();
            return;
        }
        String custom = etName.getText() == null ? "" : etName.getText().toString().trim();
        List<Item> near = neighbours(dom, houses);
        btnSave.setEnabled(false);
        tvStatus.setText("Шукаємо ваші черги…");
        bg.execute(() -> {
            try {
                JSONArray oq = Api.getArray(queuePath(dom.id));
                if (oq.length() > 0) {
                    finishSave(ns, st, dom, custom, oq, null);
                    return;
                }
                // The website has no queues for this exact house: try the neighbours
                for (Item n : near) {
                    JSONArray q2 = Api.getArray(queuePath(n.id));
                    if (q2.length() > 0) {
                        ui.post(() -> askNeighbour(ns, st, dom, custom, n, q2));
                        return;
                    }
                }
                ui.post(() -> {
                    saveFailed("");
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("Черги не знайдено")
                            .setMessage("На сайті Миколаївобленерго для будинку «" + dom.name
                                    + "» не вказано черг, тому графік показати неможливо.\n\n"
                                    + "Спробуйте сусідній номер будинку.")
                            .setPositiveButton("Зрозуміло", null)
                            .show();
                });
            } catch (Exception e) {
                ui.post(() -> saveFailed("Не вдалося зберегти. Перевірте інтернет і спробуйте ще раз."));
            }
        });
    }

    private void askNeighbour(Item ns, Item st, Item dom, String custom, Item n, JSONArray q2) {
        Address tmp = new Address();
        tmp.applyQueues(q2);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Черги для «" + dom.name + "» не вказано")
                .setMessage("На сайті Миколаївобленерго для будинку «" + dom.name + "» немає черг.\n\n"
                        + "У сусіднього будинку «" + n.name + "»: " + tmp.queuesText()
                        + ". Найімовірніше, у вас така сама.\n\n"
                        + "Використати черги будинку «" + n.name + "»?")
                .setPositiveButton("Так, використати", (d, w) ->
                        bg.execute(() -> finishSave(ns, st, dom, custom, q2, n)))
                .setNegativeButton("Обрати інший будинок", (d, w) -> saveFailed(""))
                .setOnCancelListener(d -> saveFailed(""))
                .show();
    }

    /** "Адреса 3" for the third address added without a name (a free number if that one is taken). */
    private static String defaultName(List<Address> list) {
        for (int n = list.size() + 1; ; n++) {
            String name = "Адреса " + n;
            boolean taken = false;
            for (Address x : list) if (name.equalsIgnoreCase(x.name)) taken = true;
            if (!taken) return name;
        }
    }

    /** Runs in the background: saves (or replaces) the address and closes the screen. */
    private void finishSave(Item ns, Item st, Item dom, String custom, JSONArray oq, Item from) {
        Context app = getApplicationContext();
        Address a = new Address();
        a.domId = dom.id;
        a.full = ns.name + ", " + st.name + ", " + dom.name;
        a.name = custom;
        a.applyQueues(oq);
        a.queuesCheckedAt = System.currentTimeMillis();
        a.nfMode = nfMode;
        a.nfFrom = nfFrom;
        a.nfTo = nfTo;
        a.nfDays = nfDays;
        a.filId = sel[0] != null ? sel[0].id : 0;
        a.nsId = ns.id;
        a.stId = st.id;
        a.nsName = ns.name;
        a.stName = st.name;
        a.domName = dom.name;
        if (from != null) {
            a.qDomId = from.id;
            a.qDomName = from.name;
        }

        Store store = new Store(app);
        List<Address> list = store.addresses();
        boolean replaced = false;
        if (replaceDom > 0) {
            for (int i = 0; i < list.size(); i++) {
                Address old = list.get(i);
                if (old.domId == replaceDom) {
                    a.notify = old.notify;
                    if (custom.isEmpty()) a.name = old.name;
                    list.set(i, a);
                    store.replaceDomRefs(old.domId, a.domId);
                    replaced = true;
                    break;
                }
            }
        }
        if (!replaced) {
            if (a.name.isEmpty()) a.name = defaultName(list);
            list.add(a);
        }
        store.saveAddresses(list);
        store.setActiveDom(a.domId);
        Updater.tick(app, true);

        String msg = (replaced ? "Адресу змінено. " : "Адресу додано. ") + "Черги: " + a.queuesText();
        ui.post(() -> {
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show();
            finish();
        });
    }
}

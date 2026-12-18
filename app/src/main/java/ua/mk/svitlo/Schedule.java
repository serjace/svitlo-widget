package ua.mk.svitlo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The hourly outage schedule (ГПВ) in 48 half-hour slots per day, plus the
 * "outage is happening right now" flags for every queue (ГПВ, ГАВ, СГАВ).
 */
final class Schedule {
    static final ZoneId ZONE = zone();

    static final int ENABLE = 0;    // Є світло
    static final int RISK = 1;
    static final int PROBABLY = 2;  // Світло можливе
    static final int OFF = 3;       // Заплановане відключення
    static final int SURE_OFF = 4;  // Актуальне відключення

    final Map<LocalDate, Map<Integer, int[]>> days = new HashMap<>();
    final java.util.Set<Integer> gpvGroups = new java.util.HashSet<>();
    final Map<Integer, Boolean> enabled = new HashMap<>();
    final Map<Long, List<Works.Work>> works = new HashMap<>();
    boolean hasData;
    String problem = "";

    private static ZoneId zone() {
        try {
            return ZoneId.of("Europe/Kyiv");
        } catch (Exception e) {
            try {
                return ZoneId.of("Europe/Kiev");
            } catch (Exception e2) {
                return ZoneId.systemDefault();
            }
        }
    }

    static int code(String type) {
        if ("SURE_OFF".equals(type)) return SURE_OFF;
        if ("OFF".equals(type)) return OFF;
        if ("PROBABLY_OFF".equals(type)) return PROBABLY;
        if ("POSSIBLE_OUTAGE".equals(type)) return RISK;
        return "ENABLE".equals(type) ? ENABLE : -1;
    }

    static int merge(int previous, int next) {
        if (previous >= OFF || next >= OFF) return Math.max(previous, next);
        return previous < 0 || next < 0 ? -1 : Math.max(previous, next);
    }

    static Schedule load(Store st) {
        Schedule s = new Schedule();
        boolean riskFirst = st.p.getBoolean("cacheRiskFirst", false);
        String ts = st.cache("ts");
        String act = st.cache("active");
        if (ts == null || act == null || st.lastError() > st.fetchedAt())
            s.problem = st.health.problemLabel(st, System.currentTimeMillis());
        if (ts == null || act == null) return s;
        try {
            Map<Integer, Integer> slotOf = new HashMap<>();
            JSONArray t = new JSONArray(ts);
            for (int i = 0; i < t.length(); i++) {
                JSONObject o = t.getJSONObject(i);
                String[] hm = o.optString("start").split(":");
                if (hm.length < 2) continue;
                int idx = Integer.parseInt(hm[0]) * 2 + Integer.parseInt(hm[1]) / 30;
                if (idx >= 0 && idx < 48) slotOf.put(o.getInt("id"), idx);
            }

            JSONArray a = new JSONArray(act);
            for (int i = 0; i < a.length(); i++) {
                JSONObject item = a.getJSONObject(i);
                LocalDate d = Instant.parse(item.getString("from")).atZone(ZONE).toLocalDate();
                Map<Integer, int[]> day = s.days.get(d);
                if (day == null) {
                    day = new HashMap<>();
                    s.days.put(d, day);
                }
                JSONArray ser = item.optJSONArray("series");
                if (ser == null) continue;
                for (int j = 0; j < ser.length(); j++) {
                    JSONObject x = ser.getJSONObject(j);
                    Integer idx = slotOf.get(x.optInt("time_series_id"));
                    if (idx == null) continue;
                    int q = x.optInt("outage_queue_id");
                    int[] arr = day.get(q);
                    if (arr == null) {
                        arr = new int[48];
                        day.put(q, arr);
                    }
                    // same rule as the website: "актуальне" is never overwritten
                    int next = code(x.optString("type"));
                    if (riskFirst && ((arr[idx] == RISK && next == PROBABLY)
                            || (arr[idx] == PROBABLY && next == RISK))) arr[idx] = RISK;
                    else arr[idx] = merge(arr[idx], next);
                }
            }

            for (String k : new String[]{"q1", "q2", "q3"}) {
                String j = st.cache(k);
                if (j == null) continue;
                JSONArray qa = new JSONArray(j);
                for (int i = 0; i < qa.length(); i++) {
                    JSONObject o = qa.getJSONObject(i);
                    if ("q3".equals(k)) s.gpvGroups.add(o.getInt("id"));
                    s.enabled.put(o.optInt("id"), o.optInt("enabled") == 1);
                }
            }
            s.hasData = true;
            // The website always creates today even when /active has no record for it,
            // then treats missing queue slots as ENABLE. Match that rule only after a
            // successful fetch today; yesterday's empty cache must not invent a new day.
            if (slotOf.size() == 48 && st.fetchedAt() > 0) {
                s.includeDefaultToday(Instant.ofEpochMilli(st.fetchedAt()).atZone(ZONE).toLocalDate(),
                        LocalDate.now(ZONE));
            }
        } catch (Exception e) {
            s.days.clear();
            s.enabled.clear();
            s.hasData = false;
        }
        for (Address x : st.addresses()) s.works.put(x.domId, Works.parse(st.works(x.domId)));
        return s;
    }

    /** Validate a candidate before replacing the last usable cache. Empty active lists are valid. */
    static void validatePayload(String times, String active, String q1, String q2, String q3) throws Exception {
        JSONArray ts = new JSONArray(times);
        java.util.Set<Integer> slots = new java.util.HashSet<>();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (int i = 0; i < ts.length(); i++) {
            JSONObject row = ts.getJSONObject(i);
            if (!ids.add(row.getInt("id"))) throw new IllegalArgumentException();
            java.time.LocalTime time = java.time.LocalTime.parse(row.getString("start"));
            if (time.getSecond() != 0 || time.getMinute() % 30 != 0) throw new IllegalArgumentException();
            slots.add(time.getHour() * 2 + time.getMinute() / 30);
        }
        if (ts.length() != 48 || slots.size() != 48) throw new IllegalArgumentException();
        JSONArray days = new JSONArray(active);
        for (int i = 0; i < days.length(); i++) {
            JSONObject day = days.getJSONObject(i);
            Instant.parse(day.getString("from"));
            JSONArray series = day.optJSONArray("series");
            if (series == null) {
                if (!day.has("series") || !day.isNull("series")) throw new IllegalArgumentException();
                continue;
            }
            for (int j = 0; j < series.length(); j++) {
                JSONObject row = series.getJSONObject(j);
                if (!ids.contains(row.getInt("time_series_id"))) throw new IllegalArgumentException();
                row.getInt("outage_queue_id");
                String type = row.getString("type");
                if (type.trim().isEmpty() || row.isNull("type")) throw new IllegalArgumentException();
            }
        }
        for (String queues : new String[]{q1, q2, q3}) {
            JSONArray rows = new JSONArray(queues);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                row.getInt("id"); row.getInt("enabled");
            }
        }
    }

    void includeDefaultToday(LocalDate checkedDay, LocalDate today) {
        if (hasData && today.equals(checkedDay) && !days.containsKey(today)) {
            days.put(today, new HashMap<>());
        }
    }

    /** Emergencies and planned works of this house (www.energy.mk.ua); empty when none. */
    List<Works.Work> works(long domId) {
        List<Works.Work> w = works.get(domId);
        return w != null ? w : Collections.emptyList();
    }

    boolean hasDay(LocalDate d) {
        return days.containsKey(d);
    }

    /** 48 slot codes for the queue on that day, or null if that day is not published. */
    int[] slots(LocalDate d, int queueId) {
        Map<Integer, int[]> day = days.get(d);
        if (day == null) return null;
        if (!gpvGroups.isEmpty() && !gpvGroups.contains(queueId)) return null;
        int[] arr = day.get(queueId);
        return arr != null ? arr.clone() : new int[48];
    }

    boolean isEnabled(int queueId) {
        Boolean b = enabled.get(queueId);
        return b != null && b;
    }
}

package ua.mk.svitlo;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Only exact-house hourly events on the requested Kyiv day count as evidence. */
final class QueueEvidence {
    private static final Pattern QUEUE = Pattern.compile("(?iu)ГПВ\\s*[:|–-]?\\s*(?:під)?черга\\s*№?\\s*(\\d{1,2}\\.\\d)(?!\\d)");
    static Map<String,Integer> groups(String json) {
        Map<String,Integer> map = new TreeMap<>();
        if (json == null) return map;
        try {
            JSONArray rows = new JSONArray(json);
            for (int i=0; i<rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String name = row.getString("name").trim();
                if (name.matches("[0-9]{1,2}\\.[0-9]") && row.getInt("id") > 0)
                    map.put(name, row.getInt("id"));
            }
        } catch (Exception bad) { map.clear(); }
        return map;
    }

    static JSONObject update(JSONObject state, String json, Schedule schedule, Map<String,Integer> groups,
                             LocalDate day, long now, String event) throws Exception {
        JSONArray rows = new JSONObject(json).getJSONArray("data");
        Set<Long> matches = new HashSet<>();
        String seen = "";
        boolean conflict = false;
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!event.equals(row.optString("type"))) continue;
            Instant start = Instant.parse(row.getString("start_at"));
            Instant end = Instant.parse(row.getString("finish_at"));
            if (!start.atZone(Schedule.ZONE).toLocalDate().equals(day) || !end.isAfter(start)) continue;
            Matcher m = QUEUE.matcher(row.optString("reason"));
            if (!m.find()) continue;
            String name = m.group(1);
            if (!groups.containsKey(name) || (!seen.isEmpty() && !seen.equals(name)) || m.find()) {
                conflict = true;
                continue;
            }
            seen = name;
            int[] slots = schedule.slots(day, groups.get(name));
            if (slots == null) continue;
            for (int j=0; j<48; j++) {
                if (slots[j] >= Schedule.PROBABLY && Status.timeOf(day,j).toInstant().isBefore(end)
                        && Status.timeOf(day,j+1).toInstant().isAfter(start)) matches.add(start.getEpochSecond());
            }
        }
        state.put("conflict", conflict || (!seen.isEmpty() && matches.isEmpty()));
        if (conflict || matches.isEmpty()) {
            state.remove("pending");
        } else if (matches.size() >= 2 || seen.equals(state.optString("confirmed"))
                || (seen.equals(state.optString("pending")) && now-state.optLong("since") >= 300000L
                && now-state.optLong("since") <= 3600000L)) {
            state.put("confirmed", seen).put("at", now);
            state.remove("pending");
        } else if (!seen.equals(state.optString("pending")) || now-state.optLong("since") > 3600000L) {
            state.put("pending", seen).put("since", now);
        }
        return state;
    }
}
package ua.mk.svitlo;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Only exact-house hourly events on the requested Kyiv day count as evidence. */
final class QueueEvidence {
    static Pattern pattern(JSONArray labels) {
        StringBuilder words = new StringBuilder("черга|підчерга");
        if (labels != null) {
            if (labels.length() > 12) throw new IllegalArgumentException();
            for (int i=0; i<labels.length(); i++) {
                String label = labels.optString(i);
                if (!(labels.opt(i) instanceof String) || !label.matches("[А-Яа-яІіЇїЄєҐґA-Za-z]{2,24}"))
                    throw new IllegalArgumentException();
                words.append('|').append(Pattern.quote(label));
            }
        }
        // Explicit queue labels, including signed extensions, can touch the digits.
        return Pattern.compile("(?iu)(?:^|[^\\p{L}])(?:" + words + ")\\s*[:|–—-]?\\s*№?\\s*$");
    }

    private static final Pattern GPV = Pattern.compile("(?iu)(?<!\\p{L})ГПВ(?!\\p{L})");
    private static final Pattern OTHER = Pattern.compile("(?iu)(?:^|[^\\p{L}])(?:С?ГАВ|ГРВ)(?!\\p{L})");
    private static final Pattern CLOCK_DATE = Pattern.compile(
            "(?<!\\d)(?:\\d{1,2}:\\d{2}(?::\\d{2})?|\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}"
            + "|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}\\.\\d{2}|\\d{2}\\s*[-–—]\\s*\\d{2})(?!\\d)");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\s*[.,/–—-]\\s*\\d+|\\s+\\d(?!\\d))?");
    private static final Pattern CONTEXT = Pattern.compile(
            "(?iu)(?:^|[^\\p{L}])(?:буд(?:инок|инку)?|вул(?:иця)?|кв(?:артира)?|ТП|ЛЕП|ПС|"
            + "фідер|лінія|дата|час|о|об|від|до|із|з)\\s*[.:–—-]?\\s*№?\\s*$");
    private static final Pattern UNIT = Pattern.compile(
            "(?iu)^\\s*(?:год|хв|кВ|МВт|груд|січ|лют|берез|квіт|трав|черв|лип|серп|верес|жовт|листоп|%|:\\s*\\d)");

    /** A single supported queue in a ГПВ record. Never join digits across different numbers. */
    static String parse(String reason, Pattern labels, Map<String,Integer> groups) {
        String text = reason.replace('\u00a0', ' ').replace('\u202f', ' ');
        Matcher marker = GPV.matcher(text);
        if (!marker.find()) return "";
        // The marker can be on either side. Do not borrow numbers from another schedule.
        int left = 0, right = text.length();
        Matcher other = OTHER.matcher(text);
        while (other.find()) {
            if (other.end() <= marker.start()) left = marker.start();
            else { right = other.start(); break; }
        }
        String tail = text.substring(left,marker.start()) + " | " + text.substring(marker.end(),right);
        tail = CLOCK_DATE.matcher(tail).replaceAll(" # ");
        Matcher numbers = NUMBER.matcher(tail);
        String seen = "";
        while (numbers.find()) {
            String prefix = tail.substring(0,numbers.start());
            String suffix = tail.substring(numbers.end());
            String token = numbers.group().replaceAll("\\s+", " ");
            boolean explicit = labels.matcher(prefix).find();
            if (!explicit && (CONTEXT.matcher(prefix).find() ||
                    (!prefix.isEmpty() && Character.isLetter(prefix.charAt(prefix.length()-1))))) continue;
            if (UNIT.matcher(suffix).find() || (!suffix.isEmpty() && Character.isLetter(suffix.charAt(0)))) continue;
            String digits = token.replaceAll("[.,/ –—-]", "");
            if (digits.length() != 2 && !token.matches("\\d{2} ?[.,] ?\\d")) continue;
            String name = digits.substring(0,digits.length()-1) + "." + digits.charAt(digits.length()-1);
            if (!groups.containsKey(name) || (!seen.isEmpty() && !name.equals(seen))) return "";
            seen = name;
        }
        return seen;
    }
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

    static LocalDate dateOf(long millis) {
        return Instant.ofEpochMilli(millis).atZone(Schedule.ZONE).toLocalDate();
    }

    static boolean applies(JSONObject state, LocalDate day) {
        // Older builds recorded the confirmation time only.
        if (state.has("day")) return day.toString().equals(state.optString("day"));
        return state.has("at") && day.equals(dateOf(state.optLong("at")));
    }

    static JSONObject update(JSONObject state, String json, Schedule schedule, Map<String,Integer> groups,
                             LocalDate day, long now, String event) throws Exception {
        return update(state,json,schedule,groups,day,now,event,pattern(null));
    }

    static JSONObject update(JSONObject state, String json, Schedule schedule, Map<String,Integer> groups,
                             LocalDate day, long now, String event, Pattern queuePattern) throws Exception {
        JSONArray rows = new JSONObject(json).getJSONArray("data");
        if (!applies(state,day)) {
            for (String key : new String[]{"confirmed","at","pending","since","conflict"}) state.remove(key);
        }
        state.put("day",day.toString());
        Set<Long> matches = new HashSet<>();
        String seen = "";
        boolean conflict = false;
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!event.equals(row.optString("type"))) continue;
            Instant start = Instant.parse(row.getString("start_at"));
            Instant end = Instant.parse(row.getString("finish_at"));
            if (!start.atZone(Schedule.ZONE).toLocalDate().equals(day) || !end.isAfter(start)) continue;
            String name = parse(row.optString("reason"),queuePattern,groups);
            if (name.isEmpty() || (!seen.isEmpty() && !seen.equals(name))) {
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
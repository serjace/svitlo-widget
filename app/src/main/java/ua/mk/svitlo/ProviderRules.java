package ua.mk.svitlo;

import android.content.SharedPreferences;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/** Signed data only. A rule cannot change the host, send an address or execute code. */
final class ProviderRules {
    private static final String KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEufuuR2Bo5KUCXFMwUN/IVm6618A0GGIasw3RN1yqnXeD74Qt6BsI7h2hdE7z/M8udAUBIByuN1pmTPiouDYdiA==";
    static final String SOURCE = "https://raw.githubusercontent.com/serjace/svitlo-widget/codex/provider-rules/providers.json";
    static final ProviderRules DEFAULT = new ProviderRules();
    final String path, event, envelope;
    final int version;
    final boolean riskFirst;
    final java.util.regex.Pattern queuePattern;
    private final Map<String,String> aliases = new HashMap<>();

    private ProviderRules() {
        path = "/api/v2/schedule/active";
        event = "GAO";
        version = 1;
        envelope = "";
        riskFirst = false;
        queuePattern = QueueEvidence.pattern(null);
    }

    ProviderRules(String signed) throws Exception {
        if (signed.length() > 16384) throw new IOException();
        JSONObject outer = new JSONObject(signed);
        byte[] body = Base64.getDecoder().decode(outer.getString("payload"));
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(KEY))));
        verifier.update(body);
        if (!verifier.verify(Base64.getDecoder().decode(outer.getString("signature"))))
            throw new SignatureException();
        JSONObject rule = new JSONObject(new String(body, StandardCharsets.UTF_8));
        if (rule.getInt("schema") != 1) throw new IllegalArgumentException();
        envelope = signed;
        version = rule.getInt("version");
        path = rule.getString("endpoint");
        event = rule.getString("event");
        queuePattern = QueueEvidence.pattern(rule.has("queueLabels") ? rule.getJSONArray("queueLabels") : null);
        riskFirst = rule.optBoolean("riskFirst", false);
        if (version < 1 || !path.matches("/api/[a-zA-Z0-9_/-]{1,120}") || path.contains("//")
                || !event.matches("[A-Z_]{2,32}") || "PLAN".equals(event) || "AVARIYA".equals(event))
            throw new IllegalArgumentException();
        JSONObject states = rule.getJSONObject("aliases");
        for (Iterator<String> keys = states.keys(); keys.hasNext();) {
            String name = keys.next(), to = states.getString(name);
            if (!name.matches("[A-Z0-9_]{1,48}") || Schedule.code(name) >= 0 || Schedule.code(to) < 0)
                throw new IllegalArgumentException();
            aliases.put(name, to);
        }
    }

    String normalize(String raw, boolean trial) throws Exception {
        if (this == DEFAULT) return raw;
        JSONArray days = new JSONArray(raw);
        int count = 0;
        for (int i=0; i<days.length(); i++) {
            JSONArray rows = days.getJSONObject(i).optJSONArray("series");
            if (rows == null) continue;
            for (int j=0; j<rows.length(); j++) {
                JSONObject row = rows.getJSONObject(j);
                String type = row.getString("type");
                if (aliases.containsKey(type)) row.put("type", aliases.get(type));
                if (trial && Schedule.code(row.getString("type")) < 0) throw new IllegalArgumentException();
                count++;
            }
        }
        if (trial && count == 0) throw new IllegalArgumentException();
        return days.toString();
    }

    void validateToday(String active, java.time.LocalDate today, Map<String,Integer> groups) throws Exception {
        JSONArray days = new JSONArray(active);
        for (int i=0; i<days.length(); i++) {
            JSONObject day = days.getJSONObject(i);
            if (!java.time.Instant.parse(day.getString("from")).atZone(Schedule.ZONE)
                    .toLocalDate().equals(today)) continue;
            JSONArray rows = day.getJSONArray("series");
            if (rows.length() == 0) continue;
            for (int j=0; j<rows.length(); j++) {
                if (!groups.containsValue(rows.getJSONObject(j).getInt("outage_queue_id")))
                    throw new IllegalArgumentException();
            }
            return;
        }
        throw new IllegalArgumentException();
    }

    static ProviderRules cached(SharedPreferences p, String key) {
        try { return new ProviderRules(p.getString(key, "")); }
        catch (Exception ignored) { return DEFAULT; }
    }

    static ProviderRules check(SharedPreferences p, ProviderRules current, long now) {
        if (now - p.getLong("rulesChecked", 0) < 3600000L) return current;
        p.edit().putLong("rulesChecked", now).apply();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection)new URL(SOURCE).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(3500);
            c.setReadTimeout(3500);
            if (c.getResponseCode() != 200) throw new IOException();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = c.getInputStream()) {
                byte[] buf = new byte[2048];
                int n;
                while ((n=input.read(buf)) != -1) {
                    if (bytes.size()+n > 16384) throw new IOException();
                    bytes.write(buf,0,n);
                }
            }
            ProviderRules next = new ProviderRules(bytes.toString("UTF-8"));
            if (next.version > Math.max(current.version, p.getInt("rulesMax",1))) return next;
            p.edit().putString("ruleStatus", "підпис перевірено").apply();
        } catch (Exception ignored) {
            p.edit().putString("ruleStatus","локальні · оновлення недоступне").apply();
        } finally { if (c != null) c.disconnect(); }
        return current;
    }

    static void activate(SharedPreferences p, ProviderRules old, ProviderRules next) {
        SharedPreferences.Editor edit = p.edit();
        if (next.version > old.version) edit.putString("rulesBackup",old.envelope);
        edit.putString("rules",next.envelope).putInt("ruleVersion",next.version)
                .putInt("rulesMax",Math.max(next.version,p.getInt("rulesMax",1)))
                .putString("ruleStatus",next.version > old.version ? "оновлено" : "повернуто попередні правила").apply();
    }
}
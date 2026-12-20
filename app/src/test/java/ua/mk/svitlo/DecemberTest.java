package ua.mk.svitlo;

import org.json.*;
import org.junit.Test;
import java.time.*;
import java.util.*;
import static org.junit.Assert.*;

public class DecemberTest {
    final LocalDate day = LocalDate.of(2026,12,18);
    final Store store = new Store(new MemoryPreferences().preferences);
    String get(String key) throws Exception {
        try (java.io.InputStream input = getClass().getResourceAsStream("/dec18/"+key+".json")) {
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    Schedule load(String active) throws Exception {
        Schedule.validatePayload(get("time-series"), active, "[]", "[]", get("3"));
        store.saveCache(get("time-series"),active,"[]","[]",get("3"),false);
        return Schedule.load(store);
    }
    @Test public void realScheduleAndExactHouse() throws Exception {
        Schedule s = load(get("active"));
        Address a = new Address();
        a.applyQueues(new JSONArray(get("outage-queue")));
        assertEquals("3.2", a.gpvName);
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        long midnight = day.atStartOfDay(Schedule.ZONE).toInstant().toEpochMilli();
        JSONObject state = QueueEvidence.update(new JSONObject(),get("works"),s,groups,day,midnight+1000,"GAO");
        a.resolve(state,"",groups,midnight+1000);
        assertTrue(a.temporary());
        assertEquals("1.1",a.queueName());
        assertEquals(14,a.queueId());
        assertEquals("3.2",Address.fromJson(a.toJson()).gpvName);
        int[] codes = s.slots(day,14);
        assertEquals(Schedule.PROBABLY,codes[0]);
        assertEquals(Schedule.OFF,codes[1]);
        assertEquals(Schedule.RISK,codes[6]);
        assertEquals(Schedule.ENABLE,codes[9]);
        assertEquals(Timeline.RISK,Status.compute(s,a,day.atTime(3,5).atZone(Schedule.ZONE)).level);
        assertTrue(DayOutages.entries(s,a,day,day.atStartOfDay(Schedule.ZONE)).stream()
                .anyMatch(x->x.level==Timeline.RISK));
        QueueEvidence.update(state,"{\"data\":[]}",s,groups,day,2000,"GAO");
        assertEquals("3.2",a.forDay(day.plusDays(1)).queueName());
        assertEquals("1.1",a.forDay(day).queueName());
        long next = day.plusDays(1).atStartOfDay(Schedule.ZONE).toInstant().toEpochMilli();
        a.resolve(state,"",groups,next-1);
        assertEquals("1.1",a.queueName());
        a.resolve(state,"",groups,next);
        assertFalse(a.uncertain);
        assertEquals("3.2",a.queueName());
        a.resolve(state,"2.1",groups,next);
        assertEquals("2.1",a.forDay(day.plusDays(2)).queueName());
        assertFalse(a.temporary());
        QueueEvidence.update(state,get("works").replaceFirst("1[.]1","3.2"),s,groups,day,3000,"GAO");
        assertTrue(state.getBoolean("conflict"));
        assertEquals("1.1",state.getString("confirmed"));
        int[] returned = s.slots(day,14);
        s.days.get(day).put(20, returned);
        QueueEvidence.update(state,get("works").replace("1.1","3.2"),s,groups,day,4000,"GAO");
        a.resolve(state,"",groups,midnight+4000);
        assertFalse(a.temporary());
        assertEquals("3.2",a.queueName());
    }
    @Test public void standaloneQueuesAndWidget() throws Exception {
        Schedule s = load(get("active"));
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        List<Address> list = new ArrayList<>();
        Address house = new Address();
        house.domId = 11;
        house.applyQueues(new JSONArray(get("outage-queue")));
        list.add(house);
        for (String number : groups.keySet()) {
            Address a = Address.forQueue(number,groups.get(number));
            a.nfMode = 2;
            list.add(a);
        }
        store.saveAddresses(list);
        store.setActiveDom(11);
        assertEquals(13,store.addresses().size());
        for (String number : groups.keySet()) {
            store.cycleWidget(1);
            Address a = store.widgetAddress(2);
            assertTrue(a.queueOnly);
            assertEquals(2,a.nfMode);
            assertEquals(number,a.queueName());
            assertEquals(groups.get(number).intValue(),a.queueId());
            assertTrue(s.works(a.domId).isEmpty());
            assertEquals(number,a.forDay(day.plusDays(1)).queueName());
        }
        store.removeAddress(store.active().domId);
        assertEquals(12,store.addresses().size());
        assertEquals("3.2",store.find(11).gpvName);
    }

    @Test public void oneEventSelectsWholeDayEvenWithoutRedSlots() throws Exception {
        JSONObject row = new JSONObject().put("type","GAO").put("reason","ГПВ-черга 1.1")
                .put("start_at","2026-12-20T08:00:00Z").put("finish_at","2026-12-20T10:00:00Z");
        LocalDate date = LocalDate.of(2026,12,20);
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        String json = new JSONObject().put("data",new JSONArray().put(row)).toString();
        long start = date.atStartOfDay(Schedule.ZONE).toInstant().toEpochMilli();
        JSONObject state = QueueEvidence.update(new JSONObject(),json,new Schedule(),groups,date,start,"GAO");
        Address a = new Address();
        a.applyQueues(new JSONArray(get("outage-queue")));
        for (int hour : new int[]{0,7,11,23}) {
            a.resolve(state,"",groups,start+hour*3600000L);
            assertEquals("1.1",a.queueName());
            assertFalse(a.uncertain);
        }
        assertEquals("3.2",a.forDay(date.plusDays(1)).queueName());
    }

    @Test public void sharedQueueCases() throws Exception {
        JSONArray cases = new JSONArray(get("queue-cases"));
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        for (int i=0; i<cases.length(); i++) {
            JSONArray pair = cases.getJSONArray(i);
            String reason = pair.getString(0);
            assertEquals(reason,pair.getString(1),QueueEvidence.parse(reason,QueueEvidence.pattern(null),groups));
        }
    }
    @Test public void shortQueueLabelsWithCommasAndOptionalWord() throws Exception {
        Schedule s = load(get("active"));
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        for (String label : new String[]{"ГПВ заміна 11","заміна 1.1 гпв","ГПВ 1,1.", "ГПВ 1,1", "ГПВ 1.1", "ГПВ: підчерга № 1, 1", "ГПВ черга 1.1."}) {
            JSONArray rows = new JSONObject(get("works")).getJSONArray("data");
            for (int i=0; i<rows.length(); i++) rows.getJSONObject(i).put("reason","Графік погодинних відключень | "+label);
            JSONObject state = QueueEvidence.update(new JSONObject(),new JSONObject().put("data",rows).toString(),
                    s,groups,day,1000,"GAO");
            assertEquals(label,"1.1",state.getString("confirmed"));
            assertFalse(state.getBoolean("conflict"));
        }
        for (String label : new String[]{"ГПВ 1.1.2026","ГПВ 1,10","ГПВ 1,1 і 3,2","ГПВ 9,9","початок 1,1"}) {
            JSONArray rows = new JSONObject(get("works")).getJSONArray("data");
            for (int i=0; i<rows.length(); i++) rows.getJSONObject(i).put("reason",label);
            JSONObject state = QueueEvidence.update(new JSONObject(),new JSONObject().put("data",rows).toString(),
                    s,groups,day,1000,"GAO");
            assertFalse(label,state.has("confirmed"));
        }
    }
    @Test public void optionalQueueLabelRulesAreLiteralAndBounded() throws Exception {
        Schedule s = load(get("active"));
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        ProviderRules rules = new ProviderRules(get("labels"));
        String works = get("works").replace("черга 1.1","група: 1,1");
        JSONObject state = QueueEvidence.update(new JSONObject(),works,s,groups,day,1000,rules.event,rules.queuePattern);
        assertEquals("1.1", state.getString("confirmed"));
        assertThrows(IllegalArgumentException.class, () -> QueueEvidence.pattern(new JSONArray().put(".*")));
    }
    @Test public void singleEvidenceAndWrongDay() throws Exception {
        Schedule s = load(get("active"));
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        JSONObject row = new JSONObject(get("works")).getJSONArray("data").getJSONObject(0);
        String json = new JSONObject().put("data",new JSONArray().put(row)).toString();
        JSONObject state = QueueEvidence.update(new JSONObject(),json,s,groups,day.plusDays(1),1000,"GAO");
        assertFalse(state.has("pending"));
        QueueEvidence.update(state,json,s,groups,day,2000,"GAO");
        assertEquals("1.1",state.getString("confirmed"));
        QueueEvidence.update(state,json,s,groups,day,302000,"GAO");
        assertEquals("1.1",state.getString("confirmed"));
        QueueEvidence.update(state,json,s,groups,day.plusDays(1),303000,"GAO");
        assertFalse(state.has("confirmed"));
        assertFalse(state.has("pending"));
    }
    @Test public void overlapUnknownAndLegacy() throws Exception {
        assertEquals(Schedule.OFF,Schedule.merge(Schedule.RISK,Schedule.OFF));
        assertEquals(Schedule.OFF,Schedule.merge(Schedule.OFF,Schedule.RISK));
        assertEquals(Schedule.SURE_OFF,Schedule.merge(Schedule.SURE_OFF,Schedule.PROBABLY));
        assertEquals(-1,Schedule.merge(Schedule.RISK,-1));
        JSONArray days = new JSONArray(get("active"));
        JSONArray rows = days.getJSONObject(0).getJSONArray("series");
        for (int i=rows.length()-1;i>=0;i--) if ("POSSIBLE_OUTAGE".equals(rows.getJSONObject(i).getString("type"))) rows.remove(i);
        int[] old = load(days.toString()).slots(day,14);
        assertEquals(Schedule.ENABLE,old[6]);
        assertEquals(Schedule.OFF,old[1]);
        rows.put(new JSONObject().put("time_series_id",7).put("outage_queue_id",14).put("type","NEW"));
        int[] mixed = load(days.toString()).slots(day,14);
        assertEquals(-1,mixed[6]);
        assertEquals(Schedule.OFF,mixed[1]);
    }
    @Test public void shortLabelsStayDistinctInWidgetAndApp() throws Exception {
        Schedule schedule = load(get("active"));
        Address a = new Address();
        a.gpvId = 14;
        Status orange = Status.compute(schedule,a,day.atTime(0,5).atZone(Schedule.ZONE));
        assertEquals("Світло можливе",orange.title);
        assertEquals("Світло можливе",Status.rowLabel(new int[]{28,29,Timeline.MAYBE,0}));
        assertEquals("Відключення можливе",Timeline.name(Timeline.RISK));
        assertEquals("Світла немає",Status.rowLabel(new int[]{29,35,Timeline.OFF,0}));
        assertTrue(Status.change(Timeline.MAYBE,Timeline.ON,28).contains("Світло можливе з 14:00"));
    }
    @Test public void warningDoesNotMaskDefiniteStart() {
        assertFalse(store.flag(Store.F_RISK));
        int[] c = {0,Schedule.RISK,Schedule.RISK,Schedule.OFF};
        assertEquals(1,BeforeWarning.nextStart(c,0,true,true));
        assertEquals(3,BeforeWarning.nextStart(c,0,true,false));
        assertEquals(3,BeforeWarning.nextStart(c,1,true,true));
    }
    @Test public void publishedRulesPassLiveDataAndRejectWrongDay() throws Exception {
        ProviderRules rules = new ProviderRules(get("published"));
        String active = rules.normalize(get("active"),true);
        Map<String,Integer> groups = QueueEvidence.groups(get("3"));
        rules.validateToday(active,day,groups);
        assertThrows(Exception.class,()->rules.validateToday(active,day.plusDays(1),groups));
        assertThrows(Exception.class,()->rules.validateToday(active,day,Collections.emptyMap()));
        assertEquals(Schedule.OFF,load(active).slots(day,14)[1]);
    }
    @Test public void missingIntervalsNeverCancelOutages() {
        assertFalse(ScheduleNews.relevant("[3, 0]",new int[]{-1,0},0));
    }
    @Test public void savedAddressPreservesManualChoiceAndDirectory() throws Exception {
        Schedule schedule = load(get("active"));
        assertNull(schedule.slots(day,9999));
        Address address = new Address();
        address.domId = 123;
        address.applyQueues(new JSONArray(get("outage-queue")));
        address.name = "Дім";
        address.notify = false;
        store.saveAddresses(Collections.singletonList(address));
        store.p.edit().putString("choice_123","2.1").apply();
        Address saved = store.find(123);
        assertEquals("2.1", saved.queueName());
        assertEquals("3.2", saved.gpvName);
        assertFalse(saved.notify);
        store.saveAddresses(Collections.singletonList(saved));
        store.p.edit().putString("choice_123","").apply();
        assertEquals("3.2",store.find(123).queueName());
        assertEquals("Дім",store.find(123).name);
    }
    @Test public void signedConfigAndFallback() throws Exception {
        String signed = get("rule");
        ProviderRules r = new ProviderRules(signed);
        String mapped = r.normalize(get("active").replace("POSSIBLE_OUTAGE","MAYBE_OFF"),true);
        assertEquals(Schedule.RISK,load(mapped).slots(day,14)[6]);
        assertThrows(Exception.class,()->new ProviderRules(get("invalid")));
        assertThrows(Exception.class,()->new ProviderRules(new JSONObject(signed).put("payload","AAAA").toString()));
        assertThrows(Exception.class,()->r.normalize("[]",true));
        ProviderRules.activate(store.p,ProviderRules.DEFAULT,r);
        assertEquals(2,ProviderRules.cached(store.p,"rules").version);
        assertEquals(1,ProviderRules.cached(store.p,"rulesBackup").version);
    }
}
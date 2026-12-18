package ua.mk.svitlo;

import org.junit.Test;
import static org.junit.Assert.*;

public class WidgetTextTest {
    // SansSerif widths per 1000 units measured on JDK 17, regular and bold.
    // Android computes the actual widths with TextPaint and StaticLayout.
    private static int width(String word, int weight) {
        switch (word) {
            case "Світло": return weight == 0 ? 3074 : 3351;
            case "є": return weight == 0 ? 511 : 553;
            case "Світла": return weight == 0 ? 3074 : 3296;
            case "немає": return weight == 0 ? 2863 : 3009;
            case "Відключення": return weight == 0 ? 5967 : 6553;
            case "можливе": return weight == 0 ? 4143 : 4481;
            case "Ризик": return weight == 0 ? 2681 : 2895;
            case "вимкнення": return weight == 0 ? 4970 : 5422;
            case "Є": return weight == 0 ? 719 : 712;
            case "ризик": return weight == 0 ? 2570 : 2838;
            case "до": return weight == 0 ? 1140 : 1246;
            case "14:30": return weight == 0 ? 2503 : 2558;
            case "_": return weight == 0 ? 278 : 278;
            default: throw new AssertionError(word);
        }
    }

    static WidgetText.Measure measure(int width, int weight) {
        return (text, size, maxLines) -> {
            int lines = 1, current = 0;
            for (String word : text.split(" ")) {
                int wordWidth = width(word, weight);
                int candidate = current == 0 ? wordWidth : current + width("_", weight) + wordWidth;
                if (candidate*size/1000 <= width*.95) current = candidate;
                else {
                    if (++lines > maxLines || wordWidth*size/1000 > width*.95) return false;
                    current = wordWidth;
                }
            }
            return true;
        };
    }

    @Test public void bothSizesKeepStatusAndTimeAcrossScales() {
        int[][] sizes = {{110,70},{110,110},{140,140},{160,160},{200,110},{250,140},{320,160},{360,190},{420,220}};
        for (int[] size : sizes) for (float scale : new float[]{.85f,1,1.15f,1.3f})
        for (float system : new float[]{1,1.15f,1.3f,1.5f,2}) for (int weight : new int[]{0,1}) {
            boolean small = size[0] < 200;
            WidgetText.Measure fit = measure(size[0] - (small ? 24 : 28),weight);
            float header = size[1] < 118 ? 0 : Math.max(small ? 32 : 34, 18*scale*system*1.18f+1);
            float available = size[1] - (size[1]<100 ? 4 : 20) - header - 6;
            for (int level : new int[]{Timeline.ON, Timeline.MAYBE, Timeline.RISK, Timeline.OFF}) {
                String label = small && level==Timeline.RISK ? "Ризик вимкнення" : Timeline.name(level);
                float budget = Math.min(available-18,Math.max(40,available*.55f));
                float wanted = (small ? 26 : 31)*scale*system;
                WidgetText.Block title = WidgetText.fit(label,wanted,budget,2,fit);
                if (title==null) title = WidgetText.fit(level==Timeline.RISK ? "Є ризик" : label,wanted,available-18,2,fit);
                String config = label+" "+size[0]+"x"+size[1]+" "+scale+" "+system+" "+weight;
                assertNotNull(config,title);
                WidgetText.Block detail = WidgetText.fit("до 14:30",19*scale*system,available-title.height(),2,fit);
                assertNotNull(config,detail);
                assertTrue(config, title.height()+detail.height() <= available+0.01f);
            }
        }
    }

    @Test public void compactTimeNeverInventsEndOfEmergency() {
        Status s = new Status();
        s.level = Timeline.OFF;
        s.shortDetail = "аварійне";
        s.next.add(new int[]{23,-1,Timeline.OFF,1});
        assertEquals("аварійне", WidgetText.untilChange(s));
        s.next.set(0,new int[]{23,24,Timeline.MAYBE,0});
        assertEquals("до 12:00", WidgetText.untilChange(s));
    }
}

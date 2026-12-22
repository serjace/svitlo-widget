package ua.mk.svitlo;

import org.junit.Test;
import static org.junit.Assert.*;

public class WidgetScaleTest {
    @Test public void autoAndManualAreExclusive() {
        Store store = new Store(new MemoryPreferences().preferences);
        assertEquals(0f,store.widgetScale(),0f);
        float[] sizes = {.85f,1f,1.15f,1.30f};
        for (float size : sizes) {
            assertEquals(size,WidgetText.scale(0,size),0f);
            store.setWidgetScale(size);
            for (float system : new float[]{.8f,1f,1.5f,2f})
                assertEquals(size,WidgetText.scale(store.widgetScale(),system),0f);
        }
        store.setWidgetScale(0);
        assertEquals(1.3f,WidgetText.scale(store.widgetScale(),2f),0f);
    }

    @Test public void heightAndScaleControlRows() {
        for (int h=25; h<300; h++) {
            assertTrue(WidgetText.capacity(h,16)>=WidgetText.capacity(h,20.8f));
            assertTrue(WidgetText.capacity(h,16)<=WidgetText.capacity(h+1,16));
        }
        assertEquals(1,WidgetText.capacity(30,21));
        assertEquals(5,WidgetText.capacity(200,14));
    }

    @Test public void presetsAndGaps() {
        float prev = 0;
        for (float scale : new float[]{.85f,1f,1.15f,1.3f}) {
            float size = WidgetText.body(scale);
            assertTrue(size >= prev+4);
            assertTrue(WidgetText.heading(scale) > size);
            prev = size;
            for (int h=40; h<=300; h++) {
                int n = WidgetText.capacity(h,size);
                int gap = WidgetText.spacing(h,size,n);
                assertTrue(gap >= 3 && gap <= 10);
                assertTrue(n*(size*1.22f+1+gap) <= h+.01f);
            }
        }
    }

    @Test public void preserveRiskAndDay() {
        assertEquals("16:00–18:00   Можуть вимкнути",WidgetText.period(new int[]{32,36,Timeline.RISK,0},false));
        assertEquals("З 16:00 світло є",WidgetText.period(new int[]{32,36,Timeline.ON,0},true));
        assertEquals("Завтра 00:00–02:00   Світло можливе",WidgetText.period(new int[]{48,52,Timeline.MAYBE,0},false));
    }
}

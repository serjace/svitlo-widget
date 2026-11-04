package ua.mk.svitlo;

import org.junit.Test;
import static org.junit.Assert.*;

public class DayScrollTest {
    @Test public void visibleCurrentRowKeepsTheGridAndTopOfPage() {
        assertEquals(0, DayScroll.initial(600, 500, 220, 100));
        assertEquals(0, DayScroll.initial(600, 2000, 450, 100));
    }

    @Test public void partiallyVisibleCurrentRowDoesNotMove() {
        assertEquals(0, DayScroll.initial(600, 2000, 580, 120));
    }

    @Test public void lastRowScrollsOnlyToNaturalBottom() {
        assertEquals(1400, DayScroll.initial(600, 2000, 1800, 120));
    }

    @Test public void existingFutureRowsNeedNoExtraBlankSpace() {
        assertEquals(1650, DayScroll.initial(600, 3000, 1800, 120));
    }

    @Test public void largeSystemFontKeepsTheHeadingOfAnOversizedRowVisible() {
        assertEquals(1400, DayScroll.initial(500, 2600, 1400, 800));
    }

    @Test public void placementAdaptsToDifferentViewportAndTextSizes() {
        for (int viewport : new int[]{400, 700, 1000}) {
            for (int rowHeight : new int[]{80, 160, 240}) {
                int offset = DayScroll.initial(viewport, 5000, 2100, rowHeight);
                assertEquals(viewport * 0.35, 2100 + rowHeight / 2.0 - offset, 1.0);
                assertTrue(offset <= 5000 - viewport);
            }
        }
        assertEquals(0, DayScroll.initial(0, 1000, 600, 120));
    }
}

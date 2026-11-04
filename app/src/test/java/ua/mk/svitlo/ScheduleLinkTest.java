package ua.mk.svitlo;

import org.junit.Test;
import java.time.LocalDate;
import static org.junit.Assert.*;

public class ScheduleLinkTest {
    private final LocalDate today = LocalDate.of(2026, 11, 4);

    @Test public void todayAndTomorrowOpenTheirOwnTab() {
        assertEquals(0, ScheduleLink.day(today.toString(), today, 1));
        assertEquals(1, ScheduleLink.day(today.plusDays(1).toString(), today, 0));
    }

    @Test public void tomorrowNotificationBecomesTodayAfterMidnight() {
        String postedFor = today.plusDays(1).toString();
        assertEquals(0, ScheduleLink.day(postedFor, today.plusDays(1), 1));
        assertEquals(0, ScheduleLink.day(postedFor, today.plusDays(2), 1));
    }

    @Test public void calendarDatesWorkAcrossClockChangesAndNewYear() {
        for (LocalDate date : new LocalDate[]{LocalDate.of(2026, 3, 28),
                LocalDate.of(2026, 10, 24), LocalDate.of(2026, 12, 31)}) {
            assertEquals(1, ScheduleLink.day(date.plusDays(1).toString(), date, 0));
            assertEquals(0, ScheduleLink.day(date.plusDays(1).toString(), date.plusDays(1), 1));
        }
    }

    @Test public void oldEntryPointsAndMalformedDatesUseASafeTab() {
        assertEquals(1, ScheduleLink.day(null, today, 1));
        assertEquals(0, ScheduleLink.day("bad date", today, 0));
        assertEquals(0, ScheduleLink.day(null, today, -1));
        assertEquals(1, ScheduleLink.day(null, today, 7));
    }

    @Test public void notificationIntentsHaveIndependentIdentitiesForEachHouseAndDate() {
        String first = ScheduleLink.identity(123, today);
        assertNotEquals(first, ScheduleLink.identity(456, today));
        assertNotEquals(first, ScheduleLink.identity(123, today.plusDays(1)));
        assertEquals(first, ScheduleLink.identity(123, today));
    }
}

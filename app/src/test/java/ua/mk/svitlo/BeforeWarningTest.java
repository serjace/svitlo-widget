package ua.mk.svitlo;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class BeforeWarningTest {
    @Test public void toggleSelectsPossibleOrDefiniteStartFromTheSameSchedule() {
        int[] codes = new int[96];
        Arrays.fill(codes, 20, 22, Schedule.PROBABLY);
        Arrays.fill(codes, 22, 24, Schedule.OFF);
        assertEquals(20, BeforeWarning.nextStart(codes, 18, true));
        assertEquals(22, BeforeWarning.nextStart(codes, 18, false));
        assertFalse(BeforeWarning.starts(codes, 22, true));
        assertTrue(BeforeWarning.starts(codes, 22, false));
    }

    @Test public void continuousYellowRedYellowHasOnlyOneAdvanceWarning() {
        int[] codes = new int[48];
        Arrays.fill(codes, 20, 22, Schedule.PROBABLY);
        Arrays.fill(codes, 22, 24, Schedule.SURE_OFF);
        codes[24] = Schedule.PROBABLY;
        for (int now = 20; now < 25; now++) assertEquals(-1, BeforeWarning.nextStart(codes, now, true));
        assertEquals("Можливе відключення: 10:00–11:00.\nВідключення за ГПВ: 11:00–12:00.\n"
                + "Можливе відключення: 12:00–12:30.", BeforeWarning.text(codes, 20, true));
    }

    @Test public void greenGapAllowsANewWarningAndUnknownDataStopsTheSearch() {
        int[] codes = new int[48];
        codes[20] = Schedule.PROBABLY;
        codes[22] = Schedule.OFF;
        assertEquals(22, BeforeWarning.nextStart(codes, 20, true));
        codes[21] = -1;
        assertEquals(-1, BeforeWarning.nextStart(codes, 20, true));
        assertEquals(-1, BeforeWarning.nextStart(codes, 20, false));
    }

    @Test public void yellowOnlyIsOptionalAndDefiniteWarningsKeepFollowingYellowDetails() {
        int[] codes = new int[48];
        codes[20] = Schedule.PROBABLY;
        assertEquals(-1, BeforeWarning.nextStart(codes, 18, false));
        assertEquals(20, BeforeWarning.nextStart(codes, 18, true));
        codes[20] = Schedule.OFF;
        codes[21] = Schedule.SURE_OFF;
        codes[22] = Schedule.PROBABLY;
        assertEquals("Відключення за ГПВ: 10:00–11:00.\nМожливе відключення: 11:00–11:30.",
                BeforeWarning.text(codes, 20, false));
    }

    @Test public void continuousOutageAcrossMidnightDoesNotBecomeASecondWarning() {
        int[] codes = new int[96];
        codes[47] = Schedule.PROBABLY;
        Arrays.fill(codes, 48, 52, Schedule.OFF);
        assertEquals(47, BeforeWarning.nextStart(codes, 46, true));
        assertEquals(-1, BeforeWarning.nextStart(codes, 47, true));
        assertEquals(48, BeforeWarning.nextStart(codes, 47, false));
    }
}

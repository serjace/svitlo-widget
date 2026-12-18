package ua.mk.svitlo;

/** One advance warning for a continuous possible/definite outage, shared with alarm planning. */
final class BeforeWarning {
    private BeforeWarning() {}

    static boolean starts(int[] codes, int index, boolean possible) {
        int min = possible ? Schedule.PROBABLY : Schedule.OFF;
        return index >= 0 && index < codes.length && codes[index] >= min
                && (index == 0 || codes[index - 1] < min);
    }

    static boolean starts(int[] codes, int index, boolean possible, boolean risk) {
        return starts(codes, index, possible) || (risk && index >= 0 && index < codes.length
                && codes[index] == Schedule.RISK && (index == 0 || codes[index-1] == Schedule.ENABLE));
    }

    static int nextStart(int[] codes, int nowIndex, boolean possible) {
        return nextStart(codes, nowIndex, possible, false);
    }

    static int nextStart(int[] codes, int nowIndex, boolean possible, boolean risk) {
        for (int j = nowIndex + 1; j < codes.length && codes[j] >= 0; j++) {
            if (starts(codes, j, possible, risk)) return j;
        }
        return -1;
    }

    static String text(int[] codes, int start, boolean possible) {
        int min = possible ? Schedule.PROBABLY : Schedule.OFF;
        if (codes[start] == Schedule.RISK) {
            int stop = Status.runEnd(codes, start, Schedule.RISK, Schedule.RISK);
            return "Відключення можливе: " + Status.at(start) + "–" + Status.at(stop)
                    + ". Лише в разі посилення обмежень.";
        }
        int end = Status.runEnd(codes, start, min, Schedule.SURE_OFF);
        // Keep the existing definite-outage notice's following possible period visible too.
        if (!possible && end < codes.length && codes[end] == Schedule.PROBABLY) {
            end = Status.runEnd(codes, end, Schedule.PROBABLY, Schedule.PROBABLY);
        }
        StringBuilder result = new StringBuilder();
        for (int j = start; j < end; ) {
            boolean maybe = codes[j] == Schedule.PROBABLY;
            int stop = Math.min(end, Status.runEnd(codes, j,
                    maybe ? Schedule.PROBABLY : Schedule.OFF,
                    maybe ? Schedule.PROBABLY : Schedule.SURE_OFF));
            if (result.length() > 0) result.append("\n");
            result.append(maybe ? "Світло можливе: " : "Відключення за ГПВ: ")
                    .append(Status.at(j)).append("–").append(Status.at(stop)).append(".");
            j = stop;
        }
        return result.toString();
    }
}

package ua.mk.svitlo;

/** One advance warning for a continuous possible/definite outage, shared with alarm planning. */
final class BeforeWarning {
    private BeforeWarning() {}

    static boolean starts(int[] codes, int index, boolean possible) {
        int min = possible ? Schedule.PROBABLY : Schedule.OFF;
        return index >= 0 && index < codes.length && codes[index] >= min
                && (index == 0 || codes[index - 1] < min);
    }

    static int nextStart(int[] codes, int nowIndex, boolean possible) {
        for (int j = nowIndex + 1; j < codes.length && codes[j] >= 0; j++) {
            if (starts(codes, j, possible)) return j;
        }
        return -1;
    }

    static String text(int[] codes, int start, boolean possible) {
        int min = possible ? Schedule.PROBABLY : Schedule.OFF;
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
            result.append(maybe ? "Можливе відключення: " : "Відключення за ГПВ: ")
                    .append(Status.at(j)).append("–").append(Status.at(stop)).append(".");
            j = stop;
        }
        return result.toString();
    }
}

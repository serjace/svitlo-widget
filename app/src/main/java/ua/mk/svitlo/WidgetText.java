package ua.mk.svitlo;

/** Budget the status and next change together. Android supplies the actual font metrics. */
final class WidgetText {
    static float scale(float selected, float system) {
        if (selected > 0) return selected;
        if (system < .925f) return .85f;
        if (system < 1.075f) return 1f;
        return system < 1.225f ? 1.15f : 1.30f;
    }

    static String label(int[] period) {
        if (period[3] == 1) return "Аварія";
        if (period[3] == 2) return "Планові роботи";
        return period[2] == Timeline.RISK ? "Можуть вимкнути" : Timeline.name(period[2]);
    }

    static String period(int[] period, boolean brief) {
        int start = period[0];
        String prefix = start >= 48 ? "Завтра " : "";
        String time = Status.hm(start % 48);
        String label = label(period);
        if (brief || period[1] < 0) return prefix + (start >= 48 ? "з " : "З ") + time
                + " " + label.toLowerCase(java.util.Locale.ROOT);
        return prefix + time + "–" + Status.hm(period[1]) + "   " + label;
    }

    // Presets are stored as scale IDs. Measure in dp once, even on large-font phones.
    static float heading(float k) {
        return k < 1 ? 23 : k < 1.1f ? 29 : k < 1.25f ? 35 : 41;
    }

    static float body(float k) {
        return k < 1 ? 15 : k < 1.1f ? 19 : k < 1.25f ? 23 : 27;
    }

    static int spacing(float height, float size, int count) {
        return Math.max(0, Math.min(10, (int)(height / count - size * 1.22f - 1)));
    }

    static int capacity(float height, float size) {
        return Math.max(1, Math.min(5, (int) (height / (size * 1.22f + 5))));
    }

    interface Measure { boolean fits(String text, float size, int lines); }

    static final class Block {
        final String text;
        final int lines;
        final float size;
        Block(String text, int lines, float size) {
            this.text = text;
            this.lines = lines;
            this.size = size;
        }
        float height() { return lines * (size * 1.18f + 1); }
    }

    static Block fit(String text, float wanted, float height, int maxLines, Measure measure) {
        Block best = null;
        for (int lines = 1; lines <= maxLines; lines++) {
            float limit = Math.min(wanted, (height / lines - 1) / 1.18f);
            for (float size = limit; size >= 12; size = (float)Math.ceil(size) - 1) {
                if (!measure.fits(text, size, lines)) continue;
                if (best == null || size > best.size + 1) best = new Block(text, lines, size);
                break;
            }
        }
        return best;
    }

    static String untilChange(Status status) {
        if (status.work != null || status.next.isEmpty()) return status.shortDetail;
        int end = status.next.get(0)[1];
        if (end <= status.nowIdx || end > 48 || status.level == Timeline.UNKNOWN) return status.shortDetail;
        return "до " + Status.hm(end);
    }
}

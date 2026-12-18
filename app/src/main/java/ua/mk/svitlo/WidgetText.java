package ua.mk.svitlo;

/** Budget the status and next change together. Android supplies the actual font metrics. */
final class WidgetText {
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

package ua.mk.svitlo;

/** Initial position of today's active row in the viewport below the toolbar and tabs. */
final class DayScroll {
    static int initial(int viewport, int contentHeight, int rowTop, int rowHeight) {
        if (viewport <= 0 || rowHeight <= 0) return 0;
        // If any part of the current row is already visible, keep the page as it is.
        if (rowTop < viewport && rowTop + rowHeight > 0) return 0;
        // A very tall row keeps its heading visible rather than centering its middle off-screen.
        int desiredTop = Math.max(0, Math.round(viewport * 0.35f - rowHeight / 2f));
        int offset = Math.max(0, rowTop - desiredTop);
        // Never create space below the list: a last row stays at the natural bottom.
        return Math.min(offset, Math.max(0, contentHeight - viewport));
    }
}

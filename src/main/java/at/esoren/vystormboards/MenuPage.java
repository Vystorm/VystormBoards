package at.esoren.vystormboards;

/** One page of a long menu list: at most {@link #LIMIT} entries; the page index is clamped to the pages there are. Pure. */
record MenuPage(int size, int index) {
    static final int LIMIT = 6;
    MenuPage { index = Math.clamp(index, 0, Math.max(0, (size - 1) / LIMIT)); }
    int start() { return index * LIMIT; }
    int end() { return Math.min(size, start() + LIMIT); }
}

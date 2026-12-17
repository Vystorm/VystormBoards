package at.esoren.vystormboards;

/** A message for the admin: a language key and its placeholder values ({@code created} when a board was made). Pure. */
record Outcome(String key, Object... values) {
    boolean created() { return "created".equals(key); }
}

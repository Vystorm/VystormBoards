package at.esoren.vystormboards;

import java.util.List;

/**
 * The admins' board picker as an HTML page for Core's HTML screens (1.28.0): every saved board with a small preview
 * of its first page ({@code previews/<name>.png} in the data folder), its size and place, and an Edit button.
 * Text only, no server calls; every value is escaped and curly braces are written as entities so Core's
 * {@code {...}} step never expands them. Any thread.
 */
final class PickerPage {
    /** Boards per page: four across, two down. */
    static final int PER_PAGE = 8;

    /** One board: its name, size ("4×3"), place, the label of its Edit button and whether a preview file was written. */
    record Card(String name, String size, String where, String edit, boolean preview) {}

    /** Texts in the viewer's language (plain, unescaped). */
    record Labels(String title, String empty, String newBoard, String search, String previous, String next) {}

    /** A click: {@code edit} (with the card's place on the page), {@code new}, {@code search} or {@code page} (with the page number). */
    record Click(String action, String board, int page) {}

    private PickerPage() {}

    static String html(List<Card> cards, int page, int pages, Labels l, String query) {
        StringBuilder b = new StringBuilder(4096);
        b.append("<html><head><title>").append(escape(l.title())).append("</title></head><body>");
        b.append("<div class=\"head\"><span class=\"title\">").append(escape(l.title())).append("</span> ");
        b.append("<button id=\"new\" class=\"primary\">").append(escape(l.newBoard())).append("</button></div>");
        b.append("<form class=\"search\"><input type=\"text\" name=\"search\" value=\"").append(escape(query == null ? "" : query))
                .append("\" placeholder=\"").append(escape(l.search())).append("\"> <button type=\"submit\" id=\"search\">")
                .append(escape(l.search())).append("</button></form>");
        if (cards.isEmpty()) b.append("<p class=\"muted\">").append(escape(l.empty())).append("</p>");
        else {
            b.append("<table class=\"grid\">");
            for (int i = 0; i < cards.size(); i++) {
                if (i % 4 == 0) b.append(i == 0 ? "<tr>" : "</tr><tr>");
                Card c = cards.get(i);
                b.append("<td class=\"card\">");
                if (c.preview()) b.append("<img src=\"previews/").append(escape(c.name().toLowerCase(java.util.Locale.ROOT))).append(".png\" width=\"96\" height=\"96\">");
                else b.append("<div class=\"nopreview\"></div>");
                b.append("<div class=\"name\">").append(escape(c.name())).append("</div>");
                b.append("<div class=\"muted\">").append(escape(c.size())).append(" · ").append(escape(c.where())).append("</div>");
                b.append("<button id=\"edit-").append(i).append("\">").append(escape(c.edit())).append("</button>");
                b.append("</td>");
            }
            b.append("</tr></table>");
        }
        if (pages > 1) {
            b.append("<div class=\"pages\">");
            if (page > 0) b.append("<button id=\"page-").append(page - 1).append("\">").append(escape(l.previous())).append("</button> ");
            if (page < pages - 1) b.append("<button id=\"page-").append(page + 1).append("\">").append(escape(l.next())).append("</button>");
            b.append("</div>");
        }
        return b.append("</body></html>").toString();
    }

    /** What a clicked element id means, or null for anything the picker does not know. */
    static Click click(String id) {
        if (id == null) return null;
        if (id.equals("new") || id.equals("search")) return new Click(id, null, 0);
        if (id.startsWith("edit-")) {
            // review fix: the button carries the card's place on the page, so any name in boards.yml works
            try { return new Click("edit", null, Integer.parseInt(id.substring(5))); }
            catch (NumberFormatException invalid) { return null; }
        }
        if (id.startsWith("page-")) {
            try { return new Click("page", null, Math.max(0, Integer.parseInt(id.substring(5)))); }
            catch (NumberFormatException invalid) { return null; }
        }
        return null;
    }

    /** Escapes text for element content and quoted attributes; braces too, so Core never reads them as placeholders. */
    static String escape(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;"); case '<' -> out.append("&lt;"); case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;"); case '\'' -> out.append("&#39;");
                case '{' -> out.append("&#123;"); case '}' -> out.append("&#125;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    static final String CSS = """
            html, body { background: #15171c; color: #e8e6e3; font-family: sans-serif; font-size: 13px; margin: 0; }
            body { padding: 10px; }
            .title { font-size: 18px; font-weight: bold; color: #f2c14e; }
            .muted { color: #9a9a9a; font-size: 11px; }
            .search { margin: 6px 0 8px 0; }
            .search input { background: #23262e; color: #e8e6e3; border: 1px solid #3a3f4b; padding: 3px 6px; width: 220px; }
            table.grid { border-collapse: separate; border-spacing: 8px; }
            td.card { background: #1f2229; border: 1px solid #343a46; border-radius: 6px; padding: 6px; vertical-align: top; width: 170px; text-align: center; }
            .nopreview { width: 96px; height: 96px; margin: 0 auto; background: #2a2e38; }
            .name { font-weight: bold; margin-top: 3px; }
            button { background: #2d3240; color: #e8e6e3; border: 1px solid #4a5163; border-radius: 4px; padding: 3px 7px; margin: 3px; font-size: 12px; }
            button.primary { background: #3d6b3f; border-color: #5a9a5c; }
            .pages { text-align: center; margin-top: 6px; }
            """;
}

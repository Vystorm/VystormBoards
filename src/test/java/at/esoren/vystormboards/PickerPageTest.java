package at.esoren.vystormboards;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The board picker as an HTML page (1.28.0): previews, buttons, paging and escaping, without a server. */
class PickerPageTest {
    private static final PickerPage.Labels L = new PickerPage.Labels("Boards", "No boards yet.", "New board", "Search", "Previous page", "Next page");

    private static PickerPage.Card card(String name, boolean preview) {
        return new PickerPage.Card(name, "4×3", "world 10 64 -5", "Edit " + name, preview);
    }

    @Test void givenBoardWithPreview_whenRendered_thenPictureNameAndEditButton() {
        String html = PickerPage.html(List.of(card("spawn-news", true)), 0, 1, L, null);
        assertTrue(html.contains("src=\"previews/spawn-news.png\""), html);
        assertTrue(html.contains("id=\"edit-0\""));
        assertTrue(html.contains("4×3") && html.contains("world 10 64 -5"));
        assertTrue(html.contains("id=\"new\""));
    }

    @Test void givenBoardWithoutPreview_whenRendered_thenNoBrokenPicture() {
        String html = PickerPage.html(List.of(card("draft", false)), 0, 1, L, null);
        assertFalse(html.contains("previews/draft.png"));
        assertTrue(html.contains("id=\"edit-0\""));
    }

    @Test void givenSearchTextWithMarkup_whenRendered_thenEscapedAndBracesNotLeftForCore() {
        String html = PickerPage.html(List.of(), 0, 1, L, "<b>{lang:x:y}");
        assertFalse(html.contains("<b>"));
        assertFalse(html.contains("{lang"), "Core would expand {...} placeholders");
        assertTrue(html.contains("No boards yet."));
    }

    @Test void givenThreePages_whenOnTheMiddle_thenBothPageButtons() {
        String html = PickerPage.html(List.of(card("a", true)), 1, 3, L, null);
        assertTrue(html.contains("id=\"page-0\"") && html.contains("id=\"page-2\""));
    }

    @Test void givenElementIds_whenParsed_thenActionAndBoardName() {
        assertEquals(new PickerPage.Click("edit", null, 3), PickerPage.click("edit-3"));
        assertEquals(new PickerPage.Click("page", null, 2), PickerPage.click("page-2"));
        assertEquals(new PickerPage.Click("new", null, 0), PickerPage.click("new"));
        assertEquals(new PickerPage.Click("search", null, 0), PickerPage.click("search"));
        assertNull(PickerPage.click("edit-lobby"));
        assertNull(PickerPage.click("page-x"));
        assertNull(PickerPage.click("delete-a"));
    }

    @Test void givenPreviewJustMade_whenAskedAgainSoon_thenNotRenderedAgainUntilItIsOld() {
        PickerHtml.Previews previews = new PickerHtml.Previews(30_000);
        assertTrue(previews.due("lobby", 1_000));
        previews.made("lobby", 1_000);
        assertFalse(previews.due("lobby", 20_000));
        assertTrue(previews.due("lobby", 31_001));
        assertTrue(previews.due("spawn", 20_000));
    }
}

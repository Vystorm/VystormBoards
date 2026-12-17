package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MenuPageTest {
    @Test void givenThirteenEntries_whenAskingForPageTwo_thenItHoldsTheLastEntry() {
        MenuPage page = new MenuPage(13, 2);
        assertEquals(12, page.start());
        assertEquals(13, page.end());
    }

    @Test void givenAPageBeyondTheEnd_whenMakingIt_thenTheLastPageIsUsed() {
        assertEquals(1, new MenuPage(12, 7).index());
        assertEquals(6, new MenuPage(12, 7).start());
    }

    @Test void givenANegativePage_whenMakingIt_thenTheFirstPageIsUsed() {
        assertEquals(0, new MenuPage(20, -3).index());
    }

    @Test void givenNoEntries_whenMakingAPage_thenItIsEmpty() {
        MenuPage page = new MenuPage(0, 0);
        assertEquals(0, page.start());
        assertEquals(0, page.end());
    }
}

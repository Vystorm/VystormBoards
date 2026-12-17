package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BoardFormatsTest {
    @Test void givenSecondsBelowAMinute_whenFormatting_thenOnlySecondsShow() {
        assertEquals("0s", BoardFormats.duration(0));
        assertEquals("59s", BoardFormats.duration(59));
    }

    @Test void givenMinutesAndHours_whenFormatting_thenTheSmallerUnitHasTwoDigits() {
        assertEquals("1m 00s", BoardFormats.duration(60));
        assertEquals("59m 59s", BoardFormats.duration(3599));
        assertEquals("1h 00m", BoardFormats.duration(3600));
        assertEquals("25h 01m", BoardFormats.duration(90060));
    }

    @Test void givenPercentages_whenDrawingTheVoteBar_thenItHasTenCellsRoundedAndClamped() {
        assertEquals("..........", BoardFormats.bar(0));
        assertEquals("|.........", BoardFormats.bar(5));
        assertEquals("|||||.....", BoardFormats.bar(50));
        assertEquals("||||||||||", BoardFormats.bar(100));
        assertEquals("||||||||||", BoardFormats.bar(250));
        assertEquals("..........", BoardFormats.bar(-40));
    }

    @Test void givenToday_whenAskingForTheDeadlineExample_thenItIsTomorrowAtSixInTheEvening() {
        assertEquals(LocalDate.now().plusDays(1) + "T18:00", BoardFormats.deadlineExample());
    }

    @Test void givenABoardSize_whenMakingARankingLayout_thenItIsHeaderBarTitleAndTopList() {
        List<Map<String, Object>> elements = BoardFormats.rankingElements(256, 256, "Best <miners>", "stat:MINE_BLOCK");
        assertEquals(List.of("rect", "text", "top"), elements.stream().map(e -> e.get("type")).toList());
        Map<String, Object> bar = elements.get(0), title = elements.get(1), top = elements.get(2);
        assertEquals(256, bar.get("width"));
        assertEquals(42, bar.get("height"));
        assertEquals("<b>Best \\<miners>", title.get("text"), "a < in the heading is escaped");
        assertEquals("stat:MINE_BLOCK", top.get("source"));
        assertEquals(244, top.get("width"));
        assertEquals(10, top.get("rows"));
    }

    @Test void givenATinyBoard_whenMakingARankingLayout_thenRowsStayAtTheirMinimumOfThree() {
        List<Map<String, Object>> elements = BoardFormats.rankingElements(128, 64, "Top", "kills");
        Map<String, Object> top = elements.get(2);
        assertEquals(3, top.get("rows"));
        assertEquals(9, top.get("size"));
        assertEquals(18, elements.get(0).get("height"));
    }
}

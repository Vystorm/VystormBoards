package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OutcomeTest {
    @Test void givenTheCreatedKey_whenAsking_thenTheBoardWasMade() {
        assertTrue(new Outcome("created", "name", "Lobby").created());
    }

    @Test void givenAProblemKey_whenAsking_thenNoBoardWasMade() {
        Outcome outcome = new Outcome("name-taken", "name", "Lobby");
        assertFalse(outcome.created());
        assertArrayEquals(new Object[]{"name", "Lobby"}, outcome.values());
    }
}

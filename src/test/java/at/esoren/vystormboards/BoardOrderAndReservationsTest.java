package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Folia port leftovers: the boards keep the boards.yml order (/boards list, completion) as on Paper before, and the
 * editor's reserved preview maps are never iterated while another thread changes them.
 */
class BoardOrderAndReservationsTest {
    @TempDir Path dir;

    @Test
    void givenBoardsLoadedInFileOrder_whenListed_thenTheFileOrderStays() throws Exception {
        var plugin = new BoardsPlugin(mock(org.bukkit.plugin.java.JavaPlugin.class));
        @SuppressWarnings("unchecked") var boards = (Map<String, BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        for (String name : List.of("zeta", "alpha", "mid")) boards.put(name, mock(BoardRuntime.class));
        assertEquals(List.of("zeta", "alpha", "mid"), new ArrayList<>(boards.keySet()));
    }

    @Test
    void givenAnIteration_whenABoardIsAddedMeanwhile_thenTheIterationFinishesOnItsSnapshot() {
        Map<String, String> boards = new CopyOnWriteMap<>();
        boards.put("a", "1"); boards.put("b", "2");
        Iterator<String> names = boards.keySet().iterator();
        assertEquals("a", names.next());
        boards.put("c", "3"); boards.remove("a");
        assertEquals("b", names.next());
        assertFalse(names.hasNext());
        assertEquals(List.of("b", "c"), new ArrayList<>(boards.keySet()));
        assertNull(boards.get(null));
    }

    @Test
    void givenReservations_whenCopied_thenTheCopyIsTakenUnderTheMapsLock() throws Exception {
        BoardsPlugin plugin = mock(BoardsPlugin.class);
        when(plugin.owner()).thenReturn(mock(org.bukkit.plugin.java.JavaPlugin.class));
        when(plugin.lang()).thenReturn(BoardEditorPanelTest.lang());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        Path file = dir.resolve("boards.yml");
        Files.writeString(file, "boards: {}\n");
        BoardEditor editor = new BoardEditor(plugin, TestCore.api(), file);
        @SuppressWarnings("unchecked") var ids = (Map<UUID, Integer>) BugFixRegressionTest.get(editor, "previewIds");
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ids.put(first, 1); ids.put(second, 2);

        // another thread holding the map's lock (as a writer would) keeps the copy waiting until it is done
        var holding = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        Thread writer = new Thread(() -> {
            synchronized (ids) {
                holding.countDown();
                try { release.await(); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
                ids.put(UUID.randomUUID(), 3);
            }
        });
        writer.start();
        holding.await();
        var copy = new java.util.concurrent.atomic.AtomicReference<Map<UUID, Integer>>();
        Thread reader = new Thread(() -> copy.set(editor.reservations()));
        reader.start();
        reader.join(300);
        assertNull(copy.get(), "the copy waits for the lock");
        release.countDown();
        reader.join(5000); writer.join(5000);
        assertEquals(3, copy.get().size());
        assertEquals(List.of(first, second), new ArrayList<>(copy.get().keySet()).subList(0, 2));
    }
}

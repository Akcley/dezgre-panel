package com.dezgre.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class ScrollEndTest {
    private static List<Integer> rows(int from, int to) {
        List<Integer> list = new ArrayList<>();
        for (int i = from; i < to; i++) list.add(i);
        return list;
    }

    @Test public void keepsGoingAcrossSlowBatches() {
        long now = 0;
        ScrollEnd end = new ScrollEnd(now);
        int loaded = 10;
        // Cinco tandas, cada una tarda 8 segundos en llegar.
        for (int batch = 0; batch < 5; batch++) {
            for (int waited = 0; waited < 8000; waited += 900) {
                now += 900;
                assertTrue(end.next(rows(loaded - 10, loaded), now) != ScrollEnd.Move.DONE);
            }
            loaded += 10;
            now += 900;
            assertEquals(ScrollEnd.Move.FORWARD, end.next(rows(loaded - 10, loaded), now));
        }
    }

    @Test public void finishesAfterPatienceAndNudgesMeanwhile() {
        ScrollEnd end = new ScrollEnd(0);
        assertEquals(ScrollEnd.Move.FORWARD, end.next(rows(0, 10), 100));
        int nudges = 0;
        long now = 100;
        ScrollEnd.Move move = ScrollEnd.Move.FORWARD;
        while (move != ScrollEnd.Move.DONE && now < 60000) {
            now += 900;
            move = end.next(rows(0, 10), now);
            if (move == ScrollEnd.Move.NUDGE) nudges++;
        }
        assertEquals(ScrollEnd.Move.DONE, move);
        assertTrue(now - 100 >= ScrollEnd.PATIENCE_MS);
        assertTrue(now - 100 < ScrollEnd.PATIENCE_MS + 2000);
        assertTrue(nudges >= 4);
    }

    @Test public void revisitingRowsAfterANudgeIsNotProgress() {
        ScrollEnd end = new ScrollEnd(0);
        end.next(rows(0, 30), 100);
        assertTrue(end.next(rows(20, 30), 5000) != ScrollEnd.Move.DONE);
        end.next(rows(10, 20), 6000);
        assertEquals(ScrollEnd.Move.DONE, end.next(rows(20, 30), 100 + ScrollEnd.PATIENCE_MS));
    }
}

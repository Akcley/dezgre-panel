package com.dezgre.mobile;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** Decide cuándo la lista de chats llegó de verdad al final. WhatsApp carga por tandas y entre una
 * y otra la lista se queda quieta unos segundos: solo se da por terminada cuando pasa un buen rato
 * sin aparecer ni una fila nueva. */
final class ScrollEnd {
    enum Move { FORWARD, NUDGE, DONE }

    /** Tiempo sin filas nuevas para darlo por terminado. */
    static final long PATIENCE_MS = 15000L;
    /** Desde aquí se considera que WhatsApp está cargando y se espera con calma. */
    static final long WAITING_MS = 1500L;

    private final Set<Integer> seen = new HashSet<>();
    private long progressAt;
    private int waitingTurns;

    ScrollEnd(long now) { progressAt = now; }

    /** Solo se guardan los códigos de cada texto, en memoria y mientras dura la bajada. */
    Move next(Collection<Integer> rows, long now) {
        if (seen.addAll(rows)) {
            progressAt = now;
            waitingTurns = 0;
        }
        if (now - progressAt >= PATIENCE_MS) return Move.DONE;
        // Cada tercer intento sin novedades sube un poco y vuelve a bajar para que pida más chats.
        if (waiting(now) && ++waitingTurns % 3 == 0) return Move.NUDGE;
        return Move.FORWARD;
    }

    boolean waiting(long now) { return now - progressAt >= WAITING_MS; }
}

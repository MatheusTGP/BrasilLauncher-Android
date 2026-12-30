package org.lwjgl.input;

import java.nio.Buffer;
import java.nio.ByteBuffer;

/**
 * Fila de eventos de teclado e mouse do LWJGLX (a camada que faz o Minecraft até o 1.12.2, feito para o LWJGL 2, rodar no
 * LWJGL 3). Substitui a do lwjgl-lwjglx.jar, porque este jar vem antes dele no classpath.
 *
 * <p>No LWJGL 2 a tecla e o caractere chegam no mesmo evento. O LWJGLX mandava dois: a tecla sem caractere e, depois, o
 * caractere com a tecla 0 (KEY_NONE). Só que 0 também é o código de um comando sem tecla: com "Soltar item" desativado,
 * todo caractere digitado no teclado físico contava como "soltar". Apertar 2 em cima de um item no inventário jogava
 * o item fora, e fechar o inventário com E também. Aqui os dois voltam a ser um evento só.</p>
 *
 * <p>Não chamar flip()/clear()/limit() direto no ByteBuffer: compilado no JDK 9+, isso não existe no Java 8 (daí os
 * casts para Buffer).</p>
 */
class EventQueue {
    private static final int QUEUE_SIZE = 200;

    /** Evento de teclado: tecla (int), estado (byte), caractere (int), instante (long), repetição (byte). */
    private static final int KEYBOARD_EVENT_SIZE = 18;
    private static final int STATE_OFFSET = 4;
    private static final int CHAR_OFFSET = 5;

    /** Em uma tela do jogo, quanto a tecla pode esperar pelo caractere dela (os dois são enviados em seguida). */
    private static final long CHAR_WAIT_NANOS = 8_000_000L;
    /** Jogando (cursor preso) a tecla não espera; o caractere que chegar até este tempo depois dela é descartado. */
    private static final long LATE_CHAR_NANOS = 20_000_000L;

    private final int event_size;
    private final ByteBuffer queue;

    /** Última tecla apertada, ainda fora da fila, à espera do caractere (null quando não é a fila do teclado). */
    private final ByteBuffer pendingPress;
    private boolean hasPendingPress;
    private long pendingSince;
    /** Uma tecla foi entregue sem caractere com o cursor preso, no instante {@link #pendingSince}. */
    private boolean ignoreLateChar;

    protected EventQueue(int event_size) {
        this.event_size = event_size;
        this.queue = ByteBuffer.allocate(QUEUE_SIZE * event_size);
        this.pendingPress = event_size == KEYBOARD_EVENT_SIZE ? ByteBuffer.allocate(event_size) : null;
    }

    protected synchronized void clearEvents() {
        ((Buffer) queue).clear();
        hasPendingPress = false;
        ignoreLateChar = false;
    }

    /** Copia para [dest] o máximo de eventos que couber. */
    public synchronized void copyEvents(ByteBuffer dest) {
        if (hasPendingPress) {
            if (isGrabbed()) {
                flushPendingPress();
                ignoreLateChar = true;
            } else if (now() - pendingSince > CHAR_WAIT_NANOS) {
                flushPendingPress();
            }
        }
        ((Buffer) queue).flip();
        int oldLimit = queue.limit();
        if (dest.remaining() < queue.remaining()) {
            // Só eventos inteiros: um evento cortado no meio embaralharia todos os seguintes
            int whole = dest.remaining() - dest.remaining() % event_size;
            ((Buffer) queue).limit(queue.position() + whole);
        }
        dest.put(queue);
        ((Buffer) queue).limit(oldLimit);
        queue.compact();
    }

    /** @return false se a fila estiver cheia */
    public synchronized boolean putEvent(ByteBuffer event) {
        if (event.remaining() != event_size)
            throw new IllegalArgumentException("Internal error: event size " + event_size + " does not equal the given event size " + event.remaining());
        return pendingPress == null ? enqueue(event) : putKeyboardEvent(event);
    }

    private boolean putKeyboardEvent(ByteBuffer event) {
        int start = event.position();
        int key = event.getInt(start);
        boolean pressed = event.get(start + STATE_OFFSET) != 0;
        int character = event.getInt(start + CHAR_OFFSET);

        if (key == 0 && character != 0) {
            // O LWJGLX marca a tecla 0 como apertada e nunca solta: um comando sem tecla parecia sempre apertado
            GLFWInputImplementation.singleton.key_down_buffer[0] = 0;
            if (hasPendingPress) {
                pendingPress.putInt(CHAR_OFFSET, character);
                return flushPendingPress();
            }
            if (ignoreLateChar) {
                ignoreLateChar = false;
                if (now() - pendingSince <= LATE_CHAR_NANOS) return true;
            }
            // Sem tecla junto: texto do teclado virtual do celular
            return enqueue(event);
        }

        flushPendingPress();
        ignoreLateChar = false;
        if (!pressed || key == 0 || character != 0) return enqueue(event);

        ((Buffer) pendingPress).clear();
        pendingPress.put(event);
        hasPendingPress = true;
        pendingSince = now();
        return true;
    }

    private boolean flushPendingPress() {
        if (!hasPendingPress) return true;
        hasPendingPress = false;
        ((Buffer) pendingPress).position(0);
        ((Buffer) pendingPress).limit(event_size);
        return enqueue(pendingPress);
    }

    private boolean enqueue(ByteBuffer event) {
        if (queue.remaining() < event.remaining()) return false;
        queue.put(event);
        return true;
    }

    private static boolean isGrabbed() {
        return GLFWInputImplementation.singleton.grab;
    }

    private static long now() {
        return System.nanoTime();
    }
}

package org.lwjgl.glfw;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cursores do GLFW no Android (portado do CursorRegistry do ZalithLauncher2).
 *
 * Quem desenha o cursor é o launcher, então cada cursor padrão do GLFW (seta, texto, mão, redimensionar...) vira um
 * identificador interno que guarda a forma; glfwSetCursor só repassa a forma ao launcher
 * (CallbackBridge.nativeSetCursorShape).
 */
final class GlfwCursorRegistry {
    static final int GLFW_ARROW_CURSOR = 0x00036001;

    private static final Map<Long, Integer> CURSOR_SHAPES = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> SHAPE_CURSORS = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(4L);

    private GlfwCursorRegistry() {
    }

    /** Cursor padrão (seta); usado também para cursores com imagem própria, que não são suportados. */
    static long getDefaultCursor() {
        return register(GLFW_ARROW_CURSOR);
    }

    static long register(int glfwShape) {
        Long existing = SHAPE_CURSORS.get(glfwShape);
        if (existing != null) return existing;
        synchronized (GlfwCursorRegistry.class) {
            existing = SHAPE_CURSORS.get(glfwShape);
            if (existing != null) return existing;
            long id = NEXT_ID.getAndIncrement();
            CURSOR_SHAPES.put(id, glfwShape);
            SHAPE_CURSORS.put(glfwShape, id);
            return id;
        }
    }

    /** Forma do cursor; cursor nulo (restaurar o padrão) ou desconhecido vira seta. */
    static int getShape(long cursor) {
        Integer shape = CURSOR_SHAPES.get(cursor);
        return shape != null ? shape : GLFW_ARROW_CURSOR;
    }
}

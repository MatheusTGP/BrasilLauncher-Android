package org.lwjgl.sdl;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cursores do SDL no Android (portado do SdlCursorRegistry do ZalithLauncher2).
 *
 * O Minecraft mais recente escolhe o formato do cursor (seta, mão, texto, redimensionar...) com
 * SDL_CreateSystemCursor/SDL_SetCursor. No Android quem desenha o cursor é o launcher, então cada cursor vira
 * um identificador interno que guarda o formato; SDL_SetCursor só repassa a forma (GLFW) ao launcher.
 *
 * Esses identificadores nunca vão para o código nativo do SDL: as funções de cursor do SDL no Android chamam o
 * Java do Android por JNI a partir da thread da JVM e derrubavam o jogo (SIGBUS em SDL_SetCursor).
 */
public final class SdlCursorRegistry {
    private static final Map<Long, Integer> HANDLE_MAP = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_HANDLE = new AtomicLong(0x5DC000000L);
    private static volatile long defaultCursor = 0;
    private static volatile long currentCursor = 0;

    private SdlCursorRegistry() {
        throw new UnsupportedOperationException();
    }

    public static final int GLFW_ARROW_CURSOR       = 0x00036001;
    public static final int GLFW_IBEAM_CURSOR       = 0x00036002;
    public static final int GLFW_CROSSHAIR_CURSOR   = 0x00036003;
    public static final int GLFW_HAND_CURSOR        = 0x00036004;
    public static final int GLFW_RESIZE_EW_CURSOR   = 0x00036005;
    public static final int GLFW_RESIZE_NS_CURSOR   = 0x00036006;
    public static final int GLFW_RESIZE_ALL_CURSOR  = 0x00036009;
    public static final int GLFW_NOT_ALLOWED_CURSOR = 0x0003600A;

    /** Cria um cursor interno com o formato {@code sdlSystemCursor} (SDL_SystemCursor; 0 = padrão). */
    public static long create(int sdlSystemCursor) {
        long handle = NEXT_HANDLE.addAndGet(16);
        HANDLE_MAP.put(handle, sdlSystemCursor);
        return handle;
    }

    public static void destroy(long handle) {
        HANDLE_MAP.remove(handle);
        if (currentCursor == handle) currentCursor = 0;
    }

    /** Cursor padrão do SDL (seta), criado uma vez. */
    public static long getDefault() {
        if (defaultCursor == 0) {
            synchronized (SdlCursorRegistry.class) {
                if (defaultCursor == 0) defaultCursor = create(0);
            }
        }
        return defaultCursor;
    }

    public static long getCurrent() {
        long cursor = currentCursor;
        return cursor != 0 ? cursor : getDefault();
    }

    /** Marca {@code handle} como o cursor atual e devolve a forma GLFW dele (seta se for desconhecido). */
    public static int select(long handle) {
        currentCursor = handle;
        Integer sdlShape = HANDLE_MAP.get(handle);
        return toGlfwShape(sdlShape == null ? 0 : sdlShape);
    }

    public static int toGlfwShape(int sdlSystemCursor) {
        switch (sdlSystemCursor) {
            case 1: return GLFW_IBEAM_CURSOR;        // SDL_SYSTEM_CURSOR_TEXT
            case 3: return GLFW_CROSSHAIR_CURSOR;    // SDL_SYSTEM_CURSOR_CROSSHAIR
            case 11: return GLFW_HAND_CURSOR;        // SDL_SYSTEM_CURSOR_POINTER
            case 7: return GLFW_RESIZE_EW_CURSOR;    // SDL_SYSTEM_CURSOR_EW_RESIZE
            case 8: return GLFW_RESIZE_NS_CURSOR;    // SDL_SYSTEM_CURSOR_NS_RESIZE
            case 9: return GLFW_RESIZE_ALL_CURSOR;   // SDL_SYSTEM_CURSOR_MOVE
            case 10: return GLFW_NOT_ALLOWED_CURSOR; // SDL_SYSTEM_CURSOR_NOT_ALLOWED
            default: return GLFW_ARROW_CURSOR;       // padrão, espera, progresso, redimensionar nas diagonais...
        }
    }
}

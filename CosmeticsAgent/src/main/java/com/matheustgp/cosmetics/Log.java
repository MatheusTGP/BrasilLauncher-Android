package com.matheustgp.cosmetics;

/** Log simples no stdout do jogo (aparece no latestlog.txt do launcher). */
final class Log {
    private Log() {
    }

    static void info(String msg) {
        System.out.println("[BrasilCosmetics] " + msg);
    }

    static void error(String msg, Throwable t) {
        System.out.println("[BrasilCosmetics] ERRO: " + msg + ": " + t);
        t.printStackTrace(System.out);
    }
}

package com.matheustgp.cosmetics;

import java.util.function.Consumer;

/**
 * Objeto chamado pelo código inserido no LivingEntityRenderer (via System.getProperties()).
 * Escolhe o desenho da versão na primeira chamada; se der erro 3 vezes, desliga e deixa o jogo em paz.
 */
final class Hook implements Consumer<Object[]> {
    interface Renderer {
        void render(Object[] args) throws Throwable;
    }

    private final GameVersion version;
    private final Cosmetics cosmetics;
    private volatile Names names;
    private Renderer impl;
    private boolean disabled;
    private int errors;

    Hook(GameVersion version, Cosmetics cosmetics) {
        this.version = version;
        this.cosmetics = cosmetics;
    }

    void setNames(Names names) {
        this.names = names;
    }

    @Override
    public void accept(Object[] args) {
        if (disabled) return;
        try {
            if (impl == null) {
                Names n = names != null ? names : version.namespaces.get(0);
                ClassLoader loader = args[0].getClass().getClassLoader();
                Ref ref = new Ref(n, loader);
                impl = version.kind == GameVersion.Kind.SUBMIT ? new RenderSubmit(ref, cosmetics)
                        : new RenderBuffered(ref, cosmetics, version.kind == GameVersion.Kind.STATE);
                Log.info("desenho iniciado (" + n + ")");
            }
            impl.render(args);
        } catch (Throwable t) {
            errors++;
            if (errors == 1) Log.error("falha ao desenhar", t);
            if (errors >= 3 || impl == null) {
                disabled = true;
                Log.info("cosméticos desligados nesta partida");
            }
        }
    }
}

package com.matheustgp.cosmetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Versões suportadas (1.17 até 26.x) e onde injetar em cada uma.
 *
 * <p>Até a 1.21.11 o jogo é ofuscado: o nome das classes e métodos muda conforme quem carrega o jogo
 * (vanilla/OptiFine = ofuscado, Fabric/Quilt = intermediary, Forge/NeoForge até 1.20.4 = classes com nome real e
 * membros SRG, Forge/NeoForge da 1.20.5 em diante = nomes reais). O agente traz uma tabela por versão
 * (/nomes/&lt;versão&gt;.map) e descobre qual namespace está em uso pelo nome da classe LivingEntityRenderer que
 * aparece. A 26.x vem sem ofuscação: os nomes são os reais em qualquer loader.
 *
 * <p>Três formas de desenhar a entidade:
 * <ul>
 *   <li>{@link Kind#CLASSIC} 1.17 a 1.21.1: render(LivingEntity, float, float, PoseStack, MultiBufferSource, int);</li>
 *   <li>{@link Kind#STATE} 1.21.2 a 1.21.8: render(LivingEntityRenderState, PoseStack, MultiBufferSource, int);</li>
 *   <li>{@link Kind#SUBMIT} 1.21.9 em diante: submit(LivingEntityRenderState, PoseStack, SubmitNodeCollector, câmera).</li>
 * </ul>
 */
final class GameVersion {
    enum Kind { CLASSIC, STATE, SUBMIT }

    final String id;
    final Kind kind;
    final List<Names> namespaces;

    private GameVersion(String id, Kind kind, List<Names> namespaces) {
        this.id = id;
        this.kind = kind;
        this.namespaces = namespaces;
    }

    static GameVersion of(String mc) throws Exception {
        if (mc.matches("2[6-9]\\..*|[3-9][0-9]\\..*")) {
            return new GameVersion(mc, Kind.SUBMIT, Collections.singletonList(Names.identity("mojang")));
        }
        int[] v = parse(mc);
        if (v == null || v[0] != 1 || v[1] < 17) return null;
        List<Names> list = Names.loadTable(mc);
        if (list == null) return null;
        // Forge/NeoForge da 1.20.5 em diante rodam com os nomes reais
        if (compare(v, new int[]{1, 20, 5}) >= 0) list.add(Names.identity("mojang"));
        Kind kind = compare(v, new int[]{1, 21, 2}) < 0 ? Kind.CLASSIC
                : compare(v, new int[]{1, 21, 9}) < 0 ? Kind.STATE : Kind.SUBMIT;
        return new GameVersion(mc, kind, list);
    }

    static int[] parse(String mc) {
        if (!mc.matches("\\d+\\.\\d+(\\.\\d+)?")) return null;
        String[] p = mc.split("\\.");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), p.length > 2 ? Integer.parseInt(p[2]) : 0};
    }

    static int compare(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        return 0;
    }

    // ------------------------------------------------------------------ alvo da injeção
    static final String LIVING_RENDERER = "net/minecraft/client/renderer/entity/LivingEntityRenderer";
    static final String POSE_STACK = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String PS = "Lcom/mojang/blaze3d/vertex/PoseStack;";
    private static final String LIVING_STATE = "Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;";

    /** Método a alterar dentro de LivingEntityRenderer, já com os nomes do namespace. */
    static final class Target {
        final Names names;
        final String owner, method, descPrefix, popOwner, popName;

        Target(Names names, String owner, String method, String descPrefix, String popOwner, String popName) {
            this.names = names;
            this.owner = owner;
            this.method = method;
            this.descPrefix = descPrefix;
            this.popOwner = popOwner;
            this.popName = popName;
        }
    }

    /**
     * Começo do descritor (nomes reais) que identifica o método certo; o resto pode mudar (ex.: o pacote da
     * CameraRenderState). Também separa o método verdadeiro da ponte genérica (render(Entity...)).
     */
    String descPrefix() {
        switch (kind) {
            case CLASSIC: return "(Lnet/minecraft/world/entity/LivingEntity;FF" + PS + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
            case STATE: return "(" + LIVING_STATE + PS + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
            default: return "(" + LIVING_STATE + PS + "Lnet/minecraft/client/renderer/SubmitNodeCollector;";
        }
    }

    /** Nome real do método e descritor completo, para achar o nome ofuscado na tabela. */
    private String[] method() {
        switch (kind) {
            case CLASSIC: return new String[]{"render", descPrefix()};
            case STATE: return new String[]{"render", descPrefix()};
            default: return new String[]{"submit", descPrefix() + "Lnet/minecraft/client/renderer/state/CameraRenderState;)V"};
        }
    }

    /**
     * Argumentos passados ao Hook, em ordem: "A n" = objeto do slot n, "I n" = int do slot n (vira Integer).
     * CLASSIC: {this, entidade, PoseStack, MultiBufferSource, luz}; STATE: {this, estado, PoseStack, buffers, luz};
     * SUBMIT: {this, estado, PoseStack, SubmitNodeCollector}.
     */
    String[] hookArgs() {
        switch (kind) {
            case CLASSIC: return new String[]{"A0", "A1", "A4", "A5", "I6"};
            case STATE: return new String[]{"A0", "A1", "A2", "A3", "I4"};
            default: return new String[]{"A0", "A1", "A2", "A3"};
        }
    }

    List<Target> targets() {
        List<Target> out = new ArrayList<>();
        String[] m = method();
        for (Names n : namespaces) {
            out.add(new Target(n, n.cls(LIVING_RENDERER), n.method(LIVING_RENDERER, m[0], m[1]), n.desc(descPrefix()),
                    n.cls(POSE_STACK), n.method(POSE_STACK, "popPose", "()V")));
        }
        return out;
    }
}

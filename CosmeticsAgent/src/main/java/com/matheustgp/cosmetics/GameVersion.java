package com.matheustgp.cosmetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Versões suportadas e onde injetar em cada uma.
 *
 * <p>1.20.1 é ofuscada: o nome das classes e métodos muda conforme quem carrega o jogo (vanilla/OptiFine =
 * ofuscado, Forge/NeoForge = classes com nome real e membros SRG, Fabric/Quilt = intermediary). O agente
 * conhece as três tabelas e descobre qual está em uso pelo nome da classe LivingEntityRenderer que aparece.
 * <p>26.x vem sem ofuscação: os nomes são os reais em qualquer loader.
 */
final class GameVersion {
    enum Kind { V1_20_1, V26 }

    final Kind kind;
    final List<Names> namespaces;

    private GameVersion(Kind kind, List<Names> namespaces) {
        this.kind = kind;
        this.namespaces = namespaces;
    }

    static GameVersion of(String mc) throws Exception {
        if ("1.20.1".equals(mc)) {
            List<Names> list = new ArrayList<>();
            list.add(Names.load("1.20.1-obf"));
            list.add(Names.load("1.20.1-srg"));
            list.add(Names.load("1.20.1-intermediary"));
            return new GameVersion(Kind.V1_20_1, list);
        }
        if (mc.startsWith("26.")) {
            return new GameVersion(Kind.V26, Collections.singletonList(Names.identity("26")));
        }
        return null;
    }

    // ------------------------------------------------------------------ alvo da injeção
    static final String LIVING_RENDERER = "net/minecraft/client/renderer/entity/LivingEntityRenderer";
    static final String POSE_STACK = "com/mojang/blaze3d/vertex/PoseStack";
    static final String RENDER_1_20_1 = "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    static final String SUBMIT_26 = "(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    /** Método a alterar dentro de LivingEntityRenderer, já com os nomes do namespace. */
    static final class Target {
        final Names names;
        final String owner, method, desc, popOwner, popName;

        Target(Names names, String owner, String method, String desc, String popOwner, String popName) {
            this.names = names;
            this.owner = owner;
            this.method = method;
            this.desc = desc;
            this.popOwner = popOwner;
            this.popName = popName;
        }
    }

    List<Target> targets() {
        List<Target> out = new ArrayList<>();
        for (Names n : namespaces) {
            String popName = n.method(POSE_STACK, "popPose", "()V");
            if (kind == Kind.V1_20_1) {
                out.add(new Target(n, n.cls(LIVING_RENDERER), n.method(LIVING_RENDERER, "render", RENDER_1_20_1),
                        n.desc(RENDER_1_20_1), n.cls(POSE_STACK), popName));
            } else {
                out.add(new Target(n, LIVING_RENDERER, "submit", SUBMIT_26, POSE_STACK, popName));
            }
        }
        return out;
    }
}

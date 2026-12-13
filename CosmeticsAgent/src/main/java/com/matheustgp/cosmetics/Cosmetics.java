package com.matheustgp.cosmetics;

/**
 * Cosméticos escolhidos e onde/como ficam no jogador. Igual para todas as versões.
 *
 * <p>Espaço do modelo do jogador (o mesmo das camadas do jogo): unidade = bloco, Y para baixo, frente = -Z,
 * esquerda do personagem = +X; y = 0 é o pescoço e a cabeça vai de y -0.5 a 0. O Blockbench tem Y para cima
 * e direita = +X, então a conversão é girar 180° em Z: (x, y, z) px -> (-x, -y, z) / 16.
 */
final class Cosmetics {
    final BBModel hat;
    final BBModel pet;
    private final long start = System.nanoTime();

    Cosmetics(BBModel hat, BBModel pet) {
        this.hat = hat;
        this.pet = pet;
    }

    boolean isEmpty() {
        return hat == null && pet == null;
    }

    float seconds() {
        return (System.nanoTime() - start) / 1e9f;
    }

    /** Chapéu: já no espaço da cabeça (depois de head.translateAndRotate); origem do modelo = topo da cabeça. */
    Mat4 hatBase() {
        return new Mat4().translate(0, -0.5f, 0).scale(-1 / 16f, -1 / 16f, 1 / 16f);
    }

    /** Pet: no espaço do corpo, flutuando à direita da cabeça, um pouco atrás, subindo e descendo devagar. */
    Mat4 petBase(float t) {
        float scale = 0.85f;
        float bob = (float) Math.sin(t * 2.2) * 0.06f;
        float sway = (float) Math.sin(t * 0.7) * 12f;
        return new Mat4().translate(-0.72f, -0.45f + bob, 0.1f).rotateY(sway)
                .scale(-scale / 16f, -scale / 16f, scale / 16f);
    }

    /** Animação do pet pelos nomes dos grupos do modelo. */
    BBModel.Animator petAnimator(final float t) {
        return (name, rot, off) -> {
            switch (name) {
                case "asa_direita": rot[2] = 30 + 40 * (float) Math.sin(t * 14); break;
                case "asa_esquerda": rot[2] = -(30 + 40 * (float) Math.sin(t * 14)); break;
                case "cauda": rot[0] = 6 * (float) Math.sin(t * 3); break;
                case "cabeca":
                    rot[1] = 20 * (float) Math.sin(t * 0.9);
                    rot[2] = 8 * (float) Math.sin(t * 0.6);
                    break;
                default: break;
            }
        };
    }

    @Override
    public String toString() {
        return "chapéu=" + hat + ", pet=" + pet;
    }
}

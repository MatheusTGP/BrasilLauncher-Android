package com.matheustgp.cosmetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Cosméticos escolhidos e onde/como ficam no jogador. Igual para todas as versões.
 *
 * <p>Espaço do modelo do jogador (o mesmo das camadas do jogo): unidade = bloco, Y para baixo, frente = -Z,
 * esquerda do personagem = +X. O Blockbench tem Y para cima e direita = +X, então a conversão é girar 180° em Z:
 * (x, y, z) px -> (-x, -y, z) / 16.
 *
 * <p>Cada espaço prende o modelo numa parte do corpo; a origem do .bbmodel fica em:
 * <ul>
 *   <li>chapéu e rosto: no topo da cabeça, no centro (olhos em y ≈ -4.5, rosto em z = -4);</li>
 *   <li>costas: no pescoço, no centro do corpo (corpo vai de y 0 a -12, costas em z = +2);</li>
 *   <li>pulso: no ombro, no centro do braço direito (pulso em y ≈ -9; braço de 4 px, ou 3 no modelo fino);</li>
 *   <li>pet: flutua ao lado da cabeça, no espaço do corpo inteiro.</li>
 * </ul>
 */
final class Cosmetics {
    enum Part { HEAD, BODY, RIGHT_ARM }

    /** Espaços, na ordem do arquivo de configuração que o launcher escreve. */
    enum Slot {
        HAT("chapeu", Part.HEAD), FACE("rosto", Part.HEAD), BACK("costas", Part.BODY),
        WRIST("pulso", Part.RIGHT_ARM), PET("pet", null);

        final String key;
        final Part part;

        Slot(String key, Part part) {
            this.key = key;
            this.part = part;
        }
    }

    /** Um modelo preso a uma parte do corpo. */
    static final class Worn {
        final Slot slot;
        final BBModel model;

        Worn(Slot slot, BBModel model) {
            this.slot = slot;
            this.model = model;
        }
    }

    final List<Worn> worn;
    final BBModel pet;
    private final long start = System.nanoTime();

    Cosmetics(List<Worn> worn, BBModel pet) {
        this.worn = Collections.unmodifiableList(new ArrayList<>(worn));
        this.pet = pet;
    }

    boolean isEmpty() {
        return worn.isEmpty() && pet == null;
    }

    boolean wears(Part part) {
        for (Worn w : worn) if (w.slot.part == part) return true;
        return false;
    }

    float seconds() {
        return (System.nanoTime() - start) / 1e9f;
    }

    /**
     * Base de um item preso a uma parte, já no espaço dela (depois de part.translateAndRotate). No braço fino o
     * centro do braço fica meio pixel mais para dentro e a largura é 3 em vez de 4.
     */
    Mat4 base(Part part, boolean slim) {
        switch (part) {
            case HEAD: return new Mat4().translate(0, -0.5f, 0).scale(-1 / 16f, -1 / 16f, 1 / 16f);
            case RIGHT_ARM:
                return slim ? new Mat4().translate(-0.5f / 16f, 0, 0).scale(-0.75f / 16f, -1 / 16f, 1 / 16f)
                        : new Mat4().translate(-1 / 16f, 0, 0).scale(-1 / 16f, -1 / 16f, 1 / 16f);
            default: return new Mat4().scale(-1 / 16f, -1 / 16f, 1 / 16f);
        }
    }

    /** Animação dos itens presos, pelos nomes dos grupos (asas das costas batem devagar). */
    BBModel.Animator animator(Slot slot, final float t) {
        if (slot != Slot.BACK) return null;
        return (name, rot, off) -> {
            float a = 12 + 10 * (float) Math.sin(t * 2.4);
            if (name.equals("asa_direita")) rot[1] = -a;
            else if (name.equals("asa_esquerda")) rot[1] = a;
        };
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
                case "ferrao": rot[0] = 8 * (float) Math.sin(t * 4); break;
                default: break;
            }
        };
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Worn w : worn) sb.append(w.slot.key).append('=').append(w.model).append(", ");
        return sb.append("pet=").append(pet).toString();
    }
}

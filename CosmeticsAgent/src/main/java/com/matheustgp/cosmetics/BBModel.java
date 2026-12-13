package com.matheustgp.cosmetics;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Modelo do Blockbench (.bbmodel, formato "Generic Model") já pronto para desenhar.
 *
 * <p>Suporta cubos com UV por face (e rotação da UV em 90°), rotação do cubo em torno da origem e grupos
 * (ossos) aninhados com origem e rotação, que o {@link Animator} pode girar/mover por nome.
 * Convenção: pixels, Y para cima, frente = face north (-Z), direita do personagem = +X.
 */
final class BBModel {
    final String name;
    final byte[] texturePng;
    final String textureBase64;
    private final List<Bone> bones = new ArrayList<>();
    private final List<Quad> quads = new ArrayList<>();

    interface Sink {
        void vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz);
    }

    interface Animator {
        /** Preenche rotação extra (graus) e deslocamento extra (pixels) do osso; já vêm zerados. */
        void bone(String name, float[] rot, float[] offset);
    }

    private static final class Bone {
        final String name;
        final float[] origin, rot;
        final int parent;

        Bone(String name, float[] origin, float[] rot, int parent) {
            this.name = name;
            this.origin = origin;
            this.rot = rot;
            this.parent = parent;
        }
    }

    private static final class Quad {
        final int bone;
        final float[][] pos = new float[4][3];
        final float[][] uv = new float[4][2];
        final float[] normal = new float[3];

        Quad(int bone) {
            this.bone = bone;
        }
    }

    @SuppressWarnings("unchecked")
    BBModel(String name, String json) {
        this.name = name;
        Map<String, Object> root = (Map<String, Object>) Json.parse(json);
        float texW = 16, texH = 16;
        Map<String, Object> res = (Map<String, Object>) root.get("resolution");
        if (res != null) {
            texW = num(res.get("width"), 16);
            texH = num(res.get("height"), 16);
        }
        List<Object> textures = (List<Object>) root.get("textures");
        if (textures == null || textures.isEmpty()) throw new IllegalArgumentException(name + ": sem textura");
        Map<String, Object> tex = (Map<String, Object>) textures.get(0);
        if (tex.get("uv_width") != null) {
            texW = num(tex.get("uv_width"), texW);
            texH = num(tex.get("uv_height"), texH);
        }
        String source = (String) tex.get("source");
        if (source == null || !source.contains(",")) throw new IllegalArgumentException(name + ": textura não embutida");
        textureBase64 = source.substring(source.indexOf(',') + 1);
        texturePng = Base64.getDecoder().decode(textureBase64);

        Map<String, Map<String, Object>> elements = new HashMap<>();
        for (Object o : (List<Object>) root.get("elements")) {
            Map<String, Object> el = (Map<String, Object>) o;
            elements.put((String) el.get("uuid"), el);
        }
        List<Object> outliner = (List<Object>) root.get("outliner");
        if (outliner == null) {
            for (Map<String, Object> el : elements.values()) addElement(el, -1, texW, texH);
        } else {
            walk(outliner, -1, elements, texW, texH);
        }
    }

    @SuppressWarnings("unchecked")
    private void walk(List<Object> children, int parent, Map<String, Map<String, Object>> elements, float tw, float th) {
        for (Object c : children) {
            if (c instanceof String) {
                Map<String, Object> el = elements.get(c);
                if (el != null) addElement(el, parent, tw, th);
            } else if (c instanceof Map) {
                Map<String, Object> g = (Map<String, Object>) c;
                if (Boolean.FALSE.equals(g.get("visibility"))) continue;
                bones.add(new Bone((String) g.get("name"), vec(g.get("origin")), vec(g.get("rotation")), parent));
                List<Object> ch = (List<Object>) g.get("children");
                if (ch != null) walk(ch, bones.size() - 1, elements, tw, th);
            }
        }
    }

    private static final String[] FACES = {"north", "east", "south", "west", "up", "down"};

    @SuppressWarnings("unchecked")
    private void addElement(Map<String, Object> el, int bone, float tw, float th) {
        if (Boolean.FALSE.equals(el.get("visibility"))) return;
        float[] from = vec(el.get("from")), to = vec(el.get("to"));
        float inflate = num(el.get("inflate"), 0);
        for (int i = 0; i < 3; i++) {
            from[i] -= inflate;
            to[i] += inflate;
        }
        float[] origin = vec(el.get("origin"));
        float[] rot = vec(el.get("rotation"));
        Mat4 m = new Mat4().translate(origin[0], origin[1], origin[2]).rotateEuler(rot[0], rot[1], rot[2])
                .translate(-origin[0], -origin[1], -origin[2]);
        Map<String, Object> faces = (Map<String, Object>) el.get("faces");
        if (faces == null) return;
        for (String f : FACES) {
            Map<String, Object> fd = (Map<String, Object>) faces.get(f);
            if (fd == null || fd.get("texture") == null) continue;
            List<Object> uvl = (List<Object>) fd.get("uv");
            if (uvl == null || uvl.size() < 4) continue;
            float u1 = num(uvl.get(0), 0) / tw, v1 = num(uvl.get(1), 0) / th;
            float u2 = num(uvl.get(2), 0) / tw, v2 = num(uvl.get(3), 0) / th;
            float[][] c = corners(from, to, f);
            float[][] uv = {{u1, v1}, {u2, v1}, {u2, v2}, {u1, v2}};
            int turns = ((int) num(fd.get("rotation"), 0) / 90) & 3;
            Quad q = new Quad(bone);
            for (int k = 0; k < 4; k++) {
                m.point(c[k][0], c[k][1], c[k][2], q.pos[k]);
                float[] t = uv[(k + 4 - turns) & 3];
                q.uv[k][0] = t[0];
                q.uv[k][1] = t[1];
            }
            float[] n = normalOf(f);
            m.dir(n[0], n[1], n[2], q.normal);
            quads.add(q);
        }
    }

    /** Cantos olhando a face de fora: cima-esquerda, cima-direita, baixo-direita, baixo-esquerda. */
    private static float[][] corners(float[] a, float[] b, String face) {
        float x1 = a[0], y1 = a[1], z1 = a[2], x2 = b[0], y2 = b[1], z2 = b[2];
        switch (face) {
            case "north": return new float[][]{{x2, y2, z1}, {x1, y2, z1}, {x1, y1, z1}, {x2, y1, z1}};
            case "south": return new float[][]{{x1, y2, z2}, {x2, y2, z2}, {x2, y1, z2}, {x1, y1, z2}};
            case "east": return new float[][]{{x2, y2, z2}, {x2, y2, z1}, {x2, y1, z1}, {x2, y1, z2}};
            case "west": return new float[][]{{x1, y2, z1}, {x1, y2, z2}, {x1, y1, z2}, {x1, y1, z1}};
            case "up": return new float[][]{{x1, y2, z1}, {x2, y2, z1}, {x2, y2, z2}, {x1, y2, z2}};
            default: return new float[][]{{x1, y1, z2}, {x2, y1, z2}, {x2, y1, z1}, {x1, y1, z1}};
        }
    }

    private static float[] normalOf(String face) {
        switch (face) {
            case "north": return new float[]{0, 0, -1};
            case "south": return new float[]{0, 0, 1};
            case "east": return new float[]{1, 0, 0};
            case "west": return new float[]{-1, 0, 0};
            case "up": return new float[]{0, 1, 0};
            default: return new float[]{0, -1, 0};
        }
    }

    /**
     * Emite os quads. {@code base} leva do espaço do Blockbench (pixels) ao espaço onde o jogo vai aplicar a sua
     * matriz (posição já em blocos).
     */
    void emit(Mat4 base, Animator anim, Sink sink) {
        Mat4[] world = new Mat4[bones.size()];
        float[] rot = new float[3], off = new float[3];
        for (int i = 0; i < bones.size(); i++) {
            Bone b = bones.get(i);
            rot[0] = rot[1] = rot[2] = 0;
            off[0] = off[1] = off[2] = 0;
            if (anim != null) anim.bone(b.name, rot, off);
            Mat4 local = new Mat4().translate(b.origin[0] + off[0], b.origin[1] + off[1], b.origin[2] + off[2])
                    .rotateEuler(b.rot[0] + rot[0], b.rot[1] + rot[1], b.rot[2] + rot[2])
                    .translate(-b.origin[0], -b.origin[1], -b.origin[2]);
            world[i] = new Mat4().set(b.parent >= 0 ? world[b.parent] : base).mul(local);
        }
        float[] p = new float[3], n = new float[3];
        for (Quad q : quads) {
            Mat4 m = q.bone >= 0 ? world[q.bone] : base;
            m.dir(q.normal[0], q.normal[1], q.normal[2], n);
            for (int k = 0; k < 4; k++) {
                m.point(q.pos[k][0], q.pos[k][1], q.pos[k][2], p);
                sink.vertex(p[0], p[1], p[2], q.uv[k][0], q.uv[k][1], n[0], n[1], n[2]);
            }
        }
    }

    private static float num(Object o, float def) {
        return o instanceof Number ? ((Number) o).floatValue() : def;
    }

    @SuppressWarnings("unchecked")
    private static float[] vec(Object o) {
        float[] v = new float[3];
        if (o instanceof List) {
            List<Object> l = (List<Object>) o;
            for (int i = 0; i < 3 && i < l.size(); i++) v[i] = num(l.get(i), 0);
        }
        return v;
    }

    @Override
    public String toString() {
        return name;
    }
}

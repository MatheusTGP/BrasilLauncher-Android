import java.io.PrintWriter;
import java.lang.reflect.Field;

/**
 * Exporta, para cada id de bloco do 1.0, as propriedades que o mundo consulta (opacidade de luz, luz emitida, material) lendo as
 * tabelas ESTÁTICAS do jogo original (yy.o, yy.q, yy.m, ...) e o material (yy.bZ). Gera o código Rust de
 * mcr-v1_0/src/block_data.rs; são só fatos numéricos por id, sem texto nem código do jogo.
 *
 * Material (classe p): a() = líquido, b() = não bloqueia (substituível?), c() = bloqueia luz, d() = ... (nomes originais mantidos).
 */
public class BlockDataOracle {
    static boolean call(Object o, String name) throws Exception {
        java.lang.reflect.Method m = o.getClass().getMethod(name);
        m.setAccessible(true);
        return (Boolean) m.invoke(o);
    }

    public static void main(String[] args) throws Exception {
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/BlockDataOracle.java a partir das tabelas do jogo original. Não edite à mão.");
        out.println("//! Propriedades por id de bloco do 1.0: opacidade de luz, luz emitida, e flags do material.");
        out.println("//! `MATERIAL_*` seguem os métodos de `p` (Material) do original: a = líquido, b = sólido, c = bloqueia movimento, d = bloqueia luz, g = inflamável.");
        out.println();
        ry world = TerrainOracle.world(0);
        String[] collision = new String[256];
        float[] slip = new float[256];
        double[][] bounds = new double[256][6];
        float[] hardness = new float[256];
        int[] renderType = new int[256];
        boolean[] pickable = new boolean[256], handHarvest = new boolean[256];
        int[] opacity = new int[256];
        int[] emit = new int[256];
        boolean[] exists = new boolean[256];
        boolean[] opaqueCube = new boolean[256];
        boolean[] translucent = new boolean[256];
        boolean[] ma = new boolean[256], mb = new boolean[256], mc = new boolean[256], md = new boolean[256], mg = new boolean[256];
        int[] material = new int[256];
        boolean[] special = new boolean[256]; // yy.s: usa a luz dos vizinhos
        boolean[] blockB = new boolean[256], matI = new boolean[256], matJ = new boolean[256];
        for (int i = 0; i < 256; i++) {
            yy b = yy.k[i];
            if (b == null) {
                if (i == 0) { // ar: material do ar
                    matI[0] = p.a.i(); matJ[0] = p.a.j(); ma[0] = p.a.a(); mb[0] = p.a.b(); mc[0] = p.a.c(); md[0] = p.a.d(); mg[0] = p.a.g(); material[0] = 0;
                }
                continue;
            }
            exists[i] = true;
            opacity[i] = yy.o[i];
            emit[i] = yy.q[i];
            opaqueCube[i] = yy.m[i];
            translucent[i] = yy.p[i];
            special[i] = yy.s[i];
            p mat = b.bZ;
            ma[i] = mat.a();
            mb[i] = mat.b();
            mc[i] = mat.c();
            md[i] = mat.d();
            mg[i] = mat.g();
            material[i] = materialIndex(mat);
            blockB[i] = b.b();
            slip[i] = b.ca;
            bounds[i] = new double[]{b.bR, b.bS, b.bT, b.bU, b.bV, b.bW};
            hardness[i] = b.n();
            renderType[i] = b.c();
            pickable[i] = b.a(0, false);
            handHarvest[i] = b.bZ.k();
            try {
                c box = b.b(world, 0, 64, 0);
                collision[i] = box == null ? "None" : "Some([" + box.a + ", " + (box.b - 64) + ", " + box.c + ", " + box.d + ", " + (box.e - 64) + ", " + box.f + "])";
            } catch (Throwable t) {
                collision[i] = "Some([0.0, 0.0, 0.0, 1.0, 1.0, 1.0])"; // depende do mundo: cubo cheio por padrão
            }
            matI[i] = mat.i();
            matJ[i] = mat.j();
        }
        emitInts(out, "LIGHT_OPACITY", opacity);
        emitInts(out, "LIGHT_EMISSION", emit);
        emitBools(out, "EXISTS", exists);
        emitBools(out, "OPAQUE_CUBE", opaqueCube);
        emitBools(out, "TRANSLUCENT", translucent);
        emitBools(out, "USES_NEIGHBOR_LIGHT", special);
        emitBools(out, "MATERIAL_A_LIQUID", ma);
        emitBools(out, "MATERIAL_B_SOLID", mb);
        emitBools(out, "MATERIAL_C", mc);
        emitBools(out, "MATERIAL_D", md);
        emitBools(out, "MATERIAL_G", mg);
        emitInts(out, "MATERIAL_ID", material);
        StringBuilder cb = new StringBuilder("/// Caixa de colisão de cada bloco relativa à célula `[minx, miny, minz, maxx, maxy, maxz]` (`yy.b(ry, x, y, z)`); None = sem colisão.\npub const COLLISION: [Option<[f64; 6]>; 256] = [");
        for (int i = 0; i < 256; i++) cb.append(i == 0 ? "" : ", ").append(collision[i] == null ? "None" : collision[i]);
        out.println(cb.append("];"));
        StringBuilder sb2 = new StringBuilder("/// Atrito do bloco (`yy.ca`), usado pela física do chão.\npub const SLIPPERINESS: [f32; 256] = [");
        for (int i = 0; i < 256; i++) sb2.append(i == 0 ? "" : ", ").append(slip[i]).append("f32");
        out.println(sb2.append("];"));
        emitBools(out, "BLOCK_B", blockB);
        emitBools(out, "PICKABLE", pickable);
        emitInts(out, "RENDER_TYPE", renderType);
        emitBools(out, "HAND_HARVEST", handHarvest);
        StringBuilder bb = new StringBuilder("/// Caixa de seleção (`bR..bW`) de cada bloco, relativa à célula.\npub const BOUNDS: [[f64; 6]; 256] = [");
        for (int i = 0; i < 256; i++) bb.append(i == 0 ? "" : ", ").append(java.util.Arrays.toString(bounds[i]));
        out.println(bb.append("];"));
        StringBuilder hh = new StringBuilder("/// Dureza (`yy.n()`); negativa = indestrutível.\npub const HARDNESS: [f32; 256] = [");
        for (int i = 0; i < 256; i++) hh.append(i == 0 ? "" : ", ").append(hardness[i]).append("f32");
        out.println(hh.append("];"));
        emitBools(out, "MATERIAL_I_REPLACEABLE", matI);
        emitBools(out, "MATERIAL_J", matJ);
        // Caixas que dependem do metadado (vinhas, degraus, tochas, escadas, camadas de neve...): coloca o bloco com cada metadado
        // num mundo de verdade, isolado, e lê a caixa depois de `yy.b(kq, x, y, z)`.
        nh sh = (nh) java.lang.reflect.Proxy.newProxyInstance(BlockDataOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (pp, m, aa) -> { Class<?> r = m.getReturnType(); return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null; });
        ry real = new ry(sh, "bounds", new yw(1L, 0, false, false), (k) null);
        for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++) real.c(cx, cz);
        StringBuilder meta = new StringBuilder("/// Caixa de seleção por metadado, só dos blocos em que ela muda (`yy.b(kq, x, y, z)` com o bloco isolado).\npub const BOUNDS_BY_META: &[(u8, [[f64; 6]; 16])] = &[");
        boolean first = true;
        for (int i = 1; i < 256; i++) {
            yy blk = yy.k[i];
            if (blk == null) continue;
            double[][] all = new double[16][];
            boolean varies = false;
            for (int mv = 0; mv < 16; mv++) {
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) try { real.d(8 + dx, 64 + dy, 8 + dz, 0); } catch (Throwable t) { }
                try { real.b(8, 64, 8, i, mv); } catch (Throwable t) { }
                try { blk.b((kq) real, 8, 64, 8); } catch (Throwable t) { }
                all[mv] = new double[]{blk.bR, blk.bS, blk.bT, blk.bU, blk.bV, blk.bW};
                if (mv > 0 && !java.util.Arrays.equals(all[mv], all[0])) varies = true;
            }
            try { real.d(8, 64, 8, 0); } catch (Throwable t) { }
            if (varies) {
                meta.append(first ? "" : ", ").append("(").append(i).append(", [");
                for (int mv = 0; mv < 16; mv++) meta.append(mv == 0 ? "" : ", ").append(java.util.Arrays.toString(all[mv]));
                meta.append("])");
                first = false;
            }
        }
        out.println(meta.append("];"));
        out.close();
    }

    /** Índice da constante de `p` (a = 0, b = 1 ...) a que o material pertence: a identidade importa (p.i = folhas). */
    static int materialIndex(p mat) throws Exception {
        for (Field f : p.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getType() == p.class) {
                f.setAccessible(true);
                if (f.get(null) == mat) {
                    String n = f.getName();
                    return Character.isLowerCase(n.charAt(0)) ? n.charAt(0) - 97 : 26 + (n.charAt(0) - 65);
                }
            }
        }
        return 255;
    }

    static void emitInts(PrintWriter out, String name, int[] v) {
        StringBuilder sb = new StringBuilder("pub const " + name + ": [u8; 256] = [");
        for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ", ").append(v[i] & 0xFF); // -1 (sem bloco / sem tipo) vira 255
        out.println(sb.append("];"));
    }

    static void emitBools(PrintWriter out, String name, boolean[] v) {
        StringBuilder sb = new StringBuilder("pub const " + name + ": [bool; 256] = [");
        for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ", ").append(v[i]);
        out.println(sb.append("];"));
    }
}

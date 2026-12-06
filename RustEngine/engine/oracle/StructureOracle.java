import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Map;

/**
 * Oráculo do mundo do 1.0 com TODAS as estruturas (xj com "Generate Structures": minas kd, vilas xn, fortalezas dc).
 *
 *  - "L <tipo> <semente> kx kz caixa válida peças...": o traçado de cada gerador (f = minas, e = vilas, d = fortalezas) depois de
 *    registrar uma grade de chunks, na ORDEM do HashMap; cada peça é "classe:caixa:orientação:profundidade".
 *  - "W <semente> x0 z0 x1 z1" + "C <semente> cx cz blocos metadados": um ry de verdade com o xj original de estruturas ligadas,
 *    carregado numa janela em volta da vila válida mais perto da origem e de uma fortaleza.
 */
public class StructureOracle {
    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xff));
        return sb.toString();
    }

    static String box(nl b) {
        return b.a + "," + b.b + "," + b.c + "," + b.d + "," + b.e + "," + b.f;
    }

    static int fField(nk p) throws Exception {
        Field f = nk.class.getDeclaredField("f");
        f.setAccessible(true);
        return f.getInt(p);
    }

    static nh saveHandler() {
        return (nh) Proxy.newProxyInstance(StructureOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
    }

    /** Escreve o traçado de um gerador e devolve a chave do início escolhido para a janela (ou null). */
    static int[] layout(PrintWriter out, String kind, long seed, hl gen, boolean nearest) throws Exception {
        int[] best = null;
        long bestD = Long.MAX_VALUE;
        for (Object o : gen.d.entrySet()) {
            Map.Entry e = (Map.Entry) o;
            long key = (Long) e.getKey();
            int kx = (int) key, kz = (int) (key >> 32);
            oa start = (oa) e.getValue();
            StringBuilder sb = new StringBuilder("L " + kind + " " + seed + " " + kx + " " + kz + " " + box(start.a()) + " " + (start.d() ? 1 : 0));
            for (Object p : start.b()) {
                nk n = (nk) p;
                sb.append(' ').append(n.getClass().getName()).append(':').append(box(n.a())).append(':').append(fField(n)).append(':').append(n.b());
            }
            out.println(sb);
            if (start.d()) {
                long d = (long) kx * kx + (long) kz * kz;
                if (best == null || (nearest && d < bestD)) {
                    best = new int[]{kx, kz};
                    bestD = d;
                }
            }
        }
        return best;
    }

    /**
     * Esvazia o `bm` (IntCache) como numa JVM recém-aberta. O cache é global e devolve arrays maiores que o pedido, com restos de
     * usos anteriores; a busca de bioma da fortaleza (`vh.a(x, z, r, List, Random)`) percorre o array INTEIRO, então o resultado
     * depende do que a JVM fez antes. O jogo de verdade cria o mundo numa JVM nova: é essa a situação reproduzida.
     */
    static void resetIntCache() throws Exception {
        Field a = bm.class.getDeclaredField("a");
        a.setAccessible(true);
        a.setInt(null, 256);
        for (String n : new String[]{"b", "c", "d", "e"}) {
            Field f = bm.class.getDeclaredField(n);
            f.setAccessible(true);
            ((java.util.List) f.get(null)).clear();
        }
    }

    static void window(PrintWriter out, nh sh, long seed, int cx, int cz) throws Exception {
        resetIntCache();
        // o construtor do ry com estruturas quebra (o dc consulta biomas antes de o mundo estar pronto): cria sem e troca o gerador
        ry world = new ry(sh, "oracle", new yw(seed, 0, false, false), (k) null);
        Field af = ry.class.getDeclaredField("A");
        af.setAccessible(true);
        af.set(world, new jz(world, null, new xj(world, seed, true)));
        // `ry.w` não tem semente no jogo (lava das fontes): a mesma do `World` em Rust
        world.w.setSeed(seed ^ 0x5DEECE66DL);
        int x0 = cx - 6, x1 = cx + 5, z0 = cz - 6, z1 = cz + 5;
        out.println("W " + seed + " " + x0 + " " + z0 + " " + x1 + " " + z1);
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) world.c(x, z);
        for (int x = x0 + 1; x <= x1 - 1; x++) {
            for (int z = z0 + 1; z <= z1 - 1; z++) {
                zx chunk = world.c(x, z);
                out.println("C " + seed + " " + x + " " + z + " " + hex(chunk.b) + " " + hex(chunk.g.a));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        nh sh = saveHandler();
        if (args[0].equals("--window")) {
            PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(System.out, "UTF-8"));
            window(w, sh, Long.parseLong(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            w.flush();
            return;
        }
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {12345L, -4172144997902289642L, 1L};
        for (long seed : seeds) {
            resetIntCache();
            ry lw =new ry(sh, "oracle", new yw(seed, 0, false, false), (k) null);
            lw.w.setSeed(seed ^ 0x5DEECE66DL);
            xn villages = new xn();
            dc strongholds = new dc();
            for (int x = -64; x <= 64; x += 4) {
                for (int z = -64; z <= 64; z += 4) {
                    villages.a(null, lw, x, z, null);
                    strongholds.a(null, lw, x, z, null);
                }
            }
            int[] v = layout(out, "village", seed, villages, true);
            int[] s = layout(out, "stronghold", seed, strongholds, false);
            // cada janela num processo novo: o original guarda estado estático entre mundos (os geradores do decorador de cada
            // bioma, como a altura da árvore grande `yd.e`); o jogo de verdade começa um mundo novo com tudo zerado
            for (int[] c : new int[][]{v, s}) {
                if (c == null) continue;
                out.flush();
                Process p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
                    "StructureOracle", "--window", Long.toString(seed), Integer.toString(c[0]), Integer.toString(c[1])).redirectErrorStream(false).start();
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.startsWith("W ") || line.startsWith("C ")) out.println(line);
                }
                if (p.waitFor() != 0) throw new RuntimeException("janela falhou");
            }
        }
        out.close();
    }
}

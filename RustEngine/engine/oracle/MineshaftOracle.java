import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Map;

/**
 * Oráculo das minas abandonadas do 1.0 (kd = MapGenMineshaft, ns = início, uk sala, aba corredor, id cruzamento, ra escada).
 *
 * Duas partes, no mesmo arquivo:
 *  - "L": o traçado. Um kd sozinho registra os inícios de uma grade de chunks (hl.a(ej, ry, x, z, byte[]), sem mexer em blocos) e
 *    grava, NA ORDEM DE ITERAÇÃO DO HashMap (é a ordem em que as minas consomem o Random da população), cada início com a caixa
 *    e as peças (classe, caixa, direção/profundidade).
 *  - "W"/"C": o mundo. Um ry de verdade com o gerador xj e estruturas LIGADAS, mas só as minas (vilas e fortalezas nunca começam),
 *    carregado numa janela em volta de uma mina; grava blocos e metadados finais dos chunks do miolo.
 */
public class MineshaftOracle {
    /** xj com estruturas, sem vilas (xn) e sem fortalezas (dc). */
    static class MinesOnly extends xj {
        MinesOnly(ry w, long seed) {
            super(w, seed, true);
            this.e = new xn() {
                @Override
                protected boolean a(int x, int z) {
                    return false;
                }
            };
            this.d = new dc() {
                @Override
                protected boolean a(int x, int z) {
                    return false;
                }
            };
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xff));
        return sb.toString();
    }

    static String box(nl b) {
        return b.a + "," + b.b + "," + b.c + "," + b.d + "," + b.e + "," + b.f;
    }

    static int intField(Object o, Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(o);
    }

    static String piece(nk p) throws Exception {
        String extra;
        if (p instanceof id) extra = intField(p, id.class, "a") + "";
        else if (p instanceof aba) {
            Field fa = aba.class.getDeclaredField("a"), fb = aba.class.getDeclaredField("b");
            fa.setAccessible(true);
            fb.setAccessible(true);
            extra = (fa.getBoolean(p) ? 1 : 0) + "," + (fb.getBoolean(p) ? 1 : 0) + "," + intField(p, aba.class, "d");
        } else extra = "-";
        return p.getClass().getName() + ":" + box(p.a()) + ":" + intField(p, nk.class, "f") + ":" + p.b() + ":" + extra;
    }

    public static void main(String[] args) throws Exception {
        nh saveHandler = (nh) Proxy.newProxyInstance(MineshaftOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {12345L, -4172144997902289642L, 1L};
        for (long seed : seeds) {
            // ---- traçado
            ry lw = new ry(saveHandler, "oracle", new yw(seed, 0, false, false), (k) null);
            kd layout = new kd();
            for (int x = 70; x <= 130; x += 3) for (int z = 70; z <= 130; z += 3) layout.a(null, lw, x, z, null);
            int bestX = 0, bestZ = 0;
            long bestD = Long.MAX_VALUE;
            for (Object o : layout.d.entrySet()) {
                Map.Entry e = (Map.Entry) o;
                long key = (Long) e.getKey();
                int kx = (int) key, kz = (int) (key >> 32);
                oa start = (oa) e.getValue();
                StringBuilder sb = new StringBuilder("L " + seed + " " + kx + " " + kz + " " + box(start.a()));
                for (Object p : start.b()) sb.append(' ').append(piece((nk) p));
                out.println(sb);
                long d = (long) (kx - 100) * (kx - 100) + (long) (kz - 100) * (kz - 100);
                if (d < bestD) {
                    bestD = d;
                    bestX = kx;
                    bestZ = kz;
                }
            }
            // ---- mundo em volta da mina mais perto de (100, 100)
            // o construtor do ry com estruturas quebra no dc (fortaleza) com o save handler falso: cria sem e troca o gerador
            ry world = new ry(saveHandler, "oracle", new yw(seed, 0, false, false), (k) null);
            Field af = ry.class.getDeclaredField("A");
            af.setAccessible(true);
            af.set(world, new jz(world, null, new MinesOnly(world, seed)));
            // `ry.w` é um `new Random()` sem semente: a lava das fontes (`ib`) sorteia com ele, e o jogo varia de uma rodada para
            // outra. Para o teste, a mesma semente que o `World` em Rust usa.
            world.w.setSeed(seed ^ 0x5DEECE66DL);
            int x0 = bestX - 6, x1 = bestX + 5, z0 = bestZ - 6, z1 = bestZ + 5;
            out.println("W " + seed + " " + x0 + " " + z0 + " " + x1 + " " + z1);
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) world.c(x, z);
            for (int x = x0 + 1; x <= x1 - 1; x++) {
                for (int z = z0 + 1; z <= z1 - 1; z++) {
                    zx chunk = world.c(x, z);
                    out.println("C " + seed + " " + x + " " + z + " " + hex(chunk.b) + " " + hex(chunk.g.a));
                }
            }
        }
        out.close();
    }
}

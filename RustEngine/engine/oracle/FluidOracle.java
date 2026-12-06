import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Random;
import java.util.TreeSet;

/**
 * Oráculo dos líquidos do 1.0: um ry de verdade, com os ticks agendados do jogo (ry.a(false)), roda cenários de água e lava e grava,
 * a cada tique, as células que mudaram (id e metadado) numa região em volta. O Rust refaz as mesmas operações e compara.
 *
 * Linhas gravadas (as operações e o resultado):
 *   Z seed ox oz        início de um cenário (semente do sorteio dos ticks e centro da região)
 *   F x0 y0 z0 x1 y1 z1 id     preenche com ry.b(x, y, z, id, 0) (com ganchos, sem avisar vizinhos)
 *   B x y z id meta            ry.b(x, y, z, id, meta)
 *   G x y z id                 ry.g(x, y, z, id)  (troca e avisa)
 *   M x y z id meta            ry.d(x, y, z, id, meta)
 *   C                          esvazia a agenda de ticks
 *   T n                        n tiques: tempo + 1, ry.a(false); depois de cada um, "R x y z id meta" para cada mudança e "E"
 */
public class FluidOracle {
    static ry world;
    static PrintWriter out;
    static int ox, oz;
    static int[][][][] snap;
    static final int R = 14, Y0 = 58, Y1 = 78;

    static Object get(String name) throws Exception {
        Field f = ry.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(world);
    }

    static void clearQueue() throws Exception {
        ((TreeSet) get("K")).clear();
        ((java.util.Set) get("L")).clear();
    }

    static void snapshot() {
        for (int x = -R; x <= R; x++) for (int y = Y0; y <= Y1; y++) for (int z = -R; z <= R; z++) {
            snap[x + R][y - Y0][z + R] = new int[] { world.a(ox + x, y, oz + z), world.d(ox + x, y, oz + z) };
        }
    }

    static void diff() {
        for (int x = -R; x <= R; x++) for (int y = Y0; y <= Y1; y++) for (int z = -R; z <= R; z++) {
            int id = world.a(ox + x, y, oz + z), meta = world.d(ox + x, y, oz + z);
            int[] old = snap[x + R][y - Y0][z + R];
            if (old[0] != id || old[1] != meta) {
                out.println("R " + (ox + x) + " " + y + " " + (oz + z) + " " + id + " " + meta);
                old[0] = id;
                old[1] = meta;
            }
        }
    }

    static void start(long seed, int cx, int cz) throws Exception {
        ox = cx;
        oz = cz;
        world.w = new Random(seed);
        // o chão e o ar da região: pedra até y 63 e ar de 64 a 77 (tudo com ganchos, como o jogo faria)
        out.println("Z " + seed + " " + ox + " " + oz);
        fill(ox - R, 50, oz - R, ox + R, 63, oz + R, 1);
        fill(ox - R, 64, oz - R, ox + R, 77, oz + R, 0);
        out.println("C");
        clearQueue();
        world.C.a(1000L);
        snapshot();
    }

    static void fill(int x0, int y0, int z0, int x1, int y1, int z1, int id) {
        out.println("F " + x0 + " " + y0 + " " + z0 + " " + x1 + " " + y1 + " " + z1 + " " + id);
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) world.b(x, y, z, id, 0);
    }

    static void b(int x, int y, int z, int id, int meta) { out.println("B " + x + " " + y + " " + z + " " + id + " " + meta); world.b(x, y, z, id, meta); }
    static void g(int x, int y, int z, int id) { out.println("G " + x + " " + y + " " + z + " " + id); world.g(x, y, z, id); }
    static void m(int x, int y, int z, int id, int meta) { out.println("M " + x + " " + y + " " + z + " " + id + " " + meta); world.d(x, y, z, id, meta); }

    static void ticks(int n) {
        out.println("T " + n);
        for (int i = 0; i < n; i++) {
            world.C.a(world.C.f() + 1L);
            world.a(false);
            diff();
            out.println("E");
        }
    }

    public static void main(String[] args) throws Exception {
        nh saveHandler = (nh) Proxy.newProxyInstance(FluidOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
        out = new PrintWriter(args[0], "UTF-8");
        world = new ry(saveHandler, "oracle", new yw(12345L, 0, false, false), (k) null);
        for (int x = 0; x <= 5; x++) for (int z = 0; z <= 5; z++) world.c(x, z);
        snap = new int[2 * R + 1][Y1 - Y0 + 1][2 * R + 1][];
        int cx = 40, cz = 40;

        // 1. uma fonte de água no chão plano: espalha 7 células
        start(1, cx, cz);
        g(cx, 64, cz, 8);
        ticks(80);

        // 2. fonte de água na beira de um buraco de 3 de fundo
        start(2, cx, cz);
        fill(cx + 2, 61, cz - 1, cx + 3, 63, cz + 1, 0);
        g(cx, 64, cz, 8);
        ticks(120);

        // 3. duas fontes com uma célula entre elas: ela vira fonte (regra de fonte infinita)
        start(3, cx, cz);
        g(cx - 1, 64, cz, 8);
        g(cx + 1, 64, cz, 8);
        ticks(60);

        // 4. coluna d'água caindo de 5 de altura
        start(4, cx, cz);
        g(cx, 69, cz, 8);
        ticks(100);

        // 5. parede de pedra ao lado de uma piscina: quebrar a parede solta a água
        start(5, cx, cz);
        fill(cx - 3, 64, cz - 3, cx + 3, 65, cz - 3, 1);
        fill(cx - 3, 64, cz + 3, cx + 3, 65, cz + 3, 1);
        fill(cx - 3, 64, cz - 3, cx - 3, 65, cz + 3, 1);
        fill(cx + 3, 64, cz - 3, cx + 3, 65, cz + 3, 1);
        fill(cx - 2, 64, cz - 2, cx + 2, 64, cz + 2, 9);
        ticks(10);
        g(cx + 3, 64, cz, 0);
        ticks(100);

        // 6. lava e água se encontrando: pedregulho e obsidiana
        start(6, cx, cz);
        g(cx - 2, 64, cz, 10);
        g(cx + 2, 64, cz, 8);
        ticks(200);

        // 7. lava correndo sozinha (sorteio de 1/4 por tique)
        start(7, cx, cz);
        g(cx, 64, cz, 10);
        ticks(300);

        // 8. água correndo num labirinto com um degrau (busca de caminho até 4 células)
        start(8, cx, cz);
        fill(cx - 4, 64, cz + 1, cx + 4, 64, cz + 1, 1);
        fill(cx + 2, 63, cz + 2, cx + 2, 63, cz + 2, 0);
        g(cx - 3, 64, cz, 8);
        ticks(150);

        // 9. água sobre uma tocha e uma escada: a água as leva
        start(9, cx, cz);
        b(cx + 1, 64, cz, 50, 5);
        b(cx - 1, 64, cz, 65, 2);
        g(cx, 64, cz, 8);
        ticks(60);

        out.close();
    }
}

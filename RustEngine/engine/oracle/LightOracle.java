import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

/**
 * Oráculo da luz inicial do chunk (zx.c(): mapa de alturas e luz do céu), SEM população: o mundo usa um gerador que é o xj
 * original com a população desligada. Grava, por chunk, os blocos, o mapa de alturas (zx.j) e a luz do céu (zx.h).
 */
public class LightOracle {
    static class NoPopulation extends xj {
        NoPopulation(ry w, long seed) {
            super(w, seed, false);
        }

        @Override
        public void a(ej cache, int x, int z) {
            // sem população
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xff));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        nh saveHandler = (nh) Proxy.newProxyInstance(LightOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        for (long seed : new long[]{12345L, -4172144997902289642L}) {
            ry world = new ry(saveHandler, "oracle", new yw(seed, 0, false, false), (k) null);
            Field af = ry.class.getDeclaredField("A");
            af.setAccessible(true);
            af.set(world, new jz(world, null, new NoPopulation(world, seed)));
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    zx chunk = world.c(x, z);
                    out.println(seed + " " + x + " " + z + " " + hex(chunk.b) + " " + hex(chunk.j) + " " + hex(chunk.h.a));
                }
            }
        }
        out.close();
    }
}

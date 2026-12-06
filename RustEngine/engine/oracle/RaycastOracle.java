import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.util.Random;

/**
 * Oráculo do raio de seleção: ry.a(fb, fb, false, false) num mundo real, com segmentos sorteados (alcance 4) dentro da região
 * carregada. Grava origem, destino e o resultado (célula, face, ponto) bit a bit.
 */
public class RaycastOracle {
    static String bits(double d) { return Long.toHexString(Double.doubleToLongBits(d)); }

    public static void main(String[] args) throws Exception {
        nh sh = (nh) Proxy.newProxyInstance(RaycastOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (p, m, a) -> { Class<?> r = m.getReturnType(); return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null; });
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        for (long seed : new long[]{12345L, -4172144997902289642L}) {
            ry world = new ry(sh, "oracle", new yw(seed, 0, false, false), (k) null);
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) world.c(x, z);
            Random rnd = new Random(7);
            for (int i = 0; i < 4000; i++) {
                double x = 16 + rnd.nextDouble() * 32, z = 16 + rnd.nextDouble() * 32;
                int ground = world.f((int) x, (int) z);
                double y = ground + (rnd.nextDouble() * 8 - 4);
                double yaw = rnd.nextDouble() * Math.PI * 2, pitch = (rnd.nextDouble() - 0.5) * Math.PI;
                double dx = -Math.sin(yaw) * Math.cos(pitch), dy = Math.sin(pitch), dz = Math.cos(yaw) * Math.cos(pitch);
                double tx = x + dx * 4.0, ty = y + dy * 4.0, tz = z + dz * 4.0;
                gv hit = world.a(fb.a(x, y, z), fb.a(tx, ty, tz), false, false);
                String res = hit == null ? "N" : "H " + hit.b + " " + hit.c + " " + hit.d + " " + hit.e + " " + bits(hit.f.a) + " " + bits(hit.f.b) + " " + bits(hit.f.c);
                out.println(seed + " " + bits(x) + " " + bits(y) + " " + bits(z) + " " + bits(tx) + " " + bits(ty) + " " + bits(tz) + " " + res);
            }
        }
        out.close();
    }
}

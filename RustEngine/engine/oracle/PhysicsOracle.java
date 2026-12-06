import java.io.PrintWriter;
import java.lang.reflect.Proxy;

/**
 * Oráculo da física do 1.0: um ser vivo de verdade (nq) num mundo de verdade, com entrada roteirizada. A cada tique chama
 * ia.w() (água) e nq.c() (pulo, entrada, movimento) e grava posição, velocidade, flags e distância de queda, bit a bit.
 * Os modos de entrada (0 parado, 1 andar, 2 andar+pular, 3 correr+pular, 4 diagonal, 5 agachado) estão também no teste em Rust.
 */
public class PhysicsOracle {
    static class TestEntity extends nq {
        float sb, sf;
        boolean sj, sneak, sprint;

        TestEntity(ry w) {
            super(w);
            this.L = 1.62F;
            this.a(0.6F, 1.8F);
        }

        @Override protected void b() { super.b(); }
        @Override public int f_() { return 20; }
        @Override public void b(ik t) {}
        @Override public void a(ik t) {}
        @Override public boolean q() { return sneak; }
        @Override public boolean X() { return sprint; }

        @Override
        protected void n() {
            this.br = sb;
            this.bs = sf;
            this.bu = sj;
        }

        @Override
        public void c() {
            this.aI = 0.1F;
            this.aJ = 0.02F;
            if (sprint) {
                this.aI = (float) (this.aI + 0.1F * 0.3);
                this.aJ = (float) (this.aJ + 0.02F * 0.3);
            }
            super.c();
        }
    }

    static String bits(double d) { return Long.toHexString(Double.doubleToLongBits(d)); }

    public static void main(String[] args) throws Exception {
        nh saveHandler = (nh) Proxy.newProxyInstance(PhysicsOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {12345L, -4172144997902289642L};
        int[][] spots = {{24, 24}, {40, 8}, {8, 40}, {50, 50}, {17, 33}, {33, 17}};
        float[] yaws = {0F, 90F, 45F, 200F};
        for (long seed : seeds) {
            ry world = new ry(saveHandler, "oracle", new yw(seed, 0, false, false), (k) null);
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) world.c(x, z);
            // a população gera animais (we.a); a física é comparada sem entidades, que ainda não existem no Rust
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) for (java.util.List l : world.c(x, z).o) l.clear();
            int scenario = 0;
            for (int[] spot : spots) {
                for (int mode = 0; mode <= 5; mode++) {
                    float yaw = yaws[scenario++ % yaws.length];
                    double gx = spot[0] + 0.5, gz = spot[1] + 0.5;
                    int ground = world.f(spot[0], spot[1]);
                    double startY = ground + 1.62 + (mode == 0 ? 15.0 : 0.05);
                    TestEntity e = new TestEntity(world);
                    e.d(gx, startY, gz);
                    e.y = yaw;
                    int ticks = 80;
                    out.println("S " + seed + " " + bits(gx) + " " + bits(startY) + " " + bits(gz) + " " + Float.floatToRawIntBits(yaw) + " " + mode + " " + ticks);
                    for (int t = 0; t < ticks; t++) {
                        float f = 0F, s = 0F;
                        boolean jump = false, sneak = false, sprint = false;
                        switch (mode) {
                            case 1 -> f = 1F;
                            case 2 -> { f = 1F; jump = true; }
                            case 3 -> { f = 1F; jump = true; sprint = true; }
                            case 4 -> { f = 1F; s = 1F; }
                            case 5 -> { f = 0.3F; sneak = true; }
                            default -> {}
                        }
                        e.sb = s; e.sf = f; e.sj = jump; e.sneak = sneak; e.sprint = sprint;
                        e.w();
                        e.c();
                        out.println("T " + bits(e.s) + " " + bits(e.t) + " " + bits(e.u) + " " + bits(e.v) + " " + bits(e.w) + " " + bits(e.x)
                            + " " + (e.D ? 1 : 0) + (e.E ? 1 : 0) + (e.F ? 1 : 0) + " " + Float.floatToRawIntBits(e.Q));
                    }
                }
            }
        }
        out.close();
    }
}

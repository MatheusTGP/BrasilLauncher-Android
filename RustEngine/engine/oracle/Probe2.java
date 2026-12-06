import java.lang.reflect.Proxy;
public class Probe2 {
    static int tick;
    static class E extends nq {
        float sb, sf; boolean sj, sneak, sprint;
        E(ry w) { super(w); this.L = 1.62F; this.a(0.6F, 1.8F); }
        @Override protected void b() { super.b(); }
        @Override public int f_() { return 20; }
        @Override public void b(ik t) {}
        @Override public void a(ik t) {}
        @Override public boolean q() { return sneak; }
        @Override public boolean X() { return sprint; }
        @Override protected void n() { this.br = sb; this.bs = sf; this.bu = sj; }
        @Override public void c() { this.aI = 0.1F; this.aJ = 0.02F; if (sprint) { this.aI = (float) (this.aI + 0.1F * 0.3); this.aJ = (float) (this.aJ + 0.02F * 0.3); } super.c(); }
        @Override public void d(float a, float b) {
            if (tick >= 11 && tick <= 14) System.out.println("t" + tick + " antes do travel: v=" + this.v + " x=" + this.x + " w=" + this.w + " strafe=" + a + " forward=" + b + " D=" + this.D + " aI=" + this.aI + " yaw=" + this.y + " pos=" + this.s + "," + this.t + "," + this.u + " U=" + this.U);
            super.d(a, b);
            if (tick >= 11 && tick <= 14) System.out.println("t" + tick + " depois: v=" + this.v + " x=" + this.x);
        }
    }
    public static void main(String[] a) throws Exception {
        nh sh = (nh) Proxy.newProxyInstance(Probe2.class.getClassLoader(), new Class<?>[]{nh.class}, (p, m, x) -> { Class<?> r = m.getReturnType(); return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null; });
        ry world = new ry(sh, "o", new yw(12345L, 0, false, false), (k) null);
        for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) world.c(x, z);
        int ground = world.f(24, 24);
        E e = new E(world);
        e.d(24.5, ground + 1.62 + 0.05, 24.5);
        e.y = 200F;
        for (tick = 1; tick <= 14; tick++) {
            e.sb = 0F; e.sf = 1F; e.sj = true; e.sprint = true;
            e.w(); e.c();
            if (tick >= 12 && tick <= 14) { java.util.List l = world.b(e, e.C.b(0.2F, 0.0, 0.2F)); System.out.println("t" + tick + " fim do c(): v=" + e.v + " x=" + e.x + " entidades perto=" + (l == null ? -1 : l.size())); }
        }
    }
}

import java.lang.reflect.Proxy;
public class Probe {
    static class E extends nq {
        E(ry w) { super(w); this.L = 1.62F; this.a(0.6F, 1.8F); }
        @Override protected void b() { super.b(); }
        @Override public int f_() { return 20; }
        @Override public void b(ik t) {}
        @Override public void a(ik t) {}
        @Override public boolean X() { return true; }
        void jumpNow() { this.ak(); }
    }
    static double d(String h) { return Double.longBitsToDouble(Long.parseUnsignedLong(h, 16)); }
    public static void main(String[] a) throws Exception {
        nh sh = (nh) Proxy.newProxyInstance(Probe.class.getClassLoader(), new Class<?>[]{nh.class}, (p, m, x) -> { Class<?> r = m.getReturnType(); return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null; });
        ry world = new ry(sh, "o", new yw(12345L, 0, false, false), (k) null);
        for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) world.c(x, z);
        String[] s = a[0].split(" ");
        E e = new E(world);
        e.d(d(s[1]), d(s[2]), d(s[3]));
        e.y = 200F; e.v = d(s[4]); e.w = d(s[5]); e.x = d(s[6]);
        System.out.println("antes: v=" + e.v + " x=" + e.x);
        e.jumpNow();
        System.out.println("depois do pulo: v=" + e.v + " x=" + e.x + " w=" + e.w);
        e.D = true;
        e.aI = (float) (0.1F + 0.1F * 0.3);
        e.aJ = (float) (0.02F + 0.02F * 0.3);
        System.out.println("aI=" + e.aI + " aJ=" + e.aJ + " yaw=" + e.y);
        e.d(0F, 0.98F);
        System.out.println("depois do travel: v=" + e.v + " x=" + e.x + " w=" + e.w + " D=" + e.D + " pos=" + e.s + "," + e.t + "," + e.u);
    }
}

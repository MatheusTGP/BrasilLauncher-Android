import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.Random;

/**
 * Oráculo do gerador de terreno do 1.0 (xj = ChunkProviderGenerate, mundo normal). Monta um mundo MÍNIMO sem salvar nada:
 * ry (World) é alocado sem construtor e recebe só o que o gerador lê (alturas, semente e o gerenciador de biomas vh). Depois
 * executa as etapas do original na ordem de xj.b(): terreno em blocos, superfície, cavernas e ravinas (sem estruturas),
 * gravando os 32768 bytes de cada etapa.
 */
public class TerrainOracle {
    static sun.misc.Unsafe unsafe;

    static void set(Object target, Class<?> c, String name, Object value) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    static ry world(long seed) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        unsafe = (sun.misc.Unsafe) uf.get(null);

        ry w = (ry) unsafe.allocateInstance(ry.class);
        set(w, ry.class, "a", 7);
        set(w, ry.class, "b", 11);
        set(w, ry.class, "c", 128);
        set(w, ry.class, "d", 127);
        set(w, ry.class, "e", 63);
        si info = (si) unsafe.allocateInstance(si.class);
        set(info, si.class, "a", seed);
        set(w, ry.class, "C", info);

        vh manager = new vh(); // construtor protegido: mesmo pacote (padrão)
        jx[] layers = jx.a(seed);
        set(manager, vh.class, "c", layers[0]);
        set(manager, vh.class, "d", layers[1]);
        set(manager, vh.class, "e", layers[2]);
        set(manager, vh.class, "f", layers[3]);
        k provider = (k) unsafe.allocateInstance(aau.class);
        provider.b = manager;
        set(w, ry.class, "y", provider);
        return w;
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xff));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {0L, 12345L, -4172144997902289642L};
        int[][] chunks = {{0, 0}, {-1, -1}, {5, -3}, {-20, 14}, {100, 100}, {1, 0}, {0, 1}, {-7, 3}};
        for (long seed : seeds) {
            ry w = world(seed);
            xj gen = new xj(w, seed, false);
            Field nf = xj.class.getDeclaredField("n");
            nf.setAccessible(true);
            Random rng = (Random) nf.get(gen);
            Field bf = xj.class.getDeclaredField("w"); // cavernas
            bf.setAccessible(true);
            bz caves = (bz) bf.get(gen);
            Field rf = xj.class.getDeclaredField("x"); // ravinas
            rf.setAccessible(true);
            bz ravines = (bz) rf.get(gen);
            for (int[] c : chunks) {
                int cx = c[0], cz = c[1];
                rng.setSeed(cx * 341873128712L + cz * 132897987541L);
                byte[] blocks = new byte[16 * 128 * 16];
                gen.a(cx, cz, blocks);
                out.println(seed + " " + cx + " " + cz + " terrain " + hex(blocks));
                sr[] biomes = w.a().a((sr[]) null, cx * 16, cz * 16, 16, 16);
                gen.a(cx, cz, blocks, biomes);
                out.println(seed + " " + cx + " " + cz + " surface " + hex(blocks));
                caves.a(gen, w, cx, cz, blocks);
                out.println(seed + " " + cx + " " + cz + " caves " + hex(blocks));
                ravines.a(gen, w, cx, cz, blocks);
                out.println(seed + " " + cx + " " + cz + " ravines " + hex(blocks));
                bm.a();
            }
        }
        out.close();
    }
}

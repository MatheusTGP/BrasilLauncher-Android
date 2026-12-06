import java.io.PrintWriter;
import java.lang.reflect.Proxy;

/**
 * Oráculo do mundo COMPLETO do 1.0: constrói um ry (World) de verdade, com o gerador original e o cache de chunks (jz), sem salvar
 * nada (o nh, o "save handler", é um proxy que devolve null). Carrega os chunks numa ordem fixa, o que dispara a população
 * (árvores, minérios, lagos, plantas...) exatamente como no jogo, e grava os blocos finais dos chunks do miolo.
 *
 * Argumentos: arquivo de saída; "features" (true/false) liga as estruturas (minas, fortalezas, vilas).
 */
public class WorldOracle {
    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte v : b) sb.append(String.format("%02x", v & 0xff));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        boolean features = args.length > 1 && Boolean.parseBoolean(args[1]);
        nh saveHandler = (nh) Proxy.newProxyInstance(WorldOracle.class.getClassLoader(), new Class<?>[]{nh.class},
            (proxy, method, a) -> {
                Class<?> r = method.getReturnType();
                if (r == boolean.class) return false;
                if (r == int.class) return 0;
                if (r == long.class) return 0L;
                return null;
            });
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {12345L, -4172144997902289642L};
        for (long seed : seeds) {
            ry world = new ry(saveHandler, "oracle", new yw(seed, 0, features, false), (k) null);
            world.w.setSeed(seed ^ 0x5DEECE66DL); // `ry.w` sem semente no jogo: a mesma do `World` em Rust (lava das fontes)
            // ordem fixa de carga: a população de cada chunk acontece quando os vizinhos +x, +z e +x+z já existem
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) world.c(x, z);
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    zx chunk = world.c(x, z);
                    out.println(seed + " " + x + " " + z + " " + features + " " + hex(chunk.b));
                }
            }
        }
        out.close();
    }
}

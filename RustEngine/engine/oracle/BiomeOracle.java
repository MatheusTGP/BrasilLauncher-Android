import java.io.PrintWriter;

/**
 * Oráculo dos biomas do 1.0: chama jx.a(seed), que monta a pilha de camadas original, e grava o que cada uma das quatro camadas
 * públicas devolve (0 = biomas de geração, 1 = biomas dos blocos, 2 = temperatura, 3 = umidade), em várias janelas.
 */
public class BiomeOracle {
    public static void main(String[] args) throws Exception {
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {0L, 12345L, -4172144997902289642L, 8675309L};
        int[][] windows = {
            {0, 0, 16, 16}, {-16, -16, 16, 16}, {160, -320, 16, 16}, {-5, 7, 23, 9},
            {1 * 4 - 2, 1 * 4 - 2, 10, 10}, {-3 * 4 - 2, 5 * 4 - 2, 10, 10}, {100000, -100000, 16, 16}, {-1, -1, 1, 1},
        };
        for (long seed : seeds) {
            for (int[] w : windows) {
                for (int layer = 0; layer < 4; layer++) {
                    jx[] layers = jx.a(seed);
                    int[] r = layers[layer].a(w[0], w[1], w[2], w[3]);
                    StringBuilder sb = new StringBuilder();
                    sb.append(seed).append(' ').append(layer).append(' ').append(w[0]).append(' ').append(w[1]).append(' ').append(w[2]).append(' ').append(w[3]);
                    for (int i = 0; i < w[2] * w[3]; i++) sb.append(' ').append(r[i]);
                    out.println(sb);
                    bm.a();
                }
            }
        }
        out.close();
    }
}

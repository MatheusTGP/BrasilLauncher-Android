import java.io.PrintWriter;
import java.util.Random;

/**
 * Oráculo de paridade do ruído: roda as classes ORIGINAIS do Minecraft 1.0 (eb = NoiseGeneratorOctaves, agk = Perlin) e grava
 * os resultados bit a bit. O teste em Rust (mcr-core/tests/noise_parity.rs) gera os mesmos casos e compara.
 * O jar do jogo não está no repositório: veja tools/oracle.ps1.
 */
public class NoiseOracle {
    static String bits(double[] v) {
        StringBuilder sb = new StringBuilder();
        for (double d : v) sb.append(' ').append(Long.toHexString(Double.doubleToLongBits(d)));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        long[] seeds = {0L, 12345L, -987654321L};
        int[] octaves = {4, 8, 16};
        for (long seed : seeds) {
            for (int n : octaves) {
                // 3D: como o gerador de terreno (5×17×5, escala 684.412), em origens diferentes
                int[][] origins = {{0, 0, 0}, {20, 0, -12}, {-64, 0, 77}, {100000, 0, -100000}};
                for (int[] o : origins) {
                    eb noise = new eb(new Random(seed), n);
                    double[] r = noise.a(null, o[0], o[1], o[2], 5, 17, 5, 684.412, 684.412, 684.412);
                    out.println("3d " + seed + " " + n + " " + o[0] + " " + o[1] + " " + o[2] + " 5 17 5 684.412 684.412 684.412" + bits(r));
                }
                // 2D: 16×16 com escala 0.0625 (a usada na camada de superfície)
                int[][] origins2 = {{0, 0}, {-16, 32}, {4096, -4096}};
                for (int[] o : origins2) {
                    eb noise = new eb(new Random(seed), n);
                    double[] r = noise.a(null, o[0] * 16, o[1] * 16, 16, 16, 0.0625, 0.0625, 1.0);
                    out.println("2d " + seed + " " + n + " " + (o[0] * 16) + " " + (o[1] * 16) + " 16 16 0.0625 0.0625 1.0" + bits(r));
                }
            }
        }
        out.close();
    }
}

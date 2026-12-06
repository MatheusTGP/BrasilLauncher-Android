import java.io.PrintWriter;
import java.lang.reflect.Field;

/** Grava a tabela de seno original (me.a, 65536 floats) bit a bit, para conferir a do Rust (que usa o seno da plataforma). */
public class MathOracle {
    public static void main(String[] args) throws Exception {
        Field f = me.class.getDeclaredField("a");
        f.setAccessible(true);
        float[] table = (float[]) f.get(null);
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        StringBuilder sb = new StringBuilder();
        for (float v : table) sb.append(String.format("%08x", Float.floatToRawIntBits(v)));
        out.println(sb);
        out.close();
    }
}

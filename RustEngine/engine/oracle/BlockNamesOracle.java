import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Lista nome interno do campo (yy.t, yy.aN...) → id do bloco, para conferir ids ao portar. Saída em texto. */
public class BlockNamesOracle {
    public static void main(String[] args) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Field f : yy.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && yy.class.isAssignableFrom(f.getType()) && f.getType() != Object.class) {
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof yy) sb.append(f.getName()).append('=').append(((yy) v).bM).append(' ');
            }
        }
        System.out.println(sb);
    }
}

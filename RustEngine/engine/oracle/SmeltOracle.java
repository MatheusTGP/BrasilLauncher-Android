import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.TreeMap;

/**
 * Exporta a fornalha do 1.0 para mcr-v1_0/src/smelt_data.rs: as receitas de fundição (mt.a().b(): id de entrada -> resultado)
 * e o tempo de queima de cada item como combustível (oe.a(dk), privado), por id de item.
 */
public class SmeltOracle {
    public static void main(String[] args) throws Exception {
        Object init = yy.k;
        Field fd = dk.class.getDeclaredField("e");
        fd.setAccessible(true);
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/SmeltOracle.java a partir de mt e oe do jogo original. Não edite à mão.");
        out.println();
        out.println("/// (id de entrada, id do resultado, quantidade, dano)");
        out.println("pub const SMELTING: &[(u16, u16, i32, i32)] = &[");
        Map<Integer, Object> sorted = new TreeMap<>();
        for (Object o : mt.a().b().entrySet()) {
            Map.Entry e = (Map.Entry) o;
            sorted.put((Integer) e.getKey(), e.getValue());
        }
        for (Map.Entry<Integer, Object> e : sorted.entrySet()) {
            dk r = (dk) e.getValue();
            out.println("    (" + e.getKey() + ", " + r.c + ", " + r.a + ", " + fd.getInt(r) + "),");
        }
        out.println("];");
        out.println();
        out.println("/// (id do item, tiques que queima como combustível)");
        out.println("pub const FUEL: &[(u16, i32)] = &[");
        Method fuel = null;
        for (Method m : oe.class.getDeclaredMethods()) {
            if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == dk.class && m.getReturnType() == int.class) fuel = m;
        }
        fuel.setAccessible(true);
        oe furnace = new oe();
        for (int id = 1; id < 512; id++) {
            if (acy.d[id] == null) continue;
            int t = (Integer) fuel.invoke(furnace, new dk(id, 1, 0));
            if (t > 0) out.println("    (" + id + ", " + t + "),");
        }
        out.println("];");
        out.close();
    }
}

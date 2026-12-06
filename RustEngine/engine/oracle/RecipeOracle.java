import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Exporta as receitas do 1.0 (sl.a().b(), já na ordem de busca do jogo) para mcr-v1_0/src/recipe_data.rs:
 * receitas com forma (aga: largura, altura, células, resultado) e sem forma (bc: resultado, ingredientes).
 * Célula vazia = (0, 0); dano -1 = qualquer.
 * Com um segundo argumento, grava também um fixture de grades aleatórias (metade montada a partir de receitas reais) com o que
 * sl.a(lm) devolve para cada uma: "largura células... => id:qtd:dano" (ou "none"); célula "-" = vazia, "id:dano" = item.
 */
public class RecipeOracle {
    static Field f(Class<?> c, String n) throws Exception { Field x = c.getDeclaredField(n); x.setAccessible(true); return x; }

    static int dmg(dk d) throws Exception { return f(dk.class, "e").getInt(d); }

    static String cell(dk d) throws Exception {
        if (d == null) return "(0, 0)";
        return "(" + d.c + ", " + dmg(d) + ")";
    }

    static String cell3(dk d) throws Exception {
        return "(" + d.c + ", " + d.a + ", " + dmg(d) + ")";
    }

    public static void main(String[] args) throws Exception {
        Object init = yy.k;
        List list = sl.a().b();
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/RecipeOracle.java a partir de sl.a().b() do jogo original. Não edite à mão.");
        out.println("use crate::recipes::Recipe::{self, Shaped, Shapeless};");
        out.println();
        out.println("pub const RECIPES: &[Recipe] = &[");
        for (Object o : list) {
            if (o instanceof aga) {
                aga r = (aga) o;
                int w = f(aga.class, "b").getInt(r), h = f(aga.class, "c").getInt(r);
                dk[] cells = (dk[]) f(aga.class, "d").get(r);
                dk res = (dk) f(aga.class, "e").get(r);
                StringBuilder sb = new StringBuilder("    Shaped(" + w + ", " + h + ", &[");
                for (int i = 0; i < cells.length; i++) sb.append(i == 0 ? "" : ", ").append(cell(cells[i]));
                out.println(sb.append("], ").append(cell3(res)).append("),"));
            } else if (o instanceof bc) {
                bc r = (bc) o;
                dk res = (dk) f(bc.class, "a").get(r);
                List ing = (List) f(bc.class, "b").get(r);
                StringBuilder sb = new StringBuilder("    Shapeless(&[");
                for (int i = 0; i < ing.size(); i++) sb.append(i == 0 ? "" : ", ").append(cell((dk) ing.get(i)));
                out.println(sb.append("], ").append(cell3(res)).append("),"));
            } else {
                System.err.println("receita de outro tipo: " + o.getClass());
            }
        }
        out.println("];");
        out.close();
        if (args.length > 1) fixture(args[1], list);
    }

    static void fixture(String path, List list) throws Exception {
        Random rnd = new Random(20111117L);
        List<int[]> pool = new ArrayList<int[]>();
        for (Object o : list) {
            if (o instanceof aga) {
                for (dk d : (dk[]) f(aga.class, "d").get(o)) if (d != null) pool.add(new int[] { d.c, Math.max(dmg(d), 0) });
            } else {
                for (Object d : (List) f(bc.class, "b").get(o)) pool.add(new int[] { ((dk) d).c, Math.max(dmg((dk) d), 0) });
            }
        }
        pool.add(new int[] { 257, 10 });
        pool.add(new int[] { 257, 30 });
        Field cellsField = f(lm.class, "a");
        PrintWriter w = new PrintWriter(path, "UTF-8");
        for (int n = 0; n < 6000; n++) {
            int width = rnd.nextBoolean() ? 2 : 3;
            int[][] grid = new int[width * width][];
            if (n % 2 == 0) {
                Object o = list.get(rnd.nextInt(list.size()));
                if (o instanceof aga) {
                    int rw = f(aga.class, "b").getInt(o), rh = f(aga.class, "c").getInt(o);
                    dk[] cells = (dk[]) f(aga.class, "d").get(o);
                    if (rw <= width && rh <= width) {
                        int ox = rnd.nextInt(width - rw + 1), oy = rnd.nextInt(width - rh + 1);
                        boolean mirror = rnd.nextBoolean();
                        for (int y = 0; y < rh; y++) for (int x = 0; x < rw; x++) {
                            dk d = cells[(mirror ? rw - x - 1 : x) + y * rw];
                            if (d != null) grid[(x + ox) + (y + oy) * width] = new int[] { d.c, Math.max(dmg(d), 0) };
                        }
                    }
                } else {
                    List ing = (List) f(bc.class, "b").get(o);
                    if (ing.size() <= width * width) {
                        List<Integer> slots = new ArrayList<Integer>();
                        for (int s = 0; s < width * width; s++) slots.add(s);
                        Collections.shuffle(slots, rnd);
                        for (int i = 0; i < ing.size(); i++) {
                            dk d = (dk) ing.get(i);
                            grid[slots.get(i)] = new int[] { d.c, Math.max(dmg(d), 0) };
                        }
                    }
                }
            } else {
                double fill = rnd.nextDouble();
                for (int s = 0; s < width * width; s++) if (rnd.nextDouble() < fill) grid[s] = pool.get(rnd.nextInt(pool.size()));
            }
            lm table = new lm(null, width, width);
            dk[] slots = (dk[]) cellsField.get(table);
            StringBuilder line = new StringBuilder("" + width);
            for (int s = 0; s < grid.length; s++) {
                if (grid[s] == null) { line.append(" -"); continue; }
                slots[s] = new dk(grid[s][0], 1, grid[s][1]);
                line.append(" ").append(grid[s][0]).append(":").append(grid[s][1]);
            }
            dk res = sl.a().a(table);
            line.append(" =>");
            if (res == null) line.append(" none");
            else line.append(" ").append(res.c).append(":").append(res.a).append(":").append(dmg(res));
            w.println(line);
        }
        w.close();
    }
}

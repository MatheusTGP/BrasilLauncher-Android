import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.Random;

/**
 * Exporta dados dos itens e dos drops dos blocos do 1.0 (mcr-v1_0/src/item_data.rs):
 *  - por id de item (0..511): existe, tamanho máximo da pilha (acy.e()), índice do ícone em gui/items.png (acy.a(0)), tem subtipos;
 *  - por bloco: o que ele solta. Amostra yy.a(meta, Random, fortuna) e yy.a(Random) com várias sementes: se o id e a quantidade nunca
 *    mudam, vira entrada fixa; se mudam (folhas, cascalho, grama alta, minérios...), fica marcado como ALEATÓRIO e o Rust trata à mão.
 */
public class ItemDataOracle {
    /** As posições 500 a 511 das tabelas guardam os discos de música (ids 2256 a 2267 do jogo). */
    static int r(int i) {
        return i < 500 ? i : i + 1756;
    }

    public static void main(String[] args) throws Exception {
        Object init = yy.k; // yy precisa inicializar antes de acy (as duas se referenciam)
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/ItemDataOracle.java a partir das tabelas do jogo original. Não edite à mão.");
        out.println("//! Itens (tamanho da pilha, ícone) e drops dos blocos do 1.0.");
        out.println();
        int n = 512;
        int[] stack = new int[n], icon = new int[n];
        boolean[] exists = new boolean[n], subtypes = new boolean[n];
        for (int i = 0; i < n; i++) {
            acy it = acy.d[r(i)];
            if (it == null) continue;
            exists[i] = true;
            stack[i] = it.e();
            icon[i] = it.a(0);
            subtypes[i] = it.f();
        }
        emit(out, "ITEM_MAX_STACK", "u8", stack);
        emit(out, "ITEM_ICON", "u16", icon);
        emitBool(out, "ITEM_EXISTS", exists);
        emitBool(out, "ITEM_HAS_SUBTYPES", subtypes);
        // ícone por dano (carvão/carvão vegetal, corantes...): só itens (>= 256) com subtipos
        StringBuilder bySub = new StringBuilder("pub const ITEM_ICON_BY_DAMAGE: &[(u16, [u16; 16])] = &[");
        boolean firstSub = true;
        for (int i = 256; i < n; i++) {
            if (!exists[i] || !subtypes[i]) continue;
            if (!firstSub) bySub.append(", ");
            firstSub = false;
            bySub.append("(").append(i).append(", [");
            for (int d = 0; d < 16; d++) bySub.append(d == 0 ? "" : ", ").append(Math.max(acy.d[r(i)].a(d), 0));
            bySub.append("])");
        }
        out.println(bySub.append("];"));

        // ferramentas: durabilidade (acy.g()), desgaste por bloco quebrado (acy.a(dk, id, x, y, z, nq) soma ao dano do dk),
        // força contra cada bloco (acy.a(dk, yy)) e o que colhem (acy.a(yy))
        int[] maxDamage = new int[n], breakDamage = new int[n];
        StringBuilder strength = new StringBuilder("pub const TOOL_STRENGTH: &[(u16, &[(u8, f32)])] = &[");
        StringBuilder harvest = new StringBuilder("pub const TOOL_HARVEST: &[(u16, &[u8])] = &[");
        boolean firstS = true, firstH = true;
        java.lang.reflect.Field damageField = null;
        for (java.lang.reflect.Field f : dk.class.getDeclaredFields()) {
            if (f.getType() == int.class && f.getName().equals("e")) damageField = f;
        }
        damageField.setAccessible(true);
        for (int i = 256; i < n; i++) {
            acy it = acy.d[r(i)];
            if (it == null) continue;
            maxDamage[i] = it.g();
            if (maxDamage[i] > 0) {
                for (int blockId : new int[] { 1, 18 }) {
                    try {
                        dk probe = new dk(i, 1, 0);
                        it.a(probe, blockId, 0, 0, 0, null);
                        breakDamage[i] = Math.max(breakDamage[i], damageField.getInt(probe));
                    } catch (Throwable t) { /* esse bloco não desgasta */ }
                }
            }
            StringBuilder ss = new StringBuilder(), hh = new StringBuilder();
            for (int b = 1; b < 256; b++) {
                yy blk = yy.k[b];
                if (blk == null) continue;
                float s = it.a(new dk(i, 1, 0), blk);
                if (s != 1.0f) ss.append(ss.length() == 0 ? "" : ", ").append("(").append(b).append(", ").append(s).append(")");
                if (it.a(blk)) hh.append(hh.length() == 0 ? "" : ", ").append(b);
            }
            if (ss.length() > 0) { strength.append(firstS ? "" : ", ").append("(").append(i).append(", &[").append(ss).append("])"); firstS = false; }
            if (hh.length() > 0) { harvest.append(firstH ? "" : ", ").append("(").append(i).append(", &[").append(hh).append("])"); firstH = false; }
        }
        emit(out, "ITEM_MAX_DAMAGE", "u16", maxDamage);
        emit(out, "ITEM_BREAK_DAMAGE", "u8", breakDamage);
        out.println(strength.append("];"));
        out.println(harvest.append("];"));

        // comida (agu): (id, fome que enche, modificador de saciedade, sempre comestível)
        StringBuilder food = new StringBuilder("pub const FOOD: &[(u16, u8, f32, bool)] = &[");
        boolean firstF = true;
        Field alwaysEdible = agu.class.getDeclaredField("bT");
        alwaysEdible.setAccessible(true);
        for (int i = 256; i < n; i++) {
            if (acy.d[r(i)] instanceof agu) {
                agu a = (agu) acy.d[r(i)];
                food.append(firstF ? "" : ", ").append("(").append(i).append(", ").append(a.o()).append(", ").append(a.p()).append(", ").append(alwaysEdible.getBoolean(a)).append(")");
                firstF = false;
            }
        }
        out.println(food.append("];"));

        // drops: -1 = nada, -2 = aleatório (tratar à mão)
        int[] dropId = new int[256], dropCount = new int[256];
        StringBuilder random = new StringBuilder();
        for (int id = 1; id < 256; id++) {
            yy b = yy.k[id];
            if (b == null) { dropId[id] = -1; continue; }
            int firstId = Integer.MIN_VALUE, firstCount = Integer.MIN_VALUE;
            boolean varies = false;
            for (int meta = 0; meta < 1; meta++) {
                for (int s = 0; s < 400; s++) {
                    Random r = new Random(s * 7919L + id);
                    int did = b.a(meta, r, 0);
                    int cnt = b.a(r);
                    if (firstId == Integer.MIN_VALUE) { firstId = did; firstCount = cnt; }
                    else if (did != firstId || cnt != firstCount) varies = true;
                }
            }
            if (varies) { dropId[id] = -2; random.append(id).append(' '); }
            else { dropId[id] = firstId <= 0 ? -1 : firstId; dropCount[id] = firstCount; }
        }
        emit(out, "DROP_ID", "i16", dropId);
        emit(out, "DROP_COUNT", "u8", dropCount);
        System.err.println("drops aleatórios (ids): " + random);
        out.close();
    }

    static void emit(PrintWriter out, String name, String type, int[] v) {
        StringBuilder sb = new StringBuilder("pub const " + name + ": [" + type + "; " + v.length + "] = [");
        for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ", ").append(v[i]);
        out.println(sb.append("];"));
    }

    static void emitBool(PrintWriter out, String name, boolean[] v) {
        StringBuilder sb = new StringBuilder("pub const " + name + ": [bool; " + v.length + "] = [");
        for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ", ").append(v[i]);
        out.println(sb.append("];"));
    }
}

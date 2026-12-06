import java.io.PrintWriter;
import java.lang.reflect.Method;

/**
 * Exporta o que depende do metadado do bloco (mcr-v1_0/src/meta_data.rs), chamando o jogo original:
 *  - TEX_META: a textura (índice em terrain.png) de cada face por metadado, yy.a(face, meta), só para blocos em que varia;
 *    ordem das faces: topo, base, norte(-z), sul(+z), oeste(-x), leste(+x);
 *  - PLACE_META: o metadado ao colocar o item de dano d (acy.b(d) do ItemBlock);
 *  - DROP_DAMAGE: o dano do item que o bloco solta com esse metadado (yy.a(meta)).
 */
public class MetaDataOracle {
    // faces do jogo: 0 base, 1 topo, 2 norte (-z), 3 sul (+z), 4 oeste (-x), 5 leste (+x)
    static final int[] OUR_ORDER = { 1, 0, 2, 3, 4, 5 };

    static Method damageMethod(Class<?> c) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod("a", int.class);
                if (m.getReturnType() == int.class) { m.setAccessible(true); return m; }
            } catch (NoSuchMethodException e) { /* sobe */ }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        Object init = yy.k;
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/MetaDataOracle.java a partir do jogo original. Não edite à mão.");
        out.println("//! Texturas, metadado ao colocar e dano dos drops por metadado de bloco do 1.0.");
        out.println();
        StringBuilder tex = new StringBuilder("pub const TEX_META: &[(u8, [[u8; 16]; 6])] = &[");
        StringBuilder place = new StringBuilder("pub const PLACE_META: &[(u8, [u8; 16])] = &[");
        StringBuilder drop = new StringBuilder("pub const DROP_DAMAGE: &[(u8, [u8; 16])] = &[");
        boolean ft = true, fp = true, fd = true;
        for (int id = 1; id < 256; id++) {
            yy b = yy.k[id];
            if (b == null) continue;
            int[][] t = new int[6][16];
            boolean varies = false;
            for (int f = 0; f < 6; f++) {
                for (int m = 0; m < 16; m++) {
                    try { t[f][m] = b.a(OUR_ORDER[f], m); } catch (Throwable e) { t[f][m] = t[f][0]; }
                    if (t[f][m] != t[f][0]) varies = true;
                }
            }
            if (varies) {
                tex.append(ft ? "" : ", ").append("(").append(id).append(", [");
                for (int f = 0; f < 6; f++) {
                    tex.append(f == 0 ? "[" : ", [");
                    for (int m = 0; m < 16; m++) tex.append(m == 0 ? "" : ", ").append(t[f][m] & 255);
                    tex.append("]");
                }
                tex.append("])");
                ft = false;
            }
            acy item = acy.d[id];
            if (item != null) {
                int[] pm = new int[16];
                boolean any = false;
                for (int d = 0; d < 16; d++) {
                    try { pm[d] = item.b(d); } catch (Throwable e) { pm[d] = 0; }
                    if (pm[d] != 0) any = true;
                }
                if (any) {
                    place.append(fp ? "" : ", ").append("(").append(id).append(", [");
                    for (int d = 0; d < 16; d++) place.append(d == 0 ? "" : ", ").append(pm[d] & 255);
                    place.append("])");
                    fp = false;
                }
            }
            Method dm = damageMethod(b.getClass());
            if (dm != null) {
                int[] dd = new int[16];
                boolean any = false;
                for (int m = 0; m < 16; m++) {
                    try { dd[m] = (Integer) dm.invoke(b, m); } catch (Throwable e) { dd[m] = 0; }
                    if (dd[m] != 0) any = true;
                }
                if (any) {
                    drop.append(fd ? "" : ", ").append("(").append(id).append(", [");
                    for (int m = 0; m < 16; m++) drop.append(m == 0 ? "" : ", ").append(dd[m] & 255);
                    drop.append("])");
                    fd = false;
                }
            }
        }
        StringBuilder faces = new StringBuilder("pub const FACE_TILES: [[u8; 6]; 256] = [");
        for (int id = 0; id < 256; id++) {
            faces.append(id == 0 ? "[" : ", [");
            for (int f = 0; f < 6; f++) {
                int v = 0;
                try { if (yy.k[id] != null) v = yy.k[id].a(OUR_ORDER[f], 0) & 255; } catch (Throwable e) { v = 0; }
                faces.append(f == 0 ? "" : ", ").append(v);
            }
            faces.append("]");
        }
        // som de cada bloco (yy.bX): índice nos tipos de yy.b..yy.j
        wu[] types = { yy.b, yy.c, yy.d, yy.e, yy.f, yy.g, yy.h, yy.i, yy.j };
        StringBuilder snd = new StringBuilder("pub const SOUND_TYPE: [u8; 256] = [");
        for (int id = 0; id < 256; id++) {
            int t = 0;
            if (yy.k[id] != null) for (int i = 0; i < types.length; i++) if (yy.k[id].bX == types[i]) t = i;
            snd.append(id == 0 ? "" : ", ").append(t);
        }
        out.println(snd.append("];"));
        // blocos que sorteiam tiques (yy.l)
        StringBuilder rt = new StringBuilder("pub const RANDOM_TICK: [bool; 256] = [");
        for (int id = 0; id < 256; id++) rt.append(id == 0 ? "" : ", ").append(yy.l[id]);
        out.println(rt.append("];"));
        out.println(faces.append("];"));
        out.println(tex.append("];"));
        out.println(place.append("];"));
        out.println(drop.append("];"));
        out.close();
    }
}

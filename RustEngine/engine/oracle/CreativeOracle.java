import java.io.PrintWriter;

/**
 * Exporta a lista de itens do criativo do 1.0 (afp, a tela aec) para mcr-v1_0/src/creative_data.rs: os blocos na ordem do original com o
 * subtipo, depois todos os itens (acy.d[256..]) menos acy.br, depois os corantes 1 a 15.
 */
public class CreativeOracle {
    public static void main(String[] args) throws Exception {
        Object init = yy.k;
        yy[] list = new yy[]{
            yy.w,
            yy.t,
            yy.aw,
            yy.G,
            yy.H,
            yy.I,
            yy.N,
            yy.aN,
            yy.bm,
            yy.bm,
            yy.bm,
            yy.aW,
            yy.ax,
            yy.ah,
            yy.ai,
            yy.z,
            yy.O,
            yy.al,
            yy.ao,
            yy.ak,
            yy.ak,
            yy.ak,
            yy.ak,
            yy.ak,
            yy.ak,
            yy.ap,
            yy.bb,
            yy.bc,
            yy.bd,
            yy.J,
            yy.J,
            yy.J,
            yy.K,
            yy.K,
            yy.K,
            yy.v,
            yy.u,
            yy.E,
            yy.Q,
            yy.F,
            yy.W,
            yy.x,
            yy.y,
            yy.y,
            yy.y,
            yy.Y,
            yy.L,
            yy.aT,
            yy.aU,
            yy.ad,
            yy.ae,
            yy.af,
            yy.ag,
            yy.aV,
            yy.br,
            yy.ba,
            yy.bf,
            yy.bu,
            yy.bp,
            yy.bq,
            yy.bA,
            yy.bB,
            yy.bC,
            yy.bJ,
            yy.by,
            yy.bz,
            yy.X,
            yy.X,
            yy.au,
            yy.ay,
            yy.M,
            yy.am,
            yy.an,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.ab,
            yy.P,
            yy.aB,
            yy.R,
            yy.aY,
            yy.V,
            yy.Z,
            yy.aZ,
            yy.bv,
            yy.aF,
            yy.aG,
            yy.T,
            yy.U,
            yy.aq,
            yy.at,
            yy.aH,
            yy.bw,
            yy.bx,
            yy.aJ,
            yy.aK,
            yy.aM,
            yy.aQ,
            yy.aR,
            yy.bk,
            yy.bE,
        };
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/CreativeOracle.java a partir de afp do jogo original. Não edite à mão.");
        out.println();
        out.println("/// (id, dano) na ordem da tela do criativo.");
        out.println("pub const CREATIVE_ITEMS: &[(u16, u16)] = &[");
        int cloth = 0, tallgrass = 0, wood = 0, slab = 0, sap = 0, leaves = 0, stonebrick = 0, k = 1;
        for (yy b : list) {
            int d = 0;
            if (b == yy.ab) d = cloth++;
            else if (b == yy.ak) d = tallgrass++;
            else if (b == yy.J) d = wood++;
            else if (b == yy.y) d = slab++;
            else if (b == yy.bm) d = stonebrick++;
            else if (b == yy.X) d = k++;
            else if (b == yy.K) d = leaves++;
            out.println("    (" + b.bM + ", " + d + "),");
        }
        for (int i = 256; i < acy.d.length; i++) {
            if (acy.d[i] != null && acy.d[i].bM != acy.br.bM) out.println("    (" + acy.d[i].bM + ", 0),");
        }
        for (int i = 1; i < 16; i++) out.println("    (" + acy.aV.bM + ", " + i + "),");
        out.println("];");
        out.close();
    }
}

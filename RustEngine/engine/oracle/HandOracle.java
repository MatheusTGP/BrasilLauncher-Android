import java.io.PrintWriter;

/** Lista os itens que o jogo desenha "inteiros em 3D" na mão (acy.b(): ferramentas, espadas, arco...): giram 180° na mão. */
public class HandOracle {
    public static void main(String[] args) throws Exception {
        Object init = yy.k;
        PrintWriter out = new PrintWriter(args[0], "UTF-8");
        out.println("// GERADO por oracle/HandOracle.java a partir de acy.b() do jogo original. Não edite à mão.");
        out.println();
        out.println("/// Itens que na mão ficam virados 180° (`acy.b()`).");
        out.println("pub const FULL_3D: &[u16] = &[");
        for (int id = 256; id < 512; id++) {
            if (acy.d[id] != null && acy.d[id].b()) out.println("    " + id + ",");
        }
        out.println("];");
        out.close();
    }
}

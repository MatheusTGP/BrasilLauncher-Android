package com.matheustgp.cosmetics;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Carrega um cosmético pelo id: primeiro da pasta do launcher (para itens novos sem trocar o agente), depois do jar. */
final class Models {
    private Models() {
    }

    static BBModel load(String id, File dir) {
        if (id == null || id.isEmpty() || "nenhum".equals(id)) return null;
        if (!id.matches("[a-z0-9_]+")) {
            Log.info("id de cosmético inválido: " + id);
            return null;
        }
        try {
            InputStream in = null;
            if (dir != null) {
                File f = new File(dir, id + ".bbmodel");
                if (f.isFile()) in = new FileInputStream(f);
            }
            if (in == null) in = Models.class.getResourceAsStream("/modelos/" + id + ".bbmodel");
            if (in == null) {
                Log.info("cosmético não encontrado: " + id);
                return null;
            }
            try (InputStream s = in) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = s.read(buf)) > 0) out.write(buf, 0, n);
                return new BBModel(id, new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.error("modelo " + id + " com problema", t);
            return null;
        }
    }
}

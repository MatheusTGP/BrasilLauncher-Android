package com.matheustgp.cosmetics;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Tabela de nomes de um namespace: nome real (Mojang) -> nome em tempo de execução.
 * Arquivos em /nomes/*.map, gerados por tools/gerar_nomes.py a partir dos mapeamentos oficiais.
 * Linhas: {@code C <classe>  <runtime>}, {@code M <dono> <nome> <desc> <runtime>}, {@code F <dono> <nome> <runtime>}.
 * O que não estiver na tabela fica com o próprio nome (é o caso de tudo na 26.x).
 */
final class Names {
    final String id;
    private final Map<String, String> classes = new HashMap<>();
    private final Map<String, String> members = new HashMap<>();

    private Names(String id) {
        this.id = id;
    }

    static Names identity(String id) {
        return new Names(id);
    }

    static Names load(String id) throws Exception {
        Names n = new Names(id);
        InputStream in = Names.class.getResourceAsStream("/nomes/" + id + ".map");
        if (in == null) throw new IllegalStateException("tabela de nomes ausente: " + id);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split(" ");
                if (p.length < 3) continue;
                switch (p[0]) {
                    case "C": n.classes.put(p[1], p[2]); break;
                    case "M": n.members.put(p[1] + "." + p[2] + p[3], p[4]); break;
                    case "F": n.members.put(p[1] + "." + p[2], p[3]); break;
                    default: break;
                }
            }
        }
        return n;
    }

    /** Nome interno (com /) da classe em tempo de execução. */
    String cls(String named) {
        String v = classes.get(named);
        return v != null ? v : named;
    }

    String method(String owner, String name, String desc) {
        String v = members.get(owner + "." + name + desc);
        return v != null ? v : name;
    }

    String field(String owner, String name) {
        String v = members.get(owner + "." + name);
        return v != null ? v : name;
    }

    /** Troca os nomes de classe dentro de um descritor. */
    String desc(String namedDesc) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < namedDesc.length()) {
            char c = namedDesc.charAt(i);
            if (c == 'L') {
                int end = namedDesc.indexOf(';', i);
                sb.append('L').append(cls(namedDesc.substring(i + 1, end))).append(';');
                i = end + 1;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return id;
    }
}

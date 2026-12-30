package com.matheustgp.cosmetics;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tabela de nomes de um namespace: nome real (Mojang) -> nome em tempo de execução.
 * Tabelas em /nomes/&lt;versão&gt;.map (uma por versão, com todos os namespaces), geradas por tools/gerar_nomes.py.
 * O que não estiver na tabela fica com o próprio nome (é o caso de tudo na 26.x e no Forge/NeoForge 1.20.5+).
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

    /**
     * Lê /nomes/&lt;versão&gt;.map. Primeira linha: {@code NS <namespace> <namespace>...}; depois
     * {@code C <classe> <nome em cada namespace>}, {@code M <dono> <nome> <desc> <nomes>}, {@code F <dono> <nome> <nomes>}.
     * Devolve null se a versão não tiver tabela.
     */
    static List<Names> loadTable(String version) throws Exception {
        InputStream in = Names.class.getResourceAsStream("/nomes/" + version + ".map");
        if (in == null) return null;
        List<Names> list = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split(" ");
                if (p.length < 2) continue;
                if (p[0].equals("NS")) {
                    for (int i = 1; i < p.length; i++) list.add(new Names(version + "-" + p[i]));
                    continue;
                }
                int k = list.size();
                switch (p[0]) {
                    case "C":
                        for (int i = 0; i < k; i++) list.get(i).classes.put(p[1], p[2 + i]);
                        break;
                    case "M":
                        for (int i = 0; i < k; i++) list.get(i).members.put(p[1] + "." + p[2] + p[3], p[4 + i]);
                        break;
                    case "F":
                        for (int i = 0; i < k; i++) list.get(i).members.put(p[1] + "." + p[2], p[3 + i]);
                        break;
                    default: break;
                }
            }
        }
        return list;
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

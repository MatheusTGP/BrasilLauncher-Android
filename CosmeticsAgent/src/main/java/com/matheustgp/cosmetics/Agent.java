package com.matheustgp.cosmetics;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.util.Properties;

/**
 * Agente Java dos cosméticos do BrasilLauncher (chapéus e pets), sem modloader.
 *
 * O launcher passa {@code -javaagent:BrasilCosmetics.jar=<arquivo .properties>}. O arquivo diz a versão do
 * Minecraft e os cosméticos escolhidos. O agente:
 * <ol>
 *   <li>carrega os modelos (.bbmodel do Blockbench, dentro do jar ou numa pasta);</li>
 *   <li>registra um {@link java.lang.instrument.ClassFileTransformer} que, quando a classe LivingEntityRenderer
 *   do jogo é carregada, insere uma chamada logo antes do último {@code popPose()} do método que desenha a
 *   entidade (ali o PoseStack ainda está no espaço do modelo, o mesmo que as camadas usam);</li>
 *   <li>deixa o objeto da chamada em {@code System.getProperties()}: o código inserido só usa classes do JDK
 *   ({@code Properties.get} + {@code Consumer.accept}), então funciona igual no vanilla, no Fabric (Knot) e no
 *   Forge/NeoForge (ModLauncher), onde a classe do jogo está num class loader que não enxerga o agente.</li>
 * </ol>
 * Tudo que é do Minecraft é acessado por reflexão, com os nomes da versão (ofuscados, SRG, intermediary ou os
 * nomes reais da 26.x). Qualquer erro desliga os cosméticos e o jogo segue normal.
 */
public final class Agent {
    static final String HOOK_KEY = "brasilcosmetics.hook";
    static Instrumentation instrumentation;

    private Agent() {
    }

    public static void premain(String args, Instrumentation inst) {
        try {
            start(args, inst);
        } catch (Throwable t) {
            Log.error("não iniciou; o jogo segue sem cosméticos", t);
        }
    }

    public static void agentmain(String args, Instrumentation inst) {
        premain(args, inst);
    }

    private static void start(String args, Instrumentation inst) throws Exception {
        instrumentation = inst;
        Properties cfg = new Properties();
        if (args != null && !args.isEmpty()) {
            try (InputStream in = new FileInputStream(args)) {
                cfg.load(in);
            }
        }
        String mc = cfg.getProperty("mc", "");
        GameVersion version = GameVersion.of(mc);
        if (version == null) {
            Log.info("versão " + mc + " ainda sem suporte; nada a fazer");
            return;
        }
        File dir = cfg.getProperty("pasta") != null ? new File(cfg.getProperty("pasta")) : null;
        java.util.List<Cosmetics.Worn> worn = new java.util.ArrayList<>();
        BBModel pet = null;
        for (Cosmetics.Slot slot : Cosmetics.Slot.values()) {
            BBModel m = Models.load(cfg.getProperty(slot.key), dir);
            if (m == null) continue;
            if (slot == Cosmetics.Slot.PET) pet = m;
            else worn.add(new Cosmetics.Worn(slot, m));
        }
        Cosmetics cosmetics = new Cosmetics(worn, pet);
        if (cosmetics.isEmpty()) {
            Log.info("nenhum cosmético escolhido");
            return;
        }
        Hook hook = new Hook(version, cosmetics);
        System.getProperties().put(HOOK_KEY, hook);
        inst.addTransformer(new RenderPatcher(version, hook));
        Log.info("pronto para " + mc + " (" + cosmetics + ")");
    }
}

package com.matheustgp.cosmetics;

import com.matheustgp.cosmetics.GameVersion.Target;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;

/**
 * Insere, antes do último {@code poseStack.popPose()} do método que desenha a entidade, o equivalente a:
 * <pre>((Consumer) System.getProperties().get("brasilcosmetics.hook")).accept(new Object[]{this, entidade, ...});</pre>
 * Só usa classes do JDK, então não importa em que class loader o jogo está. Não cria desvios no código
 * (sem if), por isso os stack map frames existentes continuam válidos e basta recalcular o tamanho da pilha.
 */
final class RenderPatcher implements ClassFileTransformer {
    private final GameVersion version;
    private final Hook hook;
    private final Map<String, Target> byClass = new HashMap<>();

    RenderPatcher(GameVersion version, Hook hook) {
        this.version = version;
        this.hook = hook;
        for (Target t : version.targets()) byClass.put(t.owner, t);
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain pd, byte[] bytes) {
        if (className == null) return null;
        Target t = byClass.get(className);
        if (t == null) return null;
        try {
            ClassReader cr = new ClassReader(bytes);
            ClassNode cn = new ClassNode();
            cr.accept(cn, 0);
            boolean patched = false;
            for (MethodNode mn : cn.methods) {
                if (mn.name.equals(t.method) && mn.desc.equals(t.desc)) {
                    patched |= patch(mn, t);
                }
            }
            if (!patched) {
                Log.info("ponto de injeção não encontrado em " + className + " (" + t.names + ")");
                return null;
            }
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cn.accept(cw);
            hook.setNames(t.names);
            Log.info("LivingEntityRenderer alterado (" + t.names + ")");
            return cw.toByteArray();
        } catch (Throwable e) {
            Log.error("falha ao alterar " + className, e);
            return null;
        }
    }

    private boolean patch(MethodNode mn, Target t) {
        MethodInsnNode lastPop = null;
        for (AbstractInsnNode n = mn.instructions.getFirst(); n != null; n = n.getNext()) {
            if (n instanceof MethodInsnNode) {
                MethodInsnNode m = (MethodInsnNode) n;
                if (m.owner.equals(t.popOwner) && m.name.equals(t.popName) && m.desc.equals("()V")) lastPop = m;
            }
        }
        if (lastPop == null) return false;
        // Entra antes do ALOAD que empilha o PoseStack do popPose (e depois de rótulos/frames), para que os desvios
        // que pulam para ali (fim do laço das camadas) também passem pela chamada.
        AbstractInsnNode anchor = lastPop.getPrevious();
        if (!(anchor instanceof VarInsnNode) || anchor.getOpcode() != Opcodes.ALOAD) anchor = lastPop;

        int[] args;
        if (version.kind == GameVersion.Kind.V1_20_1) {
            // render(T entity, float yaw, float partialTick, PoseStack, MultiBufferSource, int light)
            args = new int[]{0, 1, 4, 5, -6, -3};
        } else {
            // submit(S state, PoseStack, SubmitNodeCollector, CameraRenderState)
            args = new int[]{0, 1, 2, 3};
        }
        InsnList code = new InsnList();
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/System", "getProperties", "()Ljava/util/Properties;", false));
        code.add(new LdcInsnNode(Agent.HOOK_KEY));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/util/Hashtable", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false));
        code.add(new TypeInsnNode(Opcodes.CHECKCAST, "java/util/function/Consumer"));
        code.add(new IntInsnNode(Opcodes.BIPUSH, args.length));
        code.add(new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/Object"));
        for (int i = 0; i < args.length; i++) {
            code.add(new InsnNode(Opcodes.DUP));
            code.add(new IntInsnNode(Opcodes.BIPUSH, i));
            int a = args[i];
            if (a == -6) { // int light (slot 6)
                code.add(new VarInsnNode(Opcodes.ILOAD, 6));
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false));
            } else if (a == -3) { // float partialTick (slot 3)
                code.add(new VarInsnNode(Opcodes.FLOAD, 3));
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Float", "valueOf", "(F)Ljava/lang/Float;", false));
            } else {
                code.add(new VarInsnNode(Opcodes.ALOAD, a));
            }
            code.add(new InsnNode(Opcodes.AASTORE));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true));
        mn.instructions.insertBefore(anchor, code);
        return true;
    }
}

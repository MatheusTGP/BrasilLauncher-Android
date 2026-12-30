package com.matheustgp.cosmetics;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Desenho direto num MultiBufferSource, da 1.17 até a 1.21.8.
 *
 * <ul>
 *   <li>1.17 a 1.21.1 ({@link GameVersion.Kind#CLASSIC}): LivingEntityRenderer.render(entidade, yaw, partialTick,
 *   PoseStack, MultiBufferSource, luz). Argumentos: {renderer, entidade, PoseStack, MultiBufferSource, luz}.</li>
 *   <li>1.21.2 a 1.21.8 ({@link GameVersion.Kind#STATE}): render(estado, PoseStack, MultiBufferSource, luz). O jogo
 *   copia a entidade para um "estado" antes; o jogador é reconhecido pelo id do estado.
 *   Argumentos: {renderer, estado, PoseStack, MultiBufferSource, luz}.</li>
 * </ul>
 * Pega getBuffer(entityCutoutNoCull(textura)) e manda os vértices como as camadas do jogo.
 */
final class RenderBuffered implements Hook.Renderer {
    private static final String MC = "net/minecraft/client/Minecraft";
    private static final String PS = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String POSE = "com/mojang/blaze3d/vertex/PoseStack$Pose";
    private static final String STATE = "net/minecraft/client/renderer/entity/state/";
    private static final String ITEM = "net/minecraft/world/item/ItemStack";

    private final boolean stateMode;
    private final Cosmetics cos;
    private final Textures textures;
    private final Vertices vertices;
    private final PoseMatrix.Reader matrices;
    private final Method getInstance, getBuffer, push, pop, last, translateAndRotate, getModel, root, stackIsEmpty;
    private final Field player;
    private final Field[] parts;
    private final Class<?> humanoidModel;
    private final int noOverlay;
    // modo entidade
    private final Method isInvisible, getItemBySlot;
    private final Field headSlot;
    // modo estado
    private final Method getId, itemStateIsEmpty;
    private final Class<?> playerState, humanoidState;
    private final Field stateId, stateInvisible, headItemStack, headItemState, wornHeadType, headEquipment;

    RenderBuffered(Ref r, Cosmetics cos, boolean stateMode) throws Exception {
        this.cos = cos;
        this.stateMode = stateMode;
        textures = new Textures(r);
        vertices = new Vertices(r);
        matrices = new PoseMatrix.Reader(r);
        getInstance = r.method(MC, "getInstance", "()L" + MC + ";");
        player = r.field(MC, "player");
        String rt = textures.renderTypeClass().equals(r.clsOpt("net/minecraft/client/renderer/RenderType"))
                ? "net/minecraft/client/renderer/RenderType" : "net/minecraft/client/renderer/rendertype/RenderType";
        getBuffer = r.method("net/minecraft/client/renderer/MultiBufferSource", "getBuffer",
                "(L" + rt + ";)Lcom/mojang/blaze3d/vertex/VertexConsumer;");
        push = r.method(PS, "pushPose", "()V");
        pop = r.method(PS, "popPose", "()V");
        last = r.method(PS, "last", "()L" + POSE + ";");
        humanoidModel = r.cls("net/minecraft/client/model/HumanoidModel");
        parts = Parts.fields(r);
        translateAndRotate = r.method("net/minecraft/client/model/geom/ModelPart", "translateAndRotate", "(L" + PS + ";)V");
        // 1.21.2+: o modelo tem uma raiz com transformação própria (Model.root)
        root = stateMode ? r.methodOpt("net/minecraft/client/model/Model", "root",
                "()Lnet/minecraft/client/model/geom/ModelPart;") : null;
        getModel = Ref.first("getModel",
                r.methodOpt("net/minecraft/client/renderer/entity/LivingEntityRenderer", "getModel",
                        "()Lnet/minecraft/client/model/EntityModel;"),
                r.methodOpt("net/minecraft/client/renderer/entity/RenderLayerParent", "getModel",
                        "()Lnet/minecraft/client/model/EntityModel;"));
        stackIsEmpty = r.method(ITEM, "isEmpty", "()Z");
        Field nf = r.fieldOpt("net/minecraft/client/renderer/texture/OverlayTexture", "NO_OVERLAY");
        noOverlay = nf != null ? nf.getInt(null) : 10 << 16;

        if (!stateMode) {
            isInvisible = r.method("net/minecraft/world/entity/Entity", "isInvisible", "()Z");
            getItemBySlot = r.method("net/minecraft/world/entity/LivingEntity", "getItemBySlot",
                    "(Lnet/minecraft/world/entity/EquipmentSlot;)L" + ITEM + ";");
            headSlot = r.field("net/minecraft/world/entity/EquipmentSlot", "HEAD");
            getId = itemStateIsEmpty = null;
            playerState = humanoidState = null;
            stateId = stateInvisible = headItemStack = headItemState = wornHeadType = headEquipment = null;
        } else {
            isInvisible = getItemBySlot = null;
            headSlot = null;
            getId = r.method("net/minecraft/world/entity/Entity", "getId", "()I");
            playerState = r.cls(STATE + "PlayerRenderState");
            humanoidState = r.cls(STATE + "HumanoidRenderState");
            stateId = r.field(STATE + "PlayerRenderState", "id");
            stateInvisible = r.field(STATE + "EntityRenderState", "isInvisible");
            // 1.21.2-1.21.3: headItem é ItemStack; 1.21.4+: headItem é ItemStackRenderState, mais wornHeadType e o
            // capacete em HumanoidRenderState.headEquipment
            Field hi = r.fieldOpt(STATE + "LivingEntityRenderState", "headItem");
            Class<?> itemState = r.clsOpt("net/minecraft/client/renderer/item/ItemStackRenderState");
            if (hi != null && itemState != null && hi.getType() == itemState) {
                headItemState = hi;
                headItemStack = null;
                itemStateIsEmpty = r.method("net/minecraft/client/renderer/item/ItemStackRenderState", "isEmpty", "()Z");
            } else {
                headItemState = null;
                headItemStack = hi;
                itemStateIsEmpty = null;
            }
            wornHeadType = r.fieldOpt(STATE + "LivingEntityRenderState", "wornHeadType");
            headEquipment = r.fieldOpt(STATE + "HumanoidRenderState", "headEquipment");
        }
    }

    @Override
    public void render(Object[] a) throws Throwable {
        Object renderer = a[0], subject = a[1], ps = a[2], buffers = a[3];
        int light = (Integer) a[4];
        Object mc = getInstance.invoke(null);
        Object self = player.get(mc);
        if (self == null) return;
        boolean helmet;
        if (stateMode) {
            if (!playerState.isInstance(subject) || stateId.getInt(subject) != (Integer) getId.invoke(self)
                    || stateInvisible.getBoolean(subject)) return;
            helmet = hasHeadItem(subject);
        } else {
            if (subject != self || (Boolean) isInvisible.invoke(subject)) return;
            helmet = !(Boolean) stackIsEmpty.invoke(getItemBySlot.invoke(subject, headSlot.get(null)));
        }
        float t = cos.seconds();
        if (!cos.worn.isEmpty()) {
            Object model = getModel.invoke(renderer);
            if (humanoidModel.isInstance(model)) {
                boolean slim = cos.wears(Cosmetics.Part.RIGHT_ARM) && Parts.isSlim(model, humanoidModel);
                for (Cosmetics.Worn w : cos.worn) {
                    if (helmet && w.slot.part == Cosmetics.Part.HEAD) continue;
                    push.invoke(ps);
                    try {
                        if (root != null) translateAndRotate.invoke(root.invoke(model), ps);
                        translateAndRotate.invoke(parts[w.slot.part.ordinal()].get(model), ps);
                        draw(w.model, cos.base(w.slot.part, slim), cos.animator(w.slot, t), ps, buffers, light);
                    } finally {
                        pop.invoke(ps);
                    }
                }
            }
        }
        if (cos.pet != null) draw(cos.pet, cos.petBase(t), cos.petAnimator(t), ps, buffers, light);
    }

    private boolean hasHeadItem(Object state) throws Exception {
        if (headItemStack != null) {
            Object s = headItemStack.get(state);
            if (s != null && !(Boolean) stackIsEmpty.invoke(s)) return true;
        }
        if (headItemState != null) {
            Object s = headItemState.get(state);
            if (s != null && !(Boolean) itemStateIsEmpty.invoke(s)) return true;
        }
        if (wornHeadType != null && wornHeadType.get(state) != null) return true;
        if (headEquipment != null && humanoidState.isInstance(state)) {
            Object s = headEquipment.get(state);
            if (s != null && !(Boolean) stackIsEmpty.invoke(s)) return true;
        }
        return false;
    }

    private void draw(BBModel model, Mat4 base, BBModel.Animator anim, Object ps, Object buffers, int light)
            throws Throwable {
        Object vc = getBuffer.invoke(buffers, textures.renderType(model));
        PoseMatrix m = matrices.read(last.invoke(ps));
        vertices.emit(model, base, anim, m, vc, noOverlay, light);
    }
}

package com.matheustgp.cosmetics;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Desenho da 1.21.9 em diante, incluindo a 26.x (LivingEntityRenderer.submit). Argumentos: {renderer, estado,
 * PoseStack, SubmitNodeCollector}. Nessas versões nada é desenhado na hora: cada camada "envia" o que quer
 * desenhar. O cosmético vai por submitCustomGeometry com um CustomGeometryRenderer feito por Proxy, que recebe a
 * pose copiada e o VertexConsumer na hora de desenhar.
 */
final class RenderSubmit implements Hook.Renderer {
    private static final String MC = "net/minecraft/client/Minecraft";
    private static final String PS = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String STATE = "net/minecraft/client/renderer/entity/state/";
    private static final String AVATAR = STATE + "AvatarRenderState";
    private static final String ITEM_STATE = "net/minecraft/client/renderer/item/ItemStackRenderState";

    private final Cosmetics cos;
    private final ClassLoader loader;
    private final Textures textures;
    private final Vertices vertices;
    private final PoseMatrix.Reader matrices;
    private final Method getInstance, getId, getModel, root, translateAndRotate, push, pop, submitCustomGeometry,
            itemIsEmpty, stackIsEmpty;
    private final Field player, avatarId, invisible, lightCoords, headItem, wornHeadType, headEquipment;
    private final Field[] parts;
    private final Class<?> avatarState, humanoidState, humanoidModel, geometryRenderer;
    private final int noOverlay;
    private volatile boolean drawFailed;

    RenderSubmit(Ref r, Cosmetics cos) throws Exception {
        this.cos = cos;
        textures = new Textures(r);
        vertices = new Vertices(r);
        matrices = new PoseMatrix.Reader(r);
        getInstance = r.method(MC, "getInstance", "()L" + MC + ";");
        loader = getInstance.getDeclaringClass().getClassLoader();
        player = r.field(MC, "player");
        getId = r.method("net/minecraft/world/entity/Entity", "getId", "()I");
        avatarState = r.cls(AVATAR);
        avatarId = r.field(AVATAR, "id");
        invisible = r.field(STATE + "EntityRenderState", "isInvisible");
        lightCoords = r.field(STATE + "EntityRenderState", "lightCoords");
        headItem = r.fieldOpt(STATE + "LivingEntityRenderState", "headItem");
        wornHeadType = r.fieldOpt(STATE + "LivingEntityRenderState", "wornHeadType");
        itemIsEmpty = r.methodOpt(ITEM_STATE, "isEmpty", "()Z");
        humanoidState = r.clsOpt(STATE + "HumanoidRenderState");
        headEquipment = r.fieldOpt(STATE + "HumanoidRenderState", "headEquipment");
        stackIsEmpty = r.method("net/minecraft/world/item/ItemStack", "isEmpty", "()Z");
        getModel = r.method("net/minecraft/client/renderer/entity/LivingEntityRenderer", "getModel",
                "()Lnet/minecraft/client/model/EntityModel;");
        root = r.method("net/minecraft/client/model/Model", "root", "()Lnet/minecraft/client/model/geom/ModelPart;");
        humanoidModel = r.cls("net/minecraft/client/model/HumanoidModel");
        parts = Parts.fields(r);
        translateAndRotate = r.method("net/minecraft/client/model/geom/ModelPart", "translateAndRotate", "(L" + PS + ";)V");
        push = r.method(PS, "pushPose", "()V");
        pop = r.method(PS, "popPose", "()V");
        String geo = "net/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer";
        geometryRenderer = r.cls(geo);
        String rt = textures.renderTypeClass().equals(r.clsOpt("net/minecraft/client/renderer/RenderType"))
                ? "net/minecraft/client/renderer/RenderType" : "net/minecraft/client/renderer/rendertype/RenderType";
        submitCustomGeometry = r.method("net/minecraft/client/renderer/OrderedSubmitNodeCollector",
                "submitCustomGeometry", "(L" + PS + ";L" + rt + ";L" + geo + ";)V");
        Field nf = r.fieldOpt("net/minecraft/client/renderer/texture/OverlayTexture", "NO_OVERLAY");
        noOverlay = nf != null ? nf.getInt(null) : 10 << 16;
    }

    @Override
    public void render(Object[] a) throws Throwable {
        Object renderer = a[0], state = a[1], ps = a[2], collector = a[3];
        if (drawFailed || !avatarState.isInstance(state)) return;
        Object self = player.get(getInstance.invoke(null));
        if (self == null || avatarId.getInt(state) != (Integer) getId.invoke(self) || invisible.getBoolean(state)) return;
        int light = lightCoords.getInt(state);
        float t = cos.seconds();
        if (!cos.worn.isEmpty()) {
            Object model = getModel.invoke(renderer);
            if (humanoidModel.isInstance(model)) {
                boolean slim = cos.wears(Cosmetics.Part.RIGHT_ARM) && Parts.isSlim(model, humanoidModel);
                boolean helmet = cos.wears(Cosmetics.Part.HEAD) && hasHeadItem(state);
                for (Cosmetics.Worn w : cos.worn) {
                    if (helmet && w.slot.part == Cosmetics.Part.HEAD) continue;
                    push.invoke(ps);
                    try {
                        translateAndRotate.invoke(root.invoke(model), ps);
                        translateAndRotate.invoke(parts[w.slot.part.ordinal()].get(model), ps);
                        submit(w.model, cos.base(w.slot.part, slim), cos.animator(w.slot, t), ps, collector, light);
                    } finally {
                        pop.invoke(ps);
                    }
                }
            }
        }
        if (cos.pet != null) submit(cos.pet, cos.petBase(t), cos.petAnimator(t), ps, collector, light);
    }

    private boolean hasHeadItem(Object state) throws Exception {
        if (headItem != null && itemIsEmpty != null) {
            Object s = headItem.get(state);
            if (s != null && !(Boolean) itemIsEmpty.invoke(s)) return true;
        }
        if (wornHeadType != null && wornHeadType.get(state) != null) return true;
        if (headEquipment != null && humanoidState != null && humanoidState.isInstance(state)) {
            Object s = headEquipment.get(state);
            if (s != null && !(Boolean) stackIsEmpty.invoke(s)) return true;
        }
        return false;
    }

    private void submit(BBModel model, Mat4 base, BBModel.Animator anim, Object ps, Object collector, int light)
            throws Throwable {
        Object geometry = Proxy.newProxyInstance(loader, new Class<?>[]{geometryRenderer}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "hashCode": if (args == null) return System.identityHashCode(proxy); break;
                case "equals": if (args != null && args.length == 1) return proxy == args[0]; break;
                case "toString": if (args == null) return "BrasilCosmetics:" + model.name; break;
                default: break;
            }
            // O único método da interface (render(pose, vertexConsumer)); o nome muda com a ofuscação.
            // Roda depois, fora do Hook: um erro aqui não pode escapar (viraria crash do jogo).
            if (drawFailed || args == null || args.length != 2) return null;
            try {
                vertices.emit(model, base, anim, matrices.read(args[0]), args[1], noOverlay, light);
            } catch (Throwable e) {
                drawFailed = true;
                Log.error("falha ao desenhar " + model.name + "; cosméticos desligados", e);
            }
            return null;
        });
        submitCustomGeometry.invoke(collector, ps, textures.renderType(model), geometry);
    }
}

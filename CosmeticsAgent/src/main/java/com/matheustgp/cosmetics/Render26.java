package com.matheustgp.cosmetics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/**
 * Desenho na 26.x (LivingEntityRenderer.submit, sem ofuscação). Argumentos: {renderer, estado, PoseStack,
 * SubmitNodeCollector}. A 26.x não desenha na hora: cada camada "envia" o que quer desenhar. Aqui o cosmético
 * vai por submitCustomGeometry com um CustomGeometryRenderer feito por Proxy, que recebe a pose copiada e o
 * VertexConsumer na hora de desenhar. A textura entra no TextureManager como Base64TextureProvider2d (o PNG do
 * .bbmodel já é base64).
 */
final class Render26 implements Hook.Renderer {
    private static final String MC = "net/minecraft/client/Minecraft";
    private static final String PS = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String POSE = "com/mojang/blaze3d/vertex/PoseStack$Pose";
    private static final String ID = "net/minecraft/resources/Identifier";
    private static final String STATE = "net/minecraft/client/renderer/entity/state/LivingEntityRenderState";
    private static final String AVATAR = "net/minecraft/client/renderer/entity/state/AvatarRenderState";

    private final Cosmetics cos;
    private final ClassLoader loader;
    private final Method getInstance, getTextureManager, registerProvider, identifier, entityCutout, getId, getModel,
            root, translateAndRotate, push, pop, posePose, poseNormal, submitCustomGeometry, itemIsEmpty;
    private final Field player, avatarId, invisible, lightCoords, headItem, wornHeadType, head;
    private final Constructor<?> base64Provider;
    private final Class<?> avatarState, humanoidModel, geometryRenderer;
    private final MethodHandle addVertex;
    private final int noOverlay;
    private final Map<BBModel, Object> renderTypes = new HashMap<>();
    private volatile boolean drawFailed;

    Render26(Ref r, Cosmetics cos) throws Exception {
        this.cos = cos;
        getInstance = r.method(MC, "getInstance", "()L" + MC + ";");
        loader = getInstance.getDeclaringClass().getClassLoader();
        getTextureManager = r.method(MC, "getTextureManager", "()Lnet/minecraft/client/renderer/texture/TextureManager;");
        player = r.field(MC, "player");
        registerProvider = r.method("net/minecraft/client/renderer/texture/TextureManager", "registerProvider",
                "(L" + ID + ";Lnet/minecraft/client/renderer/texture/TextureProvider;)V");
        base64Provider = r.ctor("net/minecraft/client/renderer/texture/Base64TextureProvider2d", "(Ljava/lang/String;)V");
        identifier = r.method(ID, "fromNamespaceAndPath", "(Ljava/lang/String;Ljava/lang/String;)L" + ID + ";");
        entityCutout = r.method("net/minecraft/client/renderer/rendertype/RenderTypes", "entityCutout",
                "(L" + ID + ";)Lnet/minecraft/client/renderer/rendertype/RenderType;");
        getId = r.method("net/minecraft/world/entity/Entity", "getId", "()I");
        avatarState = r.cls(AVATAR);
        avatarId = r.field(AVATAR, "id");
        invisible = r.field("net/minecraft/client/renderer/entity/state/EntityRenderState", "isInvisible");
        lightCoords = r.field("net/minecraft/client/renderer/entity/state/EntityRenderState", "lightCoords");
        headItem = r.field(STATE, "headItem");
        wornHeadType = r.field(STATE, "wornHeadType");
        itemIsEmpty = r.method("net/minecraft/client/renderer/item/ItemStackRenderState", "isEmpty", "()Z");
        getModel = r.method("net/minecraft/client/renderer/entity/LivingEntityRenderer", "getModel",
                "()Lnet/minecraft/client/model/EntityModel;");
        root = r.method("net/minecraft/client/model/Model", "root", "()Lnet/minecraft/client/model/geom/ModelPart;");
        humanoidModel = r.cls("net/minecraft/client/model/HumanoidModel");
        head = r.field("net/minecraft/client/model/HumanoidModel", "head");
        translateAndRotate = r.method("net/minecraft/client/model/geom/ModelPart", "translateAndRotate", "(L" + PS + ";)V");
        push = r.method(PS, "pushPose", "()V");
        pop = r.method(PS, "popPose", "()V");
        posePose = r.method(POSE, "pose", "()Lorg/joml/Matrix4f;");
        poseNormal = r.method(POSE, "normal", "()Lorg/joml/Matrix3f;");
        geometryRenderer = r.cls("net/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer");
        submitCustomGeometry = r.method("net/minecraft/client/renderer/OrderedSubmitNodeCollector", "submitCustomGeometry",
                "(L" + PS + ";Lnet/minecraft/client/renderer/rendertype/RenderType;"
                        + "Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;)V");
        noOverlay = r.field("net/minecraft/client/renderer/texture/OverlayTexture", "NO_OVERLAY").getInt(null);
        Method v = r.method("com/mojang/blaze3d/vertex/VertexConsumer", "addVertex", "(FFFIFFIIFFF)V");
        addVertex = MethodHandles.lookup().unreflect(v).asType(MethodType.methodType(void.class, Object.class,
                float.class, float.class, float.class, int.class, float.class, float.class, int.class, int.class,
                float.class, float.class, float.class));
    }

    @Override
    public void render(Object[] a) throws Throwable {
        Object renderer = a[0], state = a[1], ps = a[2], collector = a[3];
        if (drawFailed || !avatarState.isInstance(state)) return;
        Object mc = getInstance.invoke(null);
        Object self = player.get(mc);
        if (self == null || avatarId.getInt(state) != (Integer) getId.invoke(self) || invisible.getBoolean(state)) return;
        int light = lightCoords.getInt(state);
        float t = cos.seconds();
        if (cos.hat != null) {
            Object model = getModel.invoke(renderer);
            boolean helmet = !(Boolean) itemIsEmpty.invoke(headItem.get(state)) || wornHeadType.get(state) != null;
            if (humanoidModel.isInstance(model) && !helmet) {
                push.invoke(ps);
                try {
                    translateAndRotate.invoke(root.invoke(model), ps);
                    translateAndRotate.invoke(head.get(model), ps);
                    submit(mc, cos.hat, cos.hatBase(), null, ps, collector, light);
                } finally {
                    pop.invoke(ps);
                }
            }
        }
        if (cos.pet != null) submit(mc, cos.pet, cos.petBase(t), cos.petAnimator(t), ps, collector, light);
    }

    private void submit(Object mc, BBModel model, Mat4 base, BBModel.Animator anim, Object ps, Object collector, int light)
            throws Throwable {
        Object geometry = Proxy.newProxyInstance(loader, new Class<?>[]{geometryRenderer}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "render":
                    // Roda depois, fora do Hook: um erro aqui não pode escapar (viraria crash do jogo)
                    if (drawFailed) return null;
                    try {
                        draw(model, base, anim, args[0], args[1], light);
                    } catch (Throwable e) {
                        drawFailed = true;
                        Log.error("falha ao desenhar " + model.name + "; cosméticos desligados", e);
                    }
                    return null;
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "BrasilCosmetics:" + model.name;
                default: return null;
            }
        });
        submitCustomGeometry.invoke(collector, ps, renderType(mc, model), geometry);
    }

    private void draw(BBModel model, Mat4 base, BBModel.Animator anim, Object pose, Object vc, int light) throws Throwable {
        final PoseMatrix m = new PoseMatrix(posePose.invoke(pose), poseNormal.invoke(pose));
        final Throwable[] err = new Throwable[1];
        final int overlay = noOverlay;
        model.emit(base, anim, (x, y, z, u, v, nx, ny, nz) -> {
            if (err[0] != null) return;
            float ax = m.nx(nx, ny, nz), ay = m.ny(nx, ny, nz), az = m.nz(nx, ny, nz);
            float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (len > 1e-6f) { ax /= len; ay /= len; az /= len; }
            try {
                addVertex.invokeExact(vc, m.x(x, y, z), m.y(x, y, z), m.z(x, y, z), -1, u, v, overlay, light, ax, ay, az);
            } catch (Throwable e) {
                err[0] = e;
            }
        });
        if (err[0] != null) throw err[0];
    }

    private Object renderType(Object mc, BBModel model) throws Exception {
        Object rt = renderTypes.get(model);
        if (rt == null) {
            Object id = identifier.invoke(null, "brasilcosmetics", model.name);
            registerProvider.invoke(getTextureManager.invoke(mc), id, base64Provider.newInstance(model.textureBase64));
            rt = entityCutout.invoke(null, id);
            renderTypes.put(model, rt);
        }
        return rt;
    }
}

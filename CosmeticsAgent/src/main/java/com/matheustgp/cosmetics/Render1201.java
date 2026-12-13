package com.matheustgp.cosmetics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Desenho na 1.20.1 (LivingEntityRenderer.render). Argumentos: {renderer, entidade, PoseStack, MultiBufferSource,
 * luz, partialTick}. Usa MultiBufferSource.getBuffer(RenderType.entityCutoutNoCull(textura)) e
 * VertexConsumer.vertex(x,y,z, r,g,b,a, u,v, overlay, luz, nx,ny,nz), como as camadas do jogo.
 */
final class Render1201 implements Hook.Renderer {
    private static final String MC = "net/minecraft/client/Minecraft";
    private static final String PS = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String POSE = "com/mojang/blaze3d/vertex/PoseStack$Pose";
    private static final String RL = "net/minecraft/resources/ResourceLocation";
    private static final int NO_OVERLAY = 10 << 16; // OverlayTexture.NO_OVERLAY

    private final Cosmetics cos;
    private final Method getInstance, getTextureManager, register, nativeRead, cutoutNoCull, getBuffer;
    private final Method push, pop, last, posePose, poseNormal, translateAndRotate, isInvisible, getItemBySlot,
            stackIsEmpty, getModel;
    private final Field player, head, headSlot;
    private final Constructor<?> dynamicTexture, resourceLocation;
    private final Class<?> humanoidModel;
    private final MethodHandle vertex;
    private final Map<BBModel, Object> renderTypes = new HashMap<>();

    Render1201(Ref r, Cosmetics cos) throws Exception {
        this.cos = cos;
        getInstance = r.method(MC, "getInstance", "()L" + MC + ";");
        getTextureManager = r.method(MC, "getTextureManager", "()Lnet/minecraft/client/renderer/texture/TextureManager;");
        player = r.field(MC, "player");
        register = r.method("net/minecraft/client/renderer/texture/TextureManager", "register",
                "(L" + RL + ";Lnet/minecraft/client/renderer/texture/AbstractTexture;)V");
        nativeRead = r.method("com/mojang/blaze3d/platform/NativeImage", "read", "([B)Lcom/mojang/blaze3d/platform/NativeImage;");
        dynamicTexture = r.ctor("net/minecraft/client/renderer/texture/DynamicTexture", "(Lcom/mojang/blaze3d/platform/NativeImage;)V");
        resourceLocation = r.ctor(RL, "(Ljava/lang/String;Ljava/lang/String;)V");
        cutoutNoCull = r.method("net/minecraft/client/renderer/RenderType", "entityCutoutNoCull",
                "(L" + RL + ";)Lnet/minecraft/client/renderer/RenderType;");
        getBuffer = r.method("net/minecraft/client/renderer/MultiBufferSource", "getBuffer",
                "(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;");
        push = r.method(PS, "pushPose", "()V");
        pop = r.method(PS, "popPose", "()V");
        last = r.method(PS, "last", "()L" + POSE + ";");
        posePose = r.method(POSE, "pose", "()Lorg/joml/Matrix4f;");
        poseNormal = r.method(POSE, "normal", "()Lorg/joml/Matrix3f;");
        getModel = r.method("net/minecraft/client/renderer/entity/RenderLayerParent", "getModel",
                "()Lnet/minecraft/client/model/EntityModel;");
        humanoidModel = r.cls("net/minecraft/client/model/HumanoidModel");
        head = r.field("net/minecraft/client/model/HumanoidModel", "head");
        translateAndRotate = r.method("net/minecraft/client/model/geom/ModelPart", "translateAndRotate", "(L" + PS + ";)V");
        isInvisible = r.method("net/minecraft/world/entity/Entity", "isInvisible", "()Z");
        getItemBySlot = r.method("net/minecraft/world/entity/LivingEntity", "getItemBySlot",
                "(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;");
        headSlot = r.field("net/minecraft/world/entity/EquipmentSlot", "HEAD");
        stackIsEmpty = r.method("net/minecraft/world/item/ItemStack", "isEmpty", "()Z");
        Method v = r.method("com/mojang/blaze3d/vertex/VertexConsumer", "vertex", "(FFFFFFFFFIIFFF)V");
        vertex = MethodHandles.lookup().unreflect(v).asType(MethodType.methodType(void.class, Object.class,
                float.class, float.class, float.class, float.class, float.class, float.class, float.class,
                float.class, float.class, int.class, int.class, float.class, float.class, float.class));
    }

    @Override
    public void render(Object[] a) throws Throwable {
        Object renderer = a[0], entity = a[1], ps = a[2], buffers = a[3];
        int light = (Integer) a[4];
        Object mc = getInstance.invoke(null);
        if (entity != player.get(mc) || (Boolean) isInvisible.invoke(entity)) return;
        float t = cos.seconds();
        if (cos.hat != null) {
            Object model = getModel.invoke(renderer);
            Object helmet = getItemBySlot.invoke(entity, headSlot.get(null));
            if (humanoidModel.isInstance(model) && (Boolean) stackIsEmpty.invoke(helmet)) {
                push.invoke(ps);
                try {
                    translateAndRotate.invoke(head.get(model), ps);
                    draw(mc, cos.hat, cos.hatBase(), null, ps, buffers, light);
                } finally {
                    pop.invoke(ps);
                }
            }
        }
        if (cos.pet != null) draw(mc, cos.pet, cos.petBase(t), cos.petAnimator(t), ps, buffers, light);
    }

    private void draw(Object mc, BBModel model, Mat4 base, BBModel.Animator anim, Object ps, Object buffers, int light)
            throws Throwable {
        Object vc = getBuffer.invoke(buffers, renderType(mc, model));
        Object pose = last.invoke(ps);
        final PoseMatrix m = new PoseMatrix(posePose.invoke(pose), poseNormal.invoke(pose));
        final Throwable[] err = new Throwable[1];
        model.emit(base, anim, (x, y, z, u, v, nx, ny, nz) -> {
            if (err[0] != null) return;
            float ax = m.nx(nx, ny, nz), ay = m.ny(nx, ny, nz), az = m.nz(nx, ny, nz);
            float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (len > 1e-6f) { ax /= len; ay /= len; az /= len; }
            try {
                vertex.invokeExact(vc, m.x(x, y, z), m.y(x, y, z), m.z(x, y, z), 1f, 1f, 1f, 1f, u, v,
                        NO_OVERLAY, light, ax, ay, az);
            } catch (Throwable e) {
                err[0] = e;
            }
        });
        if (err[0] != null) throw err[0];
    }

    private Object renderType(Object mc, BBModel model) throws Exception {
        Object rt = renderTypes.get(model);
        if (rt == null) {
            Object loc = resourceLocation.newInstance("brasilcosmetics", model.name);
            Object image = nativeRead.invoke(null, (Object) model.texturePng);
            register.invoke(getTextureManager.invoke(mc), loc, dynamicTexture.newInstance(image));
            rt = cutoutNoCull.invoke(null, loc);
            renderTypes.put(model, rt);
        }
        return rt;
    }
}

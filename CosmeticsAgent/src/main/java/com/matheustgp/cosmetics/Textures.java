package com.matheustgp.cosmetics;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Registra a textura de cada modelo no TextureManager e devolve o RenderType "entity cutout sem cull" dela.
 * Cada versão tem um caminho diferente; aqui tenta do mais novo para o mais antigo:
 * <ul>
 *   <li>nome: Identifier.fromNamespaceAndPath (1.21.11+), ResourceLocation.fromNamespaceAndPath (1.21 a 1.21.10),
 *   new ResourceLocation(ns, path) (até 1.20.6);</li>
 *   <li>textura: registerProvider + Base64TextureProvider2d (26.x) ou NativeImage + DynamicTexture + register;</li>
 *   <li>RenderType: RenderTypes.entityCutoutNoCull (1.21.11), RenderType.entityCutoutNoCull (até 1.21.10),
 *   RenderTypes.entityCutout (26.x, que já não faz cull).</li>
 * </ul>
 */
final class Textures {
    private static final String RL = "net/minecraft/resources/ResourceLocation";
    private static final String ID = "net/minecraft/resources/Identifier";
    private static final String TM = "net/minecraft/client/renderer/texture/TextureManager";
    private static final String NI = "com/mojang/blaze3d/platform/NativeImage";
    private static final String DT = "net/minecraft/client/renderer/texture/DynamicTexture";
    private static final String OLD_RT = "net/minecraft/client/renderer/RenderType";
    private static final String NEW_RT = "net/minecraft/client/renderer/rendertype/RenderType";
    private static final String NEW_RTS = "net/minecraft/client/renderer/rendertype/RenderTypes";

    private final Method getInstance, getTextureManager, idOf, registerProvider, register, nativeRead, renderType;
    private final Constructor<?> idCtor, base64Provider, dynamicSupplier, dynamicPlain;
    private final Map<BBModel, Object> cache = new HashMap<>();

    Textures(Ref r) throws Exception {
        String mc = "net/minecraft/client/Minecraft";
        getInstance = r.method(mc, "getInstance", "()L" + mc + ";");
        getTextureManager = r.method(mc, "getTextureManager", "()L" + TM + ";");
        String id = r.clsOpt(ID) != null ? ID : RL;
        idOf = r.methodOpt(id, "fromNamespaceAndPath", "(Ljava/lang/String;Ljava/lang/String;)L" + id + ";");
        idCtor = idOf == null ? r.ctor(id, "(Ljava/lang/String;Ljava/lang/String;)V") : null;

        registerProvider = r.methodOpt(TM, "registerProvider",
                "(L" + id + ";Lnet/minecraft/client/renderer/texture/TextureProvider;)V");
        base64Provider = registerProvider == null ? null
                : r.ctorOpt("net/minecraft/client/renderer/texture/Base64TextureProvider2d", "(Ljava/lang/String;)V");
        if (registerProvider == null || base64Provider == null) {
            register = r.method(TM, "register", "(L" + id + ";Lnet/minecraft/client/renderer/texture/AbstractTexture;)V");
            nativeRead = r.method(NI, "read", "(Ljava/io/InputStream;)L" + NI + ";");
            dynamicSupplier = r.ctorOpt(DT, "(Ljava/util/function/Supplier;L" + NI + ";)V");
            dynamicPlain = dynamicSupplier != null ? null : r.ctor(DT, "(L" + NI + ";)V");
        } else {
            register = null;
            nativeRead = null;
            dynamicSupplier = null;
            dynamicPlain = null;
        }

        renderType = Ref.first("RenderType entity cutout",
                r.methodOpt(NEW_RTS, "entityCutoutNoCull", "(L" + id + ";)L" + NEW_RT + ";"),
                r.methodOpt(OLD_RT, "entityCutoutNoCull", "(L" + id + ";)L" + OLD_RT + ";"),
                r.methodOpt(NEW_RTS, "entityCutout", "(L" + id + ";)L" + NEW_RT + ";"));
    }

    /** Classe do RenderType desta versão (para achar getBuffer/submitCustomGeometry). */
    Class<?> renderTypeClass() {
        return renderType.getReturnType();
    }

    Object renderType(BBModel model) throws Exception {
        Object rt = cache.get(model);
        if (rt != null) return rt;
        Object id = idOf != null ? idOf.invoke(null, "brasilcosmetics", model.name)
                : idCtor.newInstance("brasilcosmetics", model.name);
        Object tm = getTextureManager.invoke(getInstance.invoke(null));
        if (register == null) {
            registerProvider.invoke(tm, id, base64Provider.newInstance(model.textureBase64));
        } else {
            Object image;
            try (InputStream in = new ByteArrayInputStream(model.texturePng)) {
                image = nativeRead.invoke(null, in);
            }
            final String label = "brasilcosmetics/" + model.name;
            Object texture = dynamicSupplier != null
                    ? dynamicSupplier.newInstance((Supplier<String>) () -> label, image)
                    : dynamicPlain.newInstance(image);
            register.invoke(tm, id, texture);
        }
        rt = renderType.invoke(null, id);
        cache.put(model, rt);
        return rt;
    }
}

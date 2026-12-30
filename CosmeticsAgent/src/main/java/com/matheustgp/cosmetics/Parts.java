package com.matheustgp.cosmetics;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Campos do HumanoidModel para cada {@link Cosmetics.Part}, na ordem do enum. */
final class Parts {
    private static final Map<Class<?>, Field> SLIM = new ConcurrentHashMap<>();
    private static final Field NONE;

    static {
        try {
            NONE = Parts.class.getDeclaredField("NONE");
        } catch (NoSuchFieldException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Parts() {}

    /**
     * Braço fino (skin "Alex")? O PlayerModel (filho direto do HumanoidModel) guarda isso no seu único campo boolean
     * em todas as versões; achar pelo tipo dispensa o nome em cada tabela. Na dúvida, braço largo.
     */
    static boolean isSlim(Object model, Class<?> humanoidModel) {
        Field f = SLIM.computeIfAbsent(model.getClass(), c -> {
            while (c != null && c.getSuperclass() != humanoidModel) c = c.getSuperclass();
            if (c == null) return NONE;
            Field found = null;
            for (Field d : c.getDeclaredFields()) {
                if (d.getType() != boolean.class || Modifier.isStatic(d.getModifiers())) continue;
                if (found != null) return NONE;
                found = d;
            }
            if (found == null) return NONE;
            try {
                found.setAccessible(true);
            } catch (RuntimeException e) {
                return NONE;
            }
            return found;
        });
        if (f == NONE) return false;
        try {
            return f.getBoolean(model);
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    static Field[] fields(Ref r) throws Exception {
        Cosmetics.Part[] all = Cosmetics.Part.values();
        Field[] f = new Field[all.length];
        for (Cosmetics.Part p : all) {
            String name;
            switch (p) {
                case HEAD: name = "head"; break;
                case BODY: name = "body"; break;
                default: name = "rightArm"; break;
            }
            f[p.ordinal()] = r.field("net/minecraft/client/model/HumanoidModel", name);
        }
        return f;
    }
}

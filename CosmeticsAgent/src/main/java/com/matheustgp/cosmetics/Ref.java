package com.matheustgp.cosmetics;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reflexão sobre as classes do jogo usando os nomes reais (Mojang) e traduzindo pela tabela do namespace.
 * As classes vêm do class loader do próprio jogo. Se o jogo estiver num módulo nomeado (Forge/NeoForge), abre o
 * pacote para o agente pelo Instrumentation antes de usar.
 */
final class Ref {
    private final Names names;
    private final ClassLoader loader;
    private final Map<String, Class<?>> cache = new HashMap<>();

    Ref(Names names, ClassLoader loader) {
        this.names = names;
        this.loader = loader;
    }

    Class<?> cls(String named) throws ClassNotFoundException {
        Class<?> c = cache.get(named);
        if (c != null) return c;
        String runtime = (named.startsWith("java/") ? named : names.cls(named)).replace('/', '.');
        c = Class.forName(runtime, false, named.startsWith("java/") ? null : loader);
        open(c);
        cache.put(named, c);
        return c;
    }

    Method method(String owner, String name, String desc) throws Exception {
        Class<?> c = cls(owner);
        String rn = names.method(owner, name, desc);
        Class<?>[] params = params(desc);
        try {
            return c.getMethod(rn, params);
        } catch (NoSuchMethodException e) {
            for (Class<?> k = c; k != null; k = k.getSuperclass()) {
                try {
                    Method m = k.getDeclaredMethod(rn, params);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException ignored) {
                    // tenta a superclasse
                }
            }
            throw new NoSuchMethodException(owner + "." + name + desc + " (" + rn + " em " + names + ")");
        }
    }

    Field field(String owner, String name) throws Exception {
        Class<?> c = cls(owner);
        String rn = names.field(owner, name);
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(rn);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // tenta a superclasse
            }
        }
        throw new NoSuchFieldException(owner + "." + name + " (" + rn + " em " + names + ")");
    }

    Constructor<?> ctor(String owner, String desc) throws Exception {
        Constructor<?> k = cls(owner).getDeclaredConstructor(params(desc));
        k.setAccessible(true);
        return k;
    }

    /** Igual a {@link #method}, mas devolve null quando o método não existe nesta versão. */
    Method methodOpt(String owner, String name, String desc) {
        try {
            return method(owner, name, desc);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    Field fieldOpt(String owner, String name) {
        try {
            return field(owner, name);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    Constructor<?> ctorOpt(String owner, String desc) {
        try {
            return ctor(owner, desc);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    Class<?> clsOpt(String named) {
        try {
            return cls(named);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /** Primeiro não nulo; erro com a descrição se nenhum existir. */
    @SafeVarargs
    static <T> T first(String what, T... options) throws NoSuchMethodException {
        for (T o : options) if (o != null) return o;
        throw new NoSuchMethodException(what);
    }

    Names names() {
        return names;
    }

    private Class<?>[] params(String desc) throws ClassNotFoundException {
        List<Class<?>> out = new ArrayList<>();
        int i = 1;
        while (desc.charAt(i) != ')') {
            int dims = 0;
            while (desc.charAt(i) == '[') { dims++; i++; }
            Class<?> t;
            char ch = desc.charAt(i);
            if (ch == 'L') {
                int end = desc.indexOf(';', i);
                t = cls(desc.substring(i + 1, end));
                i = end + 1;
            } else {
                t = prim(ch);
                i++;
            }
            for (int d = 0; d < dims; d++) t = Array.newInstance(t, 0).getClass();
            out.add(t);
        }
        return out.toArray(new Class<?>[0]);
    }

    private static Class<?> prim(char c) {
        switch (c) {
            case 'Z': return boolean.class;
            case 'B': return byte.class;
            case 'C': return char.class;
            case 'S': return short.class;
            case 'I': return int.class;
            case 'J': return long.class;
            case 'F': return float.class;
            case 'D': return double.class;
            default: throw new IllegalArgumentException("tipo " + c);
        }
    }

    /** Abre o pacote da classe para o agente quando ela está num módulo nomeado que não o abre. */
    static void open(Class<?> c) {
        Module target = c.getModule();
        Module self = Ref.class.getModule();
        String pkg = c.getPackageName();
        Instrumentation inst = Agent.instrumentation;
        if (!target.isNamed() || inst == null || target.isOpen(pkg, self)) return;
        try {
            Map<String, Set<Module>> opens = Collections.singletonMap(pkg, Collections.singleton(self));
            inst.redefineModule(target, Collections.emptySet(), opens, opens, Collections.emptySet(), Collections.emptyMap());
        } catch (Throwable t) {
            Log.error("não abriu o pacote " + pkg, t);
        }
    }
}

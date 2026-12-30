package com.matheustgp.cosmetics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/**
 * Manda os vértices de um modelo para o VertexConsumer do jogo, já transformados pela pose.
 * 1.21 em diante: addVertex(x,y,z, cor ARGB, u,v, overlay, luz, nx,ny,nz).
 * Antes: vertex(x,y,z, r,g,b,a, u,v, overlay, luz, nx,ny,nz).
 */
final class Vertices {
    private static final String VC = "com/mojang/blaze3d/vertex/VertexConsumer";

    private final MethodHandle addVertex, vertex;

    Vertices(Ref r) throws Exception {
        Method a = r.methodOpt(VC, "addVertex", "(FFFIFFIIFFF)V");
        if (a != null) {
            addVertex = MethodHandles.lookup().unreflect(a).asType(MethodType.methodType(void.class, Object.class,
                    float.class, float.class, float.class, int.class, float.class, float.class, int.class, int.class,
                    float.class, float.class, float.class));
            vertex = null;
        } else {
            Method v = r.method(VC, "vertex", "(FFFFFFFFFIIFFF)V");
            vertex = MethodHandles.lookup().unreflect(v).asType(MethodType.methodType(void.class, Object.class,
                    float.class, float.class, float.class, float.class, float.class, float.class, float.class,
                    float.class, float.class, int.class, int.class, float.class, float.class, float.class));
            addVertex = null;
        }
    }

    void emit(BBModel model, Mat4 base, BBModel.Animator anim, final PoseMatrix m, final Object vc, final int overlay,
              final int light) throws Throwable {
        final Throwable[] err = new Throwable[1];
        model.emit(base, anim, (x, y, z, u, v, nx, ny, nz) -> {
            if (err[0] != null) return;
            float ax = m.nx(nx, ny, nz), ay = m.ny(nx, ny, nz), az = m.nz(nx, ny, nz);
            float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            if (len > 1e-6f) { ax /= len; ay /= len; az /= len; }
            float px = m.x(x, y, z), py = m.y(x, y, z), pz = m.z(x, y, z);
            try {
                if (addVertex != null) {
                    addVertex.invokeExact(vc, px, py, pz, -1, u, v, overlay, light, ax, ay, az);
                } else {
                    vertex.invokeExact(vc, px, py, pz, 1f, 1f, 1f, 1f, u, v, overlay, light, ax, ay, az);
                }
            } catch (Throwable e) {
                err[0] = e;
            }
        });
        if (err[0] != null) throw err[0];
    }
}

package com.matheustgp.cosmetics;

import java.lang.reflect.Method;

/**
 * Copia as matrizes do PoseStack.Pose do jogo (org.joml.Matrix4f e Matrix3f, nomes nunca ofuscados) e aplica nos
 * vértices. JOML guarda mColunaLinha: x' = m00*x + m10*y + m20*z + m30.
 */
final class PoseMatrix {
    private static final String[] M4 = {"m00", "m01", "m02", "m03", "m10", "m11", "m12", "m13",
            "m20", "m21", "m22", "m23", "m30", "m31", "m32", "m33"};
    private static final String[] M3 = {"m00", "m01", "m02", "m10", "m11", "m12", "m20", "m21", "m22"};
    private static Method[] m4Get, m3Get;

    final float[] p = new float[16];
    final float[] n = new float[9];

    PoseMatrix(Object matrix4f, Object matrix3f) throws Exception {
        if (m4Get == null) {
            Ref.open(matrix4f.getClass());
            Method[] a = new Method[16], b = new Method[9];
            for (int i = 0; i < 16; i++) a[i] = matrix4f.getClass().getMethod(M4[i]);
            for (int i = 0; i < 9; i++) b[i] = matrix3f.getClass().getMethod(M3[i]);
            m4Get = a;
            m3Get = b;
        }
        for (int i = 0; i < 16; i++) p[i] = (Float) m4Get[i].invoke(matrix4f);
        for (int i = 0; i < 9; i++) n[i] = (Float) m3Get[i].invoke(matrix3f);
    }

    // p[c*4+r] = m{c}{r}
    float x(float x, float y, float z) { return p[0] * x + p[4] * y + p[8] * z + p[12]; }
    float y(float x, float y, float z) { return p[1] * x + p[5] * y + p[9] * z + p[13]; }
    float z(float x, float y, float z) { return p[2] * x + p[6] * y + p[10] * z + p[14]; }

    // n[c*3+r] = m{c}{r}
    float nx(float x, float y, float z) { return n[0] * x + n[3] * y + n[6] * z; }
    float ny(float x, float y, float z) { return n[1] * x + n[4] * y + n[7] * z; }
    float nz(float x, float y, float z) { return n[2] * x + n[5] * y + n[8] * z; }
}

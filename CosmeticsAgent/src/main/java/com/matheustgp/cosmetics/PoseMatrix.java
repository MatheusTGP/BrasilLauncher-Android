package com.matheustgp.cosmetics;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Copia as matrizes do PoseStack.Pose do jogo e aplica nos vértices. Guarda tudo como a JOML (mColunaLinha):
 * x' = m00*x + m10*y + m20*z + m30.
 *
 * <p>Da 1.19.3 em diante o jogo usa org.joml.Matrix4f/Matrix3f (nomes nunca ofuscados, lidos pelos métodos m00()).
 * Antes disso usava com.mojang.math.Matrix4f/Matrix3f, com campos mLinhaColuna ofuscados: o {@link Reader} lê
 * esses campos pela tabela de nomes e transpõe.
 */
final class PoseMatrix {
    private static final String M4_MOJANG = "com/mojang/math/Matrix4f";
    private static final String M3_MOJANG = "com/mojang/math/Matrix3f";

    /** Lê as duas matrizes de um Pose (pose() e normal()). Montado uma vez por versão. */
    static final class Reader {
        private final Method pose, normal;
        private final Method[] m4Get, m3Get;
        private final Field[] m4Field, m3Field;

        Reader(Ref r) throws Exception {
            String poseCls = "com/mojang/blaze3d/vertex/PoseStack$Pose";
            Method jp = r.methodOpt(poseCls, "pose", "()Lorg/joml/Matrix4f;");
            if (jp != null) {
                pose = jp;
                normal = r.method(poseCls, "normal", "()Lorg/joml/Matrix3f;");
                Class<?> c4 = pose.getReturnType(), c3 = normal.getReturnType();
                Ref.open(c4);
                m4Get = new Method[16];
                m3Get = new Method[9];
                // JOML: p[c*4+r] = m{c}{r}
                for (int c = 0; c < 4; c++) for (int k = 0; k < 4; k++) m4Get[c * 4 + k] = c4.getMethod("m" + c + k);
                for (int c = 0; c < 3; c++) for (int k = 0; k < 3; k++) m3Get[c * 3 + k] = c3.getMethod("m" + c + k);
                m4Field = null;
                m3Field = null;
            } else {
                pose = r.method(poseCls, "pose", "()L" + M4_MOJANG + ";");
                normal = r.method(poseCls, "normal", "()L" + M3_MOJANG + ";");
                m4Field = new Field[16];
                m3Field = new Field[9];
                // Mojang: campo m{linha}{coluna}; p[c*4+r] = m{r}{c}
                for (int c = 0; c < 4; c++) for (int k = 0; k < 4; k++) m4Field[c * 4 + k] = r.field(M4_MOJANG, "m" + k + c);
                for (int c = 0; c < 3; c++) for (int k = 0; k < 3; k++) m3Field[c * 3 + k] = r.field(M3_MOJANG, "m" + k + c);
                m4Get = null;
                m3Get = null;
            }
        }

        PoseMatrix read(Object poseObj) throws Exception {
            Object m4 = pose.invoke(poseObj), m3 = normal.invoke(poseObj);
            PoseMatrix m = new PoseMatrix();
            if (m4Get != null) {
                for (int i = 0; i < 16; i++) m.p[i] = (Float) m4Get[i].invoke(m4);
                for (int i = 0; i < 9; i++) m.n[i] = (Float) m3Get[i].invoke(m3);
            } else {
                for (int i = 0; i < 16; i++) m.p[i] = m4Field[i].getFloat(m4);
                for (int i = 0; i < 9; i++) m.n[i] = m3Field[i].getFloat(m3);
            }
            return m;
        }
    }

    final float[] p = new float[16];
    final float[] n = new float[9];

    float x(float x, float y, float z) { return p[0] * x + p[4] * y + p[8] * z + p[12]; }
    float y(float x, float y, float z) { return p[1] * x + p[5] * y + p[9] * z + p[13]; }
    float z(float x, float y, float z) { return p[2] * x + p[6] * y + p[10] * z + p[14]; }

    float nx(float x, float y, float z) { return n[0] * x + n[3] * y + n[6] * z; }
    float ny(float x, float y, float z) { return n[1] * x + n[4] * y + n[7] * z; }
    float nz(float x, float y, float z) { return n[2] * x + n[5] * y + n[8] * z; }
}

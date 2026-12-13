package com.matheustgp.cosmetics;

/** Matriz 4x4 (linha-maior, m[linha*4+coluna]) só com o que os cosméticos usam. */
final class Mat4 {
    final float[] m = new float[16];

    Mat4() {
        identity();
    }

    Mat4 identity() {
        for (int i = 0; i < 16; i++) m[i] = (i % 5 == 0) ? 1 : 0;
        return this;
    }

    Mat4 set(Mat4 o) {
        System.arraycopy(o.m, 0, m, 0, 16);
        return this;
    }

    /** this = this * o */
    Mat4 mul(Mat4 o) {
        float[] r = new float[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                float s = 0;
                for (int k = 0; k < 4; k++) s += m[i * 4 + k] * o.m[k * 4 + j];
                r[i * 4 + j] = s;
            }
        }
        System.arraycopy(r, 0, m, 0, 16);
        return this;
    }

    Mat4 translate(float x, float y, float z) {
        Mat4 t = new Mat4();
        t.m[3] = x;
        t.m[7] = y;
        t.m[11] = z;
        return mul(t);
    }

    Mat4 scale(float x, float y, float z) {
        Mat4 t = new Mat4();
        t.m[0] = x;
        t.m[5] = y;
        t.m[10] = z;
        return mul(t);
    }

    Mat4 rotateX(float deg) {
        if (deg == 0) return this;
        double a = Math.toRadians(deg);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        Mat4 t = new Mat4();
        t.m[5] = c; t.m[6] = -s;
        t.m[9] = s; t.m[10] = c;
        return mul(t);
    }

    Mat4 rotateY(float deg) {
        if (deg == 0) return this;
        double a = Math.toRadians(deg);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        Mat4 t = new Mat4();
        t.m[0] = c; t.m[2] = s;
        t.m[8] = -s; t.m[10] = c;
        return mul(t);
    }

    Mat4 rotateZ(float deg) {
        if (deg == 0) return this;
        double a = Math.toRadians(deg);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        Mat4 t = new Mat4();
        t.m[0] = c; t.m[1] = -s;
        t.m[4] = s; t.m[5] = c;
        return mul(t);
    }

    /** Rotação do Blockbench: aplica X, depois Y, depois Z (matriz Rz*Ry*Rx). */
    Mat4 rotateEuler(float x, float y, float z) {
        return rotateZ(z).rotateY(y).rotateX(x);
    }

    void point(float x, float y, float z, float[] out) {
        out[0] = m[0] * x + m[1] * y + m[2] * z + m[3];
        out[1] = m[4] * x + m[5] * y + m[6] * z + m[7];
        out[2] = m[8] * x + m[9] * y + m[10] * z + m[11];
    }

    /** Direção (sem translação), normalizada. */
    void dir(float x, float y, float z, float[] out) {
        float a = m[0] * x + m[1] * y + m[2] * z;
        float b = m[4] * x + m[5] * y + m[6] * z;
        float c = m[8] * x + m[9] * y + m[10] * z;
        float len = (float) Math.sqrt(a * a + b * b + c * c);
        if (len > 1e-6f) { a /= len; b /= len; c /= len; }
        out[0] = a;
        out[1] = b;
        out[2] = c;
    }
}

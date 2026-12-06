/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Corrige o launchwrapper (1.5 e 1.12) para mods antigos que descobrem o próprio jar.
 *
 * O LaunchClassLoader cria o CodeSource das classes com `new CodeSource(urlConnection.getURL(), signers)`. Para classes
 * dentro de um jar essa URL é `jar:file:/...jar!/Classe.class` (opaca): mods como o NEI e o Forestry fazem
 * `new File(codeSource.getLocation().toURI())` e falham com "URI is not hierarchical". Num PC o jar vem de um
 * URLClassLoader e a URL é `file:/...jar`. Aqui a chamada vira um helper que devolve `JarURLConnection.getJarFileURL()`.
 *
 * Uso: java -cp asm.jar PatchLaunchWrapper.java entrada.jar saida.jar
 */
public class PatchLaunchWrapper {
    private static final String LCL = "net/minecraft/launchwrapper/LaunchClassLoader";
    private static final String HELPER = "brasilCodeSourceUrl";

    public static void main(String[] args) throws Exception {
        Path in = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        int patched = 0;
        try (ZipFile zip = new ZipFile(in.toFile());
             ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(out))) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                zos.putNextEntry(new ZipEntry(entry.getName()));
                if (!entry.isDirectory()) {
                    byte[] bytes;
                    try (InputStream is = zip.getInputStream(entry)) { bytes = is.readAllBytes(); }
                    if (entry.getName().equals(LCL + ".class")) {
                        byte[] result = patch(bytes);
                        patched++;
                        bytes = result;
                    }
                    zos.write(bytes);
                }
                zos.closeEntry();
            }
        }
        if (patched != 1) throw new IllegalStateException("LaunchClassLoader not found in " + in);
        System.out.println("patched " + in + " -> " + out);
    }

    private static byte[] patch(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        int[] replaced = {0};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    boolean afterNewCodeSource;

                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        if (opcode == Opcodes.NEW && type.equals("java/security/CodeSource")) afterNewCodeSource = true;
                        super.visitTypeInsn(opcode, type);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String n, String d, boolean itf) {
                        // O getURL() logo depois de `new CodeSource` é o argumento do construtor
                        if (afterNewCodeSource && opcode == Opcodes.INVOKEVIRTUAL && owner.equals("java/net/URLConnection") && n.equals("getURL")) {
                            afterNewCodeSource = false;
                            replaced[0]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, LCL, HELPER, "(Ljava/net/URLConnection;)Ljava/net/URL;", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, n, d, itf);
                    }
                };
            }

            @Override
            public void visitEnd() {
                // static URL brasilCodeSourceUrl(URLConnection c) { return c instanceof JarURLConnection ? ((JarURLConnection) c).getJarFileURL() : c.getURL(); }
                MethodVisitor mv = super.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, HELPER, "(Ljava/net/URLConnection;)Ljava/net/URL;", null, null);
                mv.visitCode();
                Label notJar = new Label();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/net/JarURLConnection");
                mv.visitJumpInsn(Opcodes.IFEQ, notJar);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.CHECKCAST, "java/net/JarURLConnection");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/net/JarURLConnection", "getJarFileURL", "()Ljava/net/URL;", false);
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitLabel(notJar);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/net/URLConnection", "getURL", "()Ljava/net/URL;", false);
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
                super.visitEnd();
            }
        }, 0);
        if (replaced[0] != 1) throw new IllegalStateException("expected exactly 1 CodeSource call, found " + replaced[0]);
        return writer.toByteArray();
    }
}

package org.lwjgl.opengl;

import org.jspecify.annotations.*;

import org.lwjgl.system.FunctionProvider;
import org.lwjgl.system.SharedLibrary;

/**
 * Class for initializing renderer-specific callbacks. Allows to reliably initialize
 * any callbacks needed for renderers by using the same FunctionProvider as used for loading
 * GL symbols.
 * */
public class PojavRendererInit {

    public static void onCreateCapabilities(FunctionProvider functionProvider) {
        String rendererName = null;
        if(functionProvider instanceof SharedLibrary) {
            SharedLibrary rendererLibrary = (SharedLibrary) functionProvider;
            rendererName = rendererLibrary.getName();
        }
        if(!isValidString(rendererName)) {
            rendererName = System.getProperty("org.lwjgl.opengl.libname");
        }
        if(!isValidString(rendererName)) {
            System.out.println("PojavRendererInit: Failed to find Pojav renderer name! " +
                                "Renderer-specific initialization may not work properly");
        }
        // NOTE: hardcoded gl4es libname
        if(rendererName.endsWith("libng_gl4es.so")) {
            nativeInitGl4esInternals(functionProvider);
        }
    }

    private static boolean shaderFixLoaded;
    private static boolean shaderFixFailed;

    /**
     * BrasilLauncher: troca o endereço do glShaderSource por um da libpojavexec que corrige o código do shader antes
     * de entregá-lo ao renderizador (laço do OIT do Minecraft 26.3 que o GLSL ES/Mali recusa; ver shader_source_fix.c).
     * Se a biblioteca não carregar, devolve o endereço original e o jogo segue como antes.
     */
    static long wrapShaderSource(long address) {
        if (address == 0 || shaderFixFailed) return address;
        try {
            if (!shaderFixLoaded) {
                // No caminho SDL (MC 26+) a classe GLFW pode nem ser carregada: garante a biblioteca aqui
                System.loadLibrary("pojavexec");
                shaderFixLoaded = true;
            }
            long wrapped = nativeWrapShaderSource(address);
            return wrapped != 0 ? wrapped : address;
        } catch (Throwable t) {
            shaderFixFailed = true;
            System.out.println("PojavRendererInit: correção de shaders indisponível: " + t);
            return address;
        }
    }

    private static native long nativeWrapShaderSource(long address);

    private static boolean isValidString(@Nullable String s) {
        return s != null && !s.isEmpty();
    }

    public static native void nativeInitGl4esInternals(FunctionProvider functionProvider);
}

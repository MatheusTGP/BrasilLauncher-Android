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

package com.matheustgp.brasillauncher.ui.fragments


import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
/** Dados exibidos na tela Sobre. */
object AboutInfo {
    const val CREATOR_NAME = "Matheus TGP"
    val CREATOR_ROLE: String get() = AppStrings.get(R.string.bl_criador_do_brasillauncher)

    /**
     * Link para doações (Buy Me a Coffee), aberto pelo botão "Apoiar o projeto" da tela Sobre.
     * Se ficar vazio, o botão avisa que o link ainda será adicionado.
     */
    const val DONATE_URL = "https://buymeacoffee.com/matheustgp"

    /** Canal do criador no YouTube. */
    const val YOUTUBE_URL = "https://www.youtube.com/@matheustgamerproofc"

    const val GPL3_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

    /** Projeto, licença e link, conforme a seção "Special Thanks" do README do projeto. */
    class Credit(val name: String, val license: String, val url: String)

    val CREDITS = listOf(
        Credit("ZalithLauncher (MovTery)", "GPL-3.0", "https://github.com/ZalithLauncher/ZalithLauncher"),
        Credit(AppStrings.get(R.string.bl_terracotta_easytier_sala_online), "AGPL-3.0 / LGPL-3.0", "https://github.com/burningtnt/Terracotta"),
        Credit("PojavLauncher", "LGPL-3.0", "https://github.com/PojavLauncherTeam/PojavLauncher"),
        Credit(AppStrings.get(R.string.bl_hmcl_trechos_de_codigo), "GPL-3.0", "https://github.com/HMCL-dev/HMCL"),
        Credit("Boardwalk (JVM Launcher)", "Apache-2.0 / GPLv2", "https://github.com/zhuowei/Boardwalk"),
        Credit("GL4ES", "MIT", "https://github.com/ptitSeb/gl4es"),
        Credit("OpenJDK", "GPLv2 + Classpath Exception", "https://openjdk.java.net/legal/gplv2+ce.html"),
        Credit("LWJGL3", "BSD-3-Clause", "https://github.com/LWJGL/lwjgl3"),
        Credit("Mesa 3D Graphics Library", "MIT", "https://docs.mesa3d.org/license.html"),
        Credit("virglrenderer", "MIT", "https://gitlab.freedesktop.org/virgl/virglrenderer"),
        Credit("libepoxy", "MIT", "https://github.com/anholt/libepoxy"),
        Credit("pro-grade (Java Sandbox)", "Apache-2.0", "https://github.com/pro-grade/pro-grade"),
        Credit("bhook (ByteDance)", "MIT", "https://github.com/bytedance/bhook"),
        Credit("CommonMark", "BSD-3-Clause", "https://github.com/commonmark/commonmark-java"),
        Credit("AndroidViewAnimations", "MIT", "https://github.com/daimajia/AndroidViewAnimations"),
        Credit("Android Support Library", "Apache-2.0", "https://android.googlesource.com/platform/prebuilts/maven_repo/android/+/master/NOTICE.txt"),

        // Base e referências do projeto
        // O ZL2 impõe termos adicionais (GPLv3 §7): nome diferente, aviso de "versão não oficial" visível e manter os avisos de copyright
        Credit("ZalithLauncher 2 (MovTery)", "GPL-3.0 + GPLv3 §7", "https://github.com/ZalithLauncher/ZalithLauncher2"),
        Credit("Amethyst-Android (AngelAuraMC)", "LGPL-3.0", "https://github.com/AngelAuraMC/Amethyst-Android"),

        // Renderizadores e gráficos
        Credit("LTW (Large Thin Wrapper)", "LGPL-3.0", "https://github.com/MojoLauncher/LTW"),
        Credit("MobileGlues", "LGPL-2.1", "https://github.com/MobileGL-Dev/MobileGlues"),
        Credit("SimpleFPEWrapper", "LGPL-3.0", "https://github.com/MobileGL-Dev/SimpleFPEWrapper"),
        Credit("NG-GL4ES (Krypton Wrapper)", "MIT", "https://github.com/BZLZHH/NG-GL4ES"),
        Credit("SPIRV-Cross / glslang / shaderc", "Apache-2.0 / BSD-3-Clause", "https://github.com/KhronosGroup/SPIRV-Cross"),
        Credit("ANGLE", "BSD-3-Clause", "https://github.com/google/angle"),
        Credit("GLFW", "zlib", "https://github.com/glfw/glfw"),
        Credit("FreeType", "FreeType License / GPLv2", "https://freetype.org/license.html"),

        // Fonte e Java
        Credit("Monocraft (Idrees Hassan)", "OFL-1.1", "https://github.com/IdreesInc/Monocraft"),
        Credit("JREs embutidos 8, 17, 21 e 25 (compilações do ZalithLauncher 2)", "GPLv2 + Classpath Exception", "https://github.com/ZalithLauncher/ZalithLauncher2"),

        // Entrada, áudio e janela
        Credit("SDL3 / sdl2-compat", "zlib", "https://github.com/libsdl-org/SDL"),
        Credit("OpenAL Soft", "LGPL-2.0", "https://github.com/kcat/openal-soft"),
        Credit("Oboe (Google)", "Apache-2.0", "https://github.com/google/oboe"),
        Credit("Caciocavallo (AWT no Android)", "GPL-2.0", "https://github.com/PojavLauncherTeam/caciocavallo"),
        Credit("TouchController", "LGPL-3.0", "https://github.com/TouchController/TouchController"),
        Credit("android_gamepad_remapper", "LGPL-3.0", "https://github.com/Mathias-Boulay/android_gamepad_remapper"),
        Credit("virtual-joystick-android", "Apache-2.0", "https://github.com/Mathias-Boulay/virtual-joystick-android"),

        // Integração experimental (nada é redistribuído: baixado dos servidores do próprio LabyMod)
        Credit("LabyMod (LabyMedia GmbH)", "Proprietário; marca dos respectivos donos", "https://www.labymod.net"),

        // Contas e skins
        Credit("authlib-injector", "AGPL-3.0+ (com exceção para launchers)", "https://github.com/yushijinhun/authlib-injector"),
        Credit("LittleSkin (galeria de skins e capas)", "Serviço público; cada skin pertence a quem enviou", "https://littleskin.cn"),

        // Bibliotecas Java/Android
        Credit("OkHttp (Square)", "Apache-2.0", "https://github.com/square/okhttp"),
        Credit("Glide (Bumptech)", "BSD / MIT / Apache-2.0", "https://github.com/bumptech/glide"),
        Credit("Gson (Google)", "Apache-2.0", "https://github.com/google/gson"),
        Credit("Material Components for Android", "Apache-2.0", "https://github.com/material-components/material-components-android"),
        Credit("Flexbox (Google)", "Apache-2.0", "https://github.com/google/flexbox-layout"),
        Credit("Apache Commons Codec", "Apache-2.0", "https://commons.apache.org/proper/commons-codec/"),
        Credit("XZ for Java", "0BSD (domínio público)", "https://tukaani.org/xz/java.html"),
        Credit("HtmlCleaner", "BSD-3-Clause", "https://htmlcleaner.sourceforge.net/"),
        Credit("exp4j", "Apache-2.0", "https://github.com/fasseg/exp4j"),
        Credit("JNA", "LGPL-2.1 / Apache-2.0", "https://github.com/java-native-access/jna"),
        Credit("EventBus (greenrobot)", "Apache-2.0", "https://github.com/greenrobot/EventBus"),
        Credit("toml4j", "MIT", "https://github.com/mwanji/toml4j"),
        Credit("StringFog", "Apache-2.0", "https://github.com/MegatronKing/StringFog"),
        Credit("FloatingX", "MIT", "https://github.com/Petterpx/FloatingX"),
        Credit("PowerSpinner (skydoves)", "Apache-2.0", "https://github.com/skydoves/PowerSpinner"),
        Credit("DslTablayout", "MIT", "https://github.com/angcyo/DslTablayout"),
        Credit("ExtendedView", "MIT", "https://github.com/Mathias-Boulay/ExtendedView"),
        Credit("portrait-sdp / portrait-ssp", "MIT", "https://github.com/PojavLauncherTeam/portrait-sdp"),
        Credit("checkerboarddrawable", "Apache-2.0", "https://github.com/duanhong169/checkerboarddrawable")
    )
}

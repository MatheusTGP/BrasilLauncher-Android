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
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.plugins.driver.DriverPluginManager
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.setting.AllStaticSettings
import com.matheustgp.brasillauncher.setting.unit.BooleanSettingUnit
import com.matheustgp.brasillauncher.setting.unit.IntSettingUnit
import com.matheustgp.brasillauncher.setting.unit.StringSettingUnit
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.multirt.MultiRTUtils

/** Um item da tela de configurações. [visible] permite esconder itens que dependem de outro. */
sealed class SettingItem {
    open val visible: () -> Boolean = { true }

    class Header(val title: String) : SettingItem()

    class Switch(
        val title: String,
        val summary: String,
        val unit: BooleanSettingUnit,
        override val visible: () -> Boolean = { true }
    ) : SettingItem()

    class Slider(
        val title: String,
        val summary: String,
        val unit: IntSettingUnit,
        val min: Int,
        val max: Int,
        val suffix: String,
        override val visible: () -> Boolean = { true }
    ) : SettingItem()

    class Choice(
        val title: String,
        val summary: String,
        val unit: StringSettingUnit,
        val entries: List<String>,
        val values: List<String>,
        val restartRequired: Boolean = false,
        override val visible: () -> Boolean = { true }
    ) : SettingItem()

    class Text(
        val title: String,
        val summary: String,
        val unit: StringSettingUnit,
        val maxLength: Int = 200,
        override val visible: () -> Boolean = { true }
    ) : SettingItem()

    /** Lista de layouts de controles (com miniatura) e botão para editar o selecionado. */
    class ControlLayouts : SettingItem()

    /** Seletor da cor de destaque do launcher (troca em tempo real). */
    class ThemePicker : SettingItem()

    /** Permissão e teste do microfone (Configurações › Microfone). */
    class MicTest : SettingItem()

    /** Prévia do cursor do mouse no tamanho real, com escolher/importar cursor. */
    class MousePreview : SettingItem()

    /** Linha que apenas executa uma ação (ex.: abrir outra tela). */
    class Action(
        val title: String,
        val summary: String,
        val id: String,
        /** Texto do lado direito da linha (pode mostrar um estado, como "Permitido"). */
        val value: (Context) -> String = { AppStrings.get(R.string.bl_abrir) },
        override val visible: () -> Boolean = { true }
    ) : SettingItem()
}

class SettingCategory(
    val id: String,
    val title: String,
    val summary: String,
    @DrawableRes val icon: Int,
    val items: List<SettingItem>
)

/**
 * Catálogo das configurações do launcher que têm efeito no app (cada unidade de [AllSettings]
 * listada aqui é lida pelo código do launcher ou do jogo).
 * Os limites dos sliders seguem os do launcher original.
 */
object SettingsCatalog {
    const val ACTION_OPEN_RENDERER = "open_renderer"
    const val ACTION_MOUSE_PICK = "mouse_pick"
    const val ACTION_MOUSE_IMPORT = "mouse_import"
    const val ACTION_MOUSE_SHAPES = "mouse_shapes"
    const val ACTION_MIC_PERMISSION = "mic_permission"
    const val ACTION_NOTIFICATION_PERMISSION = "notification_permission"
    const val ACTION_RUN_JAR = "run_jar"
    const val ACTION_CLEANER = "storage_cleaner"
    const val ACTION_CONTROLS_IMPORT = "controls_import"
    const val ACTION_CHECK_UPDATES = "check_updates"

    fun categories(context: Context): List<SettingCategory> {
        val hasVulkan = Tools.checkVulkanSupport(context.packageManager)
        val hasGyro = context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE)
        val hasNotch = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && AllStaticSettings.notchSize > 0

        return listOf(
            general(),
            game(context),
            graphics(hasVulkan, hasNotch),
            controls(hasGyro),
            downloads(),
            advanced(),
            microphone()
        )
    }

    private fun general() = SettingCategory(
        "general", AppStrings.get(R.string.bl_geral), AppStrings.get(R.string.bl_aparencia_comportamento_e_logs), R.drawable.ic_setting,
        listOf(
            SettingItem.Header(AppStrings.get(R.string.bl_aparencia)),
            SettingItem.ThemePicker(),
            SettingItem.Choice(
                AppStrings.get(R.string.bl_tema), AppStrings.get(R.string.bl_escolha_entre_tema_claro_escuro_ou),
                AllSettings.launcherTheme,
                listOf(AppStrings.get(R.string.bl_sistema), AppStrings.get(R.string.bl_claro), AppStrings.get(R.string.bl_escuro)), listOf("system", "light", "dark")
            ),
            SettingItem.Switch(AppStrings.get(R.string.bl_minecraft_font_title), AppStrings.get(R.string.bl_minecraft_font_summary), AllSettings.minecraftFont),
            SettingItem.Switch(AppStrings.get(R.string.bl_cenario_home_title), AppStrings.get(R.string.bl_cenario_home_summary), AllSettings.homeScenery),
            SettingItem.Choice(
                AppStrings.get(R.string.bl_personagem_home_title), AppStrings.get(R.string.bl_personagem_home_summary),
                AllSettings.homePlayerStyle,
                listOf(AppStrings.get(R.string.bl_personagem_home_completa), AppStrings.get(R.string.bl_personagem_home_rosto)), listOf("full", "face")
            ),
            SettingItem.Switch(AppStrings.get(R.string.bl_animacoes),AppStrings.get(R.string.bl_ativa_as_animacoes_do_launcher), AllSettings.animation),
            SettingItem.Slider(
                AppStrings.get(R.string.bl_velocidade_das_animacoes), AppStrings.get(R.string.bl_duracao_das_animacoes_menor_e_mais),
                AllSettings.animationSpeed, 300, 1500, "ms",
                visible = { AllSettings.animation.getValue() }
            ),
            SettingItem.Header(AppStrings.get(R.string.bl_comportamento)),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_fechar_o_launcher_ao_iniciar_o), AppStrings.get(R.string.bl_encerra_o_launcher_assim_que_o),
                AllSettings.quitLauncher
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_load_plugins_title), AppStrings.get(R.string.bl_load_plugins_summary),
                AllSettings.loadPlugins
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_avisos_de_conta_offline), AppStrings.get(R.string.bl_mostra_um_aviso_ao_usar_uma),
                AllSettings.localAccountReminders
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_mostrar_logs_do_jogo), AppStrings.get(R.string.bl_exibe_a_janela_de_log_durante),
                AllSettings.enableLogOutput
            ),
            SettingItem.Header(AppStrings.get(R.string.bl_atualizacoes)),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_verificar_atualizacoes_ao_abrir), AppStrings.get(R.string.bl_verificar_atualizacoes_ao_abrir_resumo),
                AllSettings.checkLauncherUpdates
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_receber_pre_lancamentos), AppStrings.get(R.string.bl_receber_pre_lancamentos_resumo),
                AllSettings.acceptPreReleaseUpdates
            ),
            SettingItem.Action(
                AppStrings.get(R.string.bl_verificar_atualizacoes_agora),
                AppStrings.get(R.string.bl_versao_instalada, com.matheustgp.brasillauncher.BuildConfig.VERSION_NAME),
                ACTION_CHECK_UPDATES,
                value = { AppStrings.get(R.string.bl_verificar) }
            )
        )
    )

    private fun game(context: Context): SettingCategory {
        val runtimeNames = MultiRTUtils.getRuntimes().map { it.name }
        return SettingCategory(
            "game", AppStrings.get(R.string.bl_jogo), AppStrings.get(R.string.bl_java_memoria_e_menu_do_jogo), R.drawable.ic_setting_game,
            buildList {
                add(SettingItem.Header("Java"))
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_selecao_do_java), AppStrings.get(R.string.bl_como_escolher_o_java_ao_iniciar),
                        AllSettings.selectRuntimeMode,
                        listOf(AppStrings.get(R.string.bl_perguntar), AppStrings.get(R.string.bl_usar_o_padrao), AppStrings.get(R.string.bl_automatico)), listOf("ask_me", "default", "auto")
                    )
                )
                if (runtimeNames.isNotEmpty()) {
                    add(
                        SettingItem.Choice(
                            AppStrings.get(R.string.bl_java_padrao), AppStrings.get(R.string.bl_java_usado_quando_a_selecao_estiver),
                            AllSettings.defaultRuntime, runtimeNames, runtimeNames
                        )
                    )
                }
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_memoria_alocada), AppStrings.get(R.string.bl_memoria_ram_reservada_para_o_jogo),
                        AllSettings.ramAllocation.value, 256, maxRam(context), "MB"
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_otimizador_auto), AppStrings.get(R.string.bl_otimizador_auto_desc),
                        AllSettings.autoOptimizeInstances
                    )
                )
                add(
                    SettingItem.Text(
                        AppStrings.get(R.string.bl_argumentos_da_jvm), AppStrings.get(R.string.bl_argumentos_extras_passados_ao_java),
                        AllSettings.javaArgs
                    )
                )
                add(SettingItem.Header(AppStrings.get(R.string.bl_jogo)))
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_isolamento_de_versoes), AppStrings.get(R.string.bl_cada_versao_usa_a_sua_propria),
                        AllSettings.versionIsolation
                    )
                )
                add(
                    SettingItem.Text(
                        AppStrings.get(R.string.bl_identificacao_da_versao), AppStrings.get(R.string.bl_texto_que_identifica_o_launcher_na),
                        AllSettings.versionCustomInfo, 60
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_descoberta_de_mundos_lan_2), AppStrings.get(R.string.bl_deixa_o_jogo_ver_mundos_abertos),
                        AllSettings.lanDiscovery
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_idioma_do_jogo_automatico), AppStrings.get(R.string.bl_define_o_idioma_do_minecraft_conforme),
                        AllSettings.autoSetGameLanguage
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_loading_animation), AppStrings.get(R.string.bl_loading_animation_desc),
                        AllSettings.loadingAnimation
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_loading_tips), AppStrings.get(R.string.bl_loading_tips_desc),
                        AllSettings.loadingTips
                    )
                )
                add(SettingItem.Header(AppStrings.get(R.string.bl_menu_do_jogo)))
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_mostrar_memoria), AppStrings.get(R.string.bl_exibe_o_uso_de_memoria_no),
                        AllSettings.gameMenuShowMemory
                    )
                )
                add(
                    SettingItem.Text(
                        AppStrings.get(R.string.bl_texto_da_memoria), AppStrings.get(R.string.bl_texto_exibido_antes_do_valor_de),
                        AllSettings.gameMenuMemoryText, 40,
                        visible = { AllSettings.gameMenuShowMemory.getValue() }
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_mostrar_fps), AppStrings.get(R.string.bl_exibe_os_quadros_por_segundo_no),
                        AllSettings.gameMenuShowFPS
                    )
                )
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_posicao_do_menu), AppStrings.get(R.string.bl_onde_o_botao_do_menu_aparece),
                        AllSettings.gameMenuLocation,
                        listOf(
                            AppStrings.get(R.string.bl_centro), AppStrings.get(R.string.bl_esquerda_topo), AppStrings.get(R.string.bl_esquerda_base), AppStrings.get(R.string.bl_direita_topo),
                            AppStrings.get(R.string.bl_direita_base), AppStrings.get(R.string.bl_topo_centro), AppStrings.get(R.string.bl_base_centro)
                        ),
                        listOf(
                            "center", "left_or_top", "left_or_bottom", "right_or_top",
                            "right_or_bottom", "top_or_center", "bottom_or_center"
                        )
                    )
                )
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_atualizacao_das_informacoes), AppStrings.get(R.string.bl_intervalo_para_atualizar_memoria_e_fps),
                        AllSettings.gameMenuInfoRefreshRate, 500, 5000, "ms"
                    )
                )
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_opacidade_do_menu), AppStrings.get(R.string.bl_transparencia_do_botao_do_menu),
                        AllSettings.gameMenuAlpha, 20, 100, "%"
                    )
                )
            }
        )
    }

    private const val MOBILEGLUES_ID = "com.fcl.plugin.mobileglues"

    /** Opções do MobileGlues (aparecem quando ele é o renderizador). Valem na próxima vez que o jogo iniciar. */
    private fun mobileGlues(): List<SettingItem> = listOf(
        SettingItem.Header("MobileGlues"),
        SettingItem.Choice(
            AppStrings.get(R.string.bl_versao_de_opengl_informada), AppStrings.get(R.string.bl_versao_de_opengl_que_o_mobileglues),
            AllSettings.mgGlVersion,
            listOf(AppStrings.get(R.string.bl_automatica), "OpenGL 4.6", "OpenGL 4.5", "OpenGL 4.4", "OpenGL 4.3", "OpenGL 4.2", "OpenGL 4.1", "OpenGL 4.0", "OpenGL 3.3", "OpenGL 3.2"),
            listOf("0", "46", "45", "44", "43", "42", "41", "40", "33", "32")
        ),
        SettingItem.Choice(
            "Backend ANGLE", AppStrings.get(R.string.bl_como_o_mobileglues_usa_o_angle),
            AllSettings.mgAngle,
            listOf(AppStrings.get(R.string.bl_desligar_se_possivel), AppStrings.get(R.string.bl_ligar_se_possivel), AppStrings.get(R.string.bl_forcar_desligado), AppStrings.get(R.string.bl_forcar_ligado)),
            listOf("0", "1", "2", "3")
        ),
        SettingItem.Choice(
            AppStrings.get(R.string.bl_tratamento_de_erros_de_gl), AppStrings.get(R.string.bl_quais_erros_de_gl_o_mobileglues),
            AllSettings.mgNoError,
            listOf(AppStrings.get(R.string.bl_automatico), AppStrings.get(R.string.bl_nao_ignorar_erros), AppStrings.get(R.string.bl_ignorar_erros_de_shader_e_programa), AppStrings.get(R.string.bl_ignorar_tambem_erros_de_framebuffer)),
            listOf("0", "1", "2", "3")
        ),
        SettingItem.Switch(
            AppStrings.get(R.string.bl_correcao_de_limpeza_de_profundidade_angle),
            AppStrings.get(R.string.bl_contorna_a_limpeza_de_profundidade_quebrada),
            AllSettings.mgAngleDepthFix
        ),
        SettingItem.Slider(
            AppStrings.get(R.string.bl_cache_de_shaders), AppStrings.get(R.string.bl_limite_do_cache_de_traducao_de),
            AllSettings.mgGlslCache, 0, 512, " MiB"
        ),
        SettingItem.Switch(AppStrings.get(R.string.bl_extensao_timer_query), AppStrings.get(R.string.bl_necessaria_para_alguns_mods_de_analise), AllSettings.mgTimerQuery),
        SettingItem.Switch(AppStrings.get(R.string.bl_extensao_compute_shader), AppStrings.get(R.string.bl_necessaria_para_alguns_mods), AllSettings.mgComputeShader),
        SettingItem.Switch(AppStrings.get(R.string.bl_extensao_direct_state_access), AppStrings.get(R.string.bl_expoe_a_extensao_gl_ext_direct), AllSettings.mgDsa),
        SettingItem.Switch(AppStrings.get(R.string.bl_mg_multidraw_safe), AppStrings.get(R.string.bl_mg_multidraw_safe_desc), AllSettings.mgMultidrawSafe),
        SettingItem.Switch(
            "SimpleFPEWrapper",
            AppStrings.get(R.string.bl_mg_sfpew_desc),
            AllSettings.mgSfpew
        ),
        SettingItem.Choice(
            "FSR1", AppStrings.get(R.string.bl_pre_ajuste_de_fsr1_para_trocar),
            AllSettings.mgFsr1,
            listOf(AppStrings.get(R.string.bl_desligado), AppStrings.get(R.string.bl_qualidade_ultra), AppStrings.get(R.string.bl_qualidade), AppStrings.get(R.string.bl_equilibrado), AppStrings.get(R.string.bl_desempenho)),
            listOf("0", "1", "2", "3", "4")
        )
    )

    private fun graphics(hasVulkan: Boolean, hasNotch: Boolean): SettingCategory {
        val drivers = if (hasVulkan) runCatching { DriverPluginManager.getSelectableDriverNameList() }.getOrDefault(emptyList()) else emptyList()
        return SettingCategory(
            "graphics", AppStrings.get(R.string.bl_graficos), AppStrings.get(R.string.bl_renderizador_e_desempenho), R.drawable.ic_setting_video,
            buildList {
                add(SettingItem.Header(AppStrings.get(R.string.bl_renderizacao)))
                add(SettingItem.Action(AppStrings.get(R.string.bl_renderizador), AppStrings.get(R.string.bl_escolha_o_renderizador_grafico_do_minecraft), ACTION_OPEN_RENDERER))
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_api_grafica_minecraft_26),
                        AppStrings.get(R.string.bl_so_vale_para_o_minecraft_26),
                        AllSettings.graphicsBackend,
                        listOf("OpenGL (recomendado)", AppStrings.get(R.string.bl_vulkan_so_com_suporte), AppStrings.get(R.string.bl_automatica_o_jogo_escolhe)),
                        listOf("opengl", "vulkan", "default")
                    )
                )
                if (AllSettings.renderer.getValue() == MOBILEGLUES_ID) addAll(mobileGlues())
                if (drivers.isNotEmpty()) {
                    add(
                        SettingItem.Choice(
                            "Driver Vulkan", AppStrings.get(R.string.bl_driver_usado_pelo_renderizador_vulkan_zink),
                            AllSettings.driver, drivers.map { DriverPluginManager.displayName(it) }, drivers
                        )
                    )
                }
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_resolucao), AppStrings.get(R.string.bl_escala_da_resolucao_de_renderizacao_do),
                        AllSettings.resolutionRatio, 25, 300, "%"
                    )
                )
                add(SettingItem.Header(AppStrings.get(R.string.bl_resolucao_personalizada_experimental)))
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_resolucao_personalizada),
                        AppStrings.get(R.string.bl_experimental_o_jogo_roda_numa_janela),
                        AllSettings.customResolutionEnabled
                    )
                )
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_predefinicoes),
                        AppStrings.get(R.string.bl_proporcoes_prontas_escolher_uma_preenche_a),
                        AllSettings.customResolution,
                        listOf(
                            "16:9 wide · 1280x720", "16:9 wide · 1920x1080", "21:9 ultrawide · 1680x720",
                            "4:3 · 1024x768", "4:3 · 1280x960", "3:4 retrato · 720x960", "3:4 retrato · 810x1080"
                        ),
                        listOf("1280x720", "1920x1080", "1680x720", "1024x768", "1280x960", "720x960", "810x1080")
                    )
                )
                add(
                    SettingItem.Text(
                        AppStrings.get(R.string.bl_resolucao_largura_x_altura),
                        AppStrings.get(R.string.bl_exemplo_1280x720_minimo_320x240_se_for),
                        AllSettings.customResolution, 12
                    )
                )
                add(SettingItem.Header(AppStrings.get(R.string.bl_modo_economia)))
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_modo_economia),
                        AppStrings.get(R.string.bl_esquenta_menos_e_gasta_menos_bateria) +
                                AppStrings.get(R.string.bl_vale_na_proxima_vez_que_o),
                        AllSettings.powerSaver
                    )
                )
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_limite_de_fps_no_modo_economia), AppStrings.get(R.string.bl_quantos_quadros_por_segundo_o_jogo),
                        AllSettings.powerSaverFps,
                        listOf(AppStrings.get(R.string.bl_30_fps_maxima_economia), "45 FPS (recomendado)", "60 FPS"), listOf("30", "45", "60"),
                        visible = { AllSettings.powerSaver.getValue() }
                    )
                )
                add(
                    SettingItem.Choice(
                        AppStrings.get(R.string.bl_window_fps), AppStrings.get(R.string.bl_window_fps_desc),
                        AllSettings.windowFrameRate,
                        listOf(AppStrings.get(R.string.bl_window_fps_auto), "30 Hz", "60 Hz", "90 Hz", "120 Hz"),
                        listOf("auto", "30", "60", "90", "120")
                    )
                )
                add(SettingItem.Header(AppStrings.get(R.string.bl_desempenho)))
                if (hasNotch) {
                    add(
                        SettingItem.Switch(
                            AppStrings.get(R.string.bl_ignorar_notch_no_jogo), AppStrings.get(R.string.bl_usa_a_area_do_recorte_da),
                            AllSettings.ignoreNotch
                        )
                    )
                    add(
                        SettingItem.Switch(
                            AppStrings.get(R.string.bl_ignorar_notch_no_launcher), AppStrings.get(R.string.bl_usa_a_area_do_recorte_da_2),
                            AllSettings.ignoreNotchLauncher
                        )
                    )
                }
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_desempenho_sustentado), AppStrings.get(R.string.bl_mantem_o_desempenho_estavel_por_mais),
                        AllSettings.sustainedPerformance
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_superficie_alternativa), AppStrings.get(R.string.bl_usa_outro_metodo_de_superficie_grafica),
                        AllSettings.alternateSurface
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_forcar_vsync), AppStrings.get(R.string.bl_sincroniza_a_taxa_de_quadros_com),
                        AllSettings.forceVsync,
                        visible = { AllSettings.alternateSurface.getValue() }
                    )
                )
                if (hasVulkan) {
                    add(
                        SettingItem.Switch(
                            AppStrings.get(R.string.bl_vsync_no_zink), AppStrings.get(R.string.bl_ativa_o_vsync_no_renderizador_vulkan),
                            AllSettings.vsyncInZink
                        )
                    )
                    add(
                        SettingItem.Switch(
                            AppStrings.get(R.string.bl_preferir_driver_do_sistema), AppStrings.get(R.string.bl_o_zink_usa_o_driver_vulkan),
                            AllSettings.zinkPreferSystemDriver
                        )
                    )
                }
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_mesa_glthread), AppStrings.get(R.string.bl_mesa_glthread_desc),
                        AllSettings.mesaGlthread
                    )
                )
            }
        )
    }

    private fun controls(hasGyro: Boolean) = SettingCategory(
        "controls", AppStrings.get(R.string.bl_controles), AppStrings.get(R.string.bl_toque_mouse_giroscopio_e_gamepad), R.drawable.ic_menu_custom_controls,
        buildList {
            add(SettingItem.Header(AppStrings.get(R.string.bl_layout)))
            add(
                SettingItem.Switch(
                    AppStrings.get(R.string.bl_mostrar_previas_dos_layouts), AppStrings.get(R.string.bl_mostrar_previas_dos_layouts_desc),
                    AllSettings.controlPreviews
                )
            )
            add(SettingItem.ControlLayouts())
            add(SettingItem.Header(AppStrings.get(R.string.bl_toque)))
            add(
                SettingItem.Switch(
                    AppStrings.get(R.string.bl_desativar_gestos), AppStrings.get(R.string.bl_desativa_os_gestos_de_toque_na),
                    AllSettings.disableGestures
                )
            )
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_tempo_do_toque_longo), AppStrings.get(R.string.bl_tempo_para_reconhecer_um_toque_longo),
                    AllSettings.timeLongPressTrigger, 100, 1000, "ms",
                    visible = { !AllSettings.disableGestures.getValue() }
                )
            )
            add(
                SettingItem.Switch(
                    AppStrings.get(R.string.bl_desativar_toque_duplo), AppStrings.get(R.string.bl_impede_trocar_o_item_da_mao),
                    AllSettings.disableDoubleTap
                )
            )
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_escala_dos_botoes), AppStrings.get(R.string.bl_tamanho_dos_botoes_na_tela),
                    AllSettings.buttonScale, 80, 250, "%"
                )
            )
            add(
                SettingItem.Switch(
                    AppStrings.get(R.string.bl_texto_dos_botoes_em_maiusculas), AppStrings.get(R.string.bl_mostra_o_texto_dos_botoes_em),
                    AllSettings.buttonAllCaps
                )
            )
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_vibracao_dos_controles), AppStrings.get(R.string.bl_duracao_da_vibracao_ao_tocar_nos),
                    AllSettings.tcVibrateDuration, 80, 500, "ms"
                )
            )
            add(SettingItem.Header("Mouse"))
            add(SettingItem.MousePreview())
            add(SettingItem.Action(AppStrings.get(R.string.bl_cursores_por_formato), AppStrings.get(R.string.bl_troque_a_mao_o_cursor_de), ACTION_MOUSE_SHAPES))
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_tamanho_do_cursor), AppStrings.get(R.string.bl_tamanho_do_cursor_virtual),
                    AllSettings.mouseScale, 25, 300, "%"
                )
            )
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_velocidade_do_cursor), AppStrings.get(R.string.bl_velocidade_do_cursor_virtual),
                    AllSettings.mouseSpeed, 25, 300, "%"
                )
            )
            add(
                SettingItem.Switch(
                    AppStrings.get(R.string.bl_mouse_virtual_ao_iniciar), AppStrings.get(R.string.bl_mostra_o_mouse_virtual_quando_o),
                    AllSettings.virtualMouseStart
                )
            )
            if (hasGyro) {
                add(SettingItem.Header(AppStrings.get(R.string.bl_giroscopio)))
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_controle_por_giroscopio), AppStrings.get(R.string.bl_move_a_camera_ao_inclinar_o),
                        AllSettings.enableGyro
                    )
                )
                val gyroOn = { AllSettings.enableGyro.getValue() }
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_sensibilidade), AppStrings.get(R.string.bl_sensibilidade_do_giroscopio),
                        AllSettings.gyroSensitivity, 25, 300, "%", visible = gyroOn
                    )
                )
                add(
                    SettingItem.Slider(
                        AppStrings.get(R.string.bl_taxa_de_amostragem), AppStrings.get(R.string.bl_intervalo_de_leitura_do_sensor),
                        AllSettings.gyroSampleRate, 5, 50, "ms", visible = gyroOn
                    )
                )
                add(
                    SettingItem.Switch(
                        AppStrings.get(R.string.bl_suavizacao), AppStrings.get(R.string.bl_suaviza_o_movimento_da_camera),
                        AllSettings.gyroSmoothing, visible = gyroOn
                    )
                )
                add(SettingItem.Switch(AppStrings.get(R.string.bl_inverter_eixo_x), AppStrings.get(R.string.bl_inverte_o_movimento_horizontal), AllSettings.gyroInvertX, visible = gyroOn))
                add(SettingItem.Switch(AppStrings.get(R.string.bl_inverter_eixo_y), AppStrings.get(R.string.bl_inverte_o_movimento_vertical), AllSettings.gyroInvertY, visible = gyroOn))
            }
            add(SettingItem.Header("Gamepad"))
            add(
                SettingItem.Slider(
                    AppStrings.get(R.string.bl_zona_morta_dos_analogicos), AppStrings.get(R.string.bl_ignora_pequenos_movimentos_dos_analogicos),
                    AllSettings.deadZoneScale, 50, 200, "%"
                )
            )
        }
    )

    private fun downloads() = SettingCategory(
        "downloads", AppStrings.get(R.string.bl_downloads_2), AppStrings.get(R.string.bl_fontes_e_verificacao), R.drawable.ic_download,
        listOf(
            SettingItem.Choice(
                AppStrings.get(R.string.bl_fonte_de_download), AppStrings.get(R.string.bl_servidor_usado_para_baixar_os_arquivos),
                AllSettings.downloadSource, listOf(AppStrings.get(R.string.bl_padrao), "BMCLAPI"), listOf("default", "bmclapi")
            ),
            SettingItem.Slider(
                AppStrings.get(R.string.bl_downloads_simultaneos), AppStrings.get(R.string.bl_numero_maximo_de_downloads_ao_mesmo),
                AllSettings.maxDownloadThreads, 1, 128, ""
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_verificar_bibliotecas), AppStrings.get(R.string.bl_confere_as_bibliotecas_do_jogo_antes),
                AllSettings.checkLibraries
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_verificar_manifesto), AppStrings.get(R.string.bl_valida_o_manifesto_de_versoes_baixado),
                AllSettings.verifyManifest
            )
        )
    )


    /** Fora dos menus de configuração do jogo: permitir o microfone e testá-lo (para mods de voz, como Simple Voice Chat). */
    private fun microphone() = SettingCategory(
        "microphone", AppStrings.get(R.string.bl_permissoes), AppStrings.get(R.string.bl_microfone_e_notificacoes), R.drawable.ic_mic,
        listOf(
            SettingItem.Header(AppStrings.get(R.string.bl_microfone)),
            SettingItem.MicTest(),
            SettingItem.Header(AppStrings.get(R.string.bl_notificacoes)),
            SettingItem.Action(
                AppStrings.get(R.string.bl_notificacoes), AppStrings.get(R.string.bl_avisa_quando_o_download_de_uma),
                ACTION_NOTIFICATION_PERMISSION,
                value = { context ->
                    if (com.matheustgp.brasillauncher.utils.DownloadNotifier.areEnabled(context)) AppStrings.get(R.string.bl_permitido) else AppStrings.get(R.string.bl_permitir)
                }
            )
        )
    )
    private fun advanced() = SettingCategory(
        "advanced", AppStrings.get(R.string.bl_avancado), AppStrings.get(R.string.bl_experimental), R.drawable.ic_setting_experimental,
        listOf(
            SettingItem.Header(AppStrings.get(R.string.bl_ferramentas)),
            SettingItem.Action(
                AppStrings.get(R.string.bl_cleaner_title), AppStrings.get(R.string.bl_cleaner_summary),
                ACTION_CLEANER
            ),
            SettingItem.Action(
                AppStrings.get(R.string.bl_executar_jar), AppStrings.get(R.string.bl_escolha_um_arquivo_jar_no_celular),
                ACTION_RUN_JAR
            ),
            SettingItem.Header(AppStrings.get(R.string.bl_experimental)),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_salvar_shaders), AppStrings.get(R.string.bl_salva_os_shaders_compilados_do_jogo),
                AllSettings.dumpShaders
            ),
            SettingItem.Switch(
                AppStrings.get(R.string.bl_afinidade_com_nucleos_grandes), AppStrings.get(R.string.bl_prioriza_os_nucleos_mais_rapidos_do),
                AllSettings.bigCoreAffinity
            )
        )
    )

    /** Mesmo cálculo do launcher original para o limite de RAM do slider. */
    private fun maxRam(context: Context): Int {
        val deviceRam = Tools.getTotalDeviceMemory(context)
        return if (Architecture.is32BitsDevice() || deviceRam < 2048) minOf(1024, deviceRam)
        else deviceRam - (if (deviceRam < 3064) 800 else 1024)
    }
}

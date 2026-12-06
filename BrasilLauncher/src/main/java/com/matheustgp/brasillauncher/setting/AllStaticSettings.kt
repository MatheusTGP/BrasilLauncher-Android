package com.matheustgp.brasillauncher.setting

// Configurações de cursor e movimento
class AllStaticSettings {
    companion object {
        @JvmField var notchSize = 0

        @JvmField var scaleFactor = AllSettings.resolutionRatio.getValue() / 100f

        /**
         * Resolução personalizada (experimental): a janela do jogo é menor que a tela e fica centralizada.
         * Com [customWindow] falso, todos os valores abaixo ficam nos padrões e nada muda no jogo.
         */
        @JvmField var customWindow = false
        @JvmField var customWidth = 0
        @JvmField var customHeight = 0
        /** Tamanho e posição (em pixels da tela) da janela do jogo. */
        @JvmField var windowViewWidth = 0
        @JvmField var windowViewHeight = 0
        @JvmField var windowLeft = 0
        @JvmField var windowTop = 0

        @JvmField var disableDoubleTap = AllSettings.disableDoubleTap.getValue()

        @JvmField var timeLongPressTrigger = AllSettings.timeLongPressTrigger.getValue()

        @JvmField var enableGyro = AllSettings.enableGyro.getValue()

        @JvmField var gyroSensitivity = AllSettings.gyroSensitivity.getValue()

        @JvmField var gyroInvertX = AllSettings.gyroInvertX.getValue()

        @JvmField var gyroInvertY = AllSettings.gyroInvertY.getValue()

        @JvmField var useControllerProxy = false
    }
}
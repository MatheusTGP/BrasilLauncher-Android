package net.kdt.pojavlaunch.customcontrols.keyboard;

import static org.lwjgl.glfw.CallbackBridge.sendKeyPress;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;

import org.lwjgl.glfw.CallbackBridge;

/** Sends keys via the CallBackBridge */
public class LwjglCharSender implements CharacterSenderStrategy {
    @Override
    public void sendBackspace() {
        // O teclado do celular (Gboard etc.) reescreve a palavra a cada letra com backspaces. Com o Ctrl de correr ainda
        // apertado por um controle (botão alternar, trava do joystick) o jogo fazia Ctrl+Backspace e apagava palavras inteiras.
        boolean left = CallbackBridge.isKeyPressed(LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL);
        boolean right = CallbackBridge.isKeyPressed(LwjglGlfwKeycode.GLFW_KEY_RIGHT_CONTROL);
        if (left) CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL, '\u0000', 0, 0, false);
        if (right) CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_RIGHT_CONTROL, '\u0000', 0, 0, false);
        CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_BACKSPACE, '\u0008', 0, 0, true);
        CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_BACKSPACE, '\u0008', 0, 0, false);
        if (left) CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL, '\u0000', 0, 0, true);
        if (right) CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_RIGHT_CONTROL, '\u0000', 0, 0, true);
    }

    @Override
    public void sendEnter() {
        sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ENTER);
    }

    @Override
    public void sendChar(char character) {
        CallbackBridge.sendChar(character, 0);
    }
}

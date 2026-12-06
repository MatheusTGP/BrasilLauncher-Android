package net.kdt.pojavlaunch.customcontrols.mouse;

import com.matheustgp.brasillauncher.controls.ScrollAccumulator;

import org.lwjgl.glfw.CallbackBridge;

public class Scroller {

    private final ScrollAccumulator mAccumulator;

    public Scroller(float mScrollThreshold) {
        mAccumulator = new ScrollAccumulator(mScrollThreshold);
    }

    /**
     * Perform a scrolling gesture.
     * Só passos inteiros são enviados ao jogo; o que sobra fica guardado para o próximo movimento. (Antes o valor
     * fracionário era enviado e a mesma fração guardada de novo, então a rolagem contava cada pedaço duas vezes.)
     * @param dx the X coordinate of the primary pointer's vector
     * @param dy the Y coordinate of the primary pointer's vector
     */
    public void performScroll(float dx, float dy) {
        if (mAccumulator.feed(dx, dy)) {
            CallbackBridge.sendScroll(mAccumulator.getTicksX(), mAccumulator.getTicksY());
        }
    }

    /**
     * Perform a scrolling gesture.
     * @param vector a 2-component vector that stores the relative position of the primary pointer.
     */
    public void performScroll(float[] vector) {
        performScroll(vector[0], vector[1]);
    }

    /**
     * Reset scroll overshoot values. Scroll overshoot makes the scrolling feel less
     * choppy, but will cause anomailes if not reset on the end of a scrolling gesture.
     */
    public void resetScrollOvershoot() {
        mAccumulator.reset();
    }
}

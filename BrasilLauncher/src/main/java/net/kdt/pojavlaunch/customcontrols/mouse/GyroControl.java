package net.kdt.pojavlaunch.customcontrols.mouse;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.WindowManager;

import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;

import net.kdt.pojavlaunch.GrabListener;

import org.lwjgl.glfw.CallbackBridge;

import java.util.Arrays;

public class GyroControl implements SensorEventListener, GrabListener {
    /* How much distance has to be moved before taking into account the gyro */
    private static final float SINGLE_AXIS_LOW_PASS_THRESHOLD = 1.13F;
    private static final float MULTI_AXIS_LOW_PASS_THRESHOLD = 1.3F;
    // Warmup period of 2 since the first read from the sensor seems to produce a bogus value,
    // which creates a far too large of a difference on the Y axis once actual sensor data comes in
    private static final int ROTATION_VECTOR_WARMUP_PERIOD = 2;

    private final WindowManager mWindowManager;
    private int mSurfaceRotation;
    private final SensorManager mSensorManager;
    private final Sensor mSensor;
    /** true: sensor de rotação de jogo (ângulo absoluto); false: giroscópio comum (velocidade angular), usado quando o aparelho não tem o primeiro. */
    private final boolean mUsesRotationVector;
    private final OrientationCorrectionListener mCorrectionListener;
    private boolean mEnabled;       // o giroscópio está ligado nas opções
    private boolean mRegistered;    // o sensor está de fato enviando leituras (só enquanto o jogo captura o cursor)
    private volatile boolean mShouldHandleEvents;
    private volatile int mWarmup;
    private long mLastTimestampNs;  // giroscópio comum: instante da leitura anterior, para integrar a velocidade angular
    private float xFactor; // -1 or 1 depending on device orientation
    private float yFactor;
    private boolean mSwapXY;

    private final float[] mPreviousRotation = new float[16];
    private final float[] mCurrentRotation = new float[16];
    private final float[] mAngleDifference = new float[3];


    /* Used to average the last values, if smoothing is enabled */
    private float[][] mAngleBuffer = new float[1][3];
    private float xTotal = 0;
    private float yTotal = 0;

    private float xAverage = 0;
    private float yAverage = 0;
    private int mHistoryIndex = -1;

    /* Store the gyro movement under the threshold */
    private float mStoredX = 0;
    private float mStoredY = 0;

    public GyroControl(Activity activity) {
        mWindowManager = activity.getWindowManager();
        mSurfaceRotation = -10;
        mSensorManager = (SensorManager) activity.getSystemService(Context.SENSOR_SERVICE);
        Sensor sensor = mSensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        mUsesRotationVector = sensor != null;
        // Sem o sensor de rotação de jogo (raro), o giroscópio comum faz o mesmo trabalho integrando a velocidade angular
        if (sensor == null) sensor = mSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        mSensor = sensor;
        mCorrectionListener = new OrientationCorrectionListener(activity);
        updateOrientation();
    }

    public void enable() {
        if(mSensor == null) return;
        // O tamanho do buffer da suavização vem da opção; lê de novo a cada ativação
        mAngleBuffer = new float[AllSettings.getGyroSmoothing().getValue() ? 2 : 1][3];
        resetDamper();
        mEnabled = true;
        mCorrectionListener.enable();
        mShouldHandleEvents = CallbackBridge.isGrabbing();
        CallbackBridge.addGrabListener(this);
        updateRegistration();
    }

    public void disable() {
        if(mSensor == null) return;
        mEnabled = false;
        updateRegistration();
        mCorrectionListener.disable();
        CallbackBridge.removeGrabListener(this);
    }

    /**
     * O sensor só fica ligado enquanto o giroscópio está ativo E o jogo captura o cursor. Nos menus e no inventário as
     * leituras eram descartadas, mas continuavam acordando o app dezenas de vezes por segundo, gastando bateria à toa.
     */
    private synchronized void updateRegistration() {
        boolean wanted = mEnabled && mShouldHandleEvents;
        if (wanted && !mRegistered) {
            mWarmup = ROTATION_VECTOR_WARMUP_PERIOD;
            mLastTimestampNs = 0;
            mSensorManager.registerListener(this, mSensor, 1000 * AllSettings.getGyroSampleRate().getValue());
            mRegistered = true;
        } else if (!wanted && mRegistered) {
            mSensorManager.unregisterListener(this);
            mRegistered = false;
            mStoredX = mStoredY = 0;
            resetDamper();
        }
    }

    @Override
    public void onSensorChanged(SensorEvent sensorEvent) {
        if (!mShouldHandleEvents) return;

        if (mUsesRotationVector) {
            // Copy the old array content
            System.arraycopy(mCurrentRotation, 0, mPreviousRotation, 0, 16);
            SensorManager.getRotationMatrixFromVector(mCurrentRotation, sensorEvent.values);

            if(mWarmup > 0){  // Setup initial position
                mWarmup--;
                return;
            }
            SensorManager.getAngleChange(mAngleDifference, mCurrentRotation, mPreviousRotation);
        } else {
            // Giroscópio comum: velocidade angular (rad/s) vezes o tempo desde a leitura anterior = ângulo percorrido.
            // Mesma convenção de getAngleChange: [1] = inclinação (eixo x do aparelho), [2] = rolagem (eixo y), com o
            // sinal invertido em relação à regra da mão direita. Se algum eixo sair ao contrário, a opção de inverter resolve.
            long now = sensorEvent.timestamp;
            long last = mLastTimestampNs;
            mLastTimestampNs = now;
            if (last == 0 || mWarmup > 0) {
                if (mWarmup > 0) mWarmup--;
                return;
            }
            float dt = (now - last) * 1e-9f;
            if (dt <= 0f || dt > 0.5f) return; // leitura atrasada demais (aparelho dormiu): descarta
            mAngleDifference[0] = 0;
            mAngleDifference[1] = -sensorEvent.values[0] * dt;
            mAngleDifference[2] = -sensorEvent.values[1] * dt;
        }
        damperValue(mAngleDifference);
        mStoredX += xAverage * 10 * AllStaticSettings.gyroSensitivity;
        mStoredY += yAverage * 10 * AllStaticSettings.gyroSensitivity;

        boolean updatePosition = false;
        float absX = Math.abs(mStoredX);
        float absY = Math.abs(mStoredY);

        if(absX + absY > MULTI_AXIS_LOW_PASS_THRESHOLD) {
            CallbackBridge.mouseX -= ((mSwapXY ? mStoredY : mStoredX) * xFactor);
            CallbackBridge.mouseY += ((mSwapXY ? mStoredX : mStoredY) * yFactor);
            mStoredX = 0;
            mStoredY = 0;
            updatePosition = true;
        } else {
            if(Math.abs(mStoredX) > SINGLE_AXIS_LOW_PASS_THRESHOLD){
                CallbackBridge.mouseX -= ((mSwapXY ? mStoredY : mStoredX) * xFactor);
                mStoredX = 0;
                updatePosition = true;
            }

            if(Math.abs(mStoredY) > SINGLE_AXIS_LOW_PASS_THRESHOLD) {
                CallbackBridge.mouseY += ((mSwapXY ? mStoredX : mStoredY) * yFactor);
                mStoredY = 0;
                updatePosition = true;
            }
        }

        if(updatePosition){
            CallbackBridge.sendCursorPos(CallbackBridge.mouseX, CallbackBridge.mouseY);
        }
    }

    /** Update the axis mapping in accordance to activity rotation, used for initial rotation */
    public void updateOrientation(){
        int rotation = mWindowManager.getDefaultDisplay().getRotation();
        mSurfaceRotation = rotation;
        switch (rotation){
            case Surface.ROTATION_0:
                mSwapXY = true;
                xFactor = 1;
                yFactor = 1;
                break;
            case Surface.ROTATION_90:
                mSwapXY = false;
                xFactor = -1;
                yFactor = 1;
                break;
            case Surface.ROTATION_180:
                mSwapXY = true;
                xFactor = -1;
                yFactor = -1;
                break;
            case Surface.ROTATION_270:
                mSwapXY = false;
                xFactor = 1;
                yFactor = -1;
                break;
        }

        if(AllStaticSettings.gyroInvertX) xFactor *= -1;
        if(AllStaticSettings.gyroInvertY) yFactor *= -1;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int i) {}

    @Override
    public void onGrabState(boolean isGrabbing) {
        mWarmup = ROTATION_VECTOR_WARMUP_PERIOD;
        mLastTimestampNs = 0;
        mShouldHandleEvents = isGrabbing;
        updateRegistration();
    }


    /**
     * Compute the moving average of the gyroscope to reduce jitter
     * @param newAngleDifference The new angle difference
     */
    private void damperValue(float[] newAngleDifference){
        mHistoryIndex ++;
        if(mHistoryIndex >= mAngleBuffer.length) mHistoryIndex = 0;

        xTotal -= mAngleBuffer[mHistoryIndex][1];
        yTotal -= mAngleBuffer[mHistoryIndex][2];

        System.arraycopy(newAngleDifference, 0, mAngleBuffer[mHistoryIndex], 0, 3);

        xTotal += mAngleBuffer[mHistoryIndex][1];
        yTotal += mAngleBuffer[mHistoryIndex][2];

        // compute the moving average
        xAverage = xTotal / mAngleBuffer.length;
        yAverage = yTotal / mAngleBuffer.length;
    }

    /** Reset the moving average data */
    private void resetDamper(){
        mHistoryIndex = -1;
        xTotal = 0;
        yTotal = 0;
        xAverage = 0;
        yAverage = 0;
        for(float[] oldAngle : mAngleBuffer){
            Arrays.fill(oldAngle, 0);
        }
    }

    class OrientationCorrectionListener extends OrientationEventListener {

        public OrientationCorrectionListener(Context context) {
            super(context, SensorManager.SENSOR_DELAY_NORMAL);
        }

        @Override
        public void onOrientationChanged(int i) {
            // Force to wait to be in game before setting factors
            // Theoretically, one could use the whole interface in portrait...
            if(!mShouldHandleEvents) return;

            if(i == OrientationEventListener.ORIENTATION_UNKNOWN) {
                return; //change nothing
            }



            switch (mSurfaceRotation){
                case Surface.ROTATION_90:
                case Surface.ROTATION_270:
                    mSwapXY = false;
                    if(225 <  i && i < 315) {
                        xFactor = -1;
                        yFactor = 1;
                    }else if(45 < i && i < 135) {
                        xFactor = 1;
                        yFactor = -1;
                    }
                    break;

                case Surface.ROTATION_0:
                case Surface.ROTATION_180:
                    mSwapXY = true;
                    if((315 < i && i <= 360) || (i < 45) ) {
                        xFactor = 1;
                        yFactor = 1;
                    }else if(135 < i && i < 225) {
                        xFactor = -1;
                        yFactor = -1;
                    }
                    break;
            }

            if(AllStaticSettings.gyroInvertX) xFactor *= -1;
            if(AllStaticSettings.gyroInvertY) yFactor *= -1;
        }
    }
}

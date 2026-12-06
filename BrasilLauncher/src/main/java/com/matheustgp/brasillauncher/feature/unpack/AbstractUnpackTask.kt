package com.matheustgp.brasillauncher.feature.unpack

abstract class AbstractUnpackTask {
    abstract fun isNeedUnpack(): Boolean
    protected var listener: OnTaskRunningListener? = null

    fun setTaskRunningListener(listener: OnTaskRunningListener) {
        this.listener = listener
    }
    abstract fun run()
}
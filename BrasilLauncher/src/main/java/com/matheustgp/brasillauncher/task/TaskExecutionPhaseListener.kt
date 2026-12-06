package com.matheustgp.brasillauncher.task

interface TaskExecutionPhaseListener {
    fun onBeforeStart() {}
    fun execute() {}
    fun onEnded() {}
    fun onFinally() {}
    fun onThrowable(throwable: Throwable) {}
}
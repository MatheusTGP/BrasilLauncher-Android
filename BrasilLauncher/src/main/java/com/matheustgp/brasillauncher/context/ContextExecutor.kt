package com.matheustgp.brasillauncher.context

import android.app.Activity
import android.app.Application
import android.content.Context
import android.widget.Toast
import com.matheustgp.brasillauncher.task.TaskExecutors
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.lifecycle.ContextExecutorTask
import java.lang.ref.WeakReference

class ContextExecutor {
    companion object {
        private var sApplication: WeakReference<Application>? = null
        private var sActivity: WeakReference<Activity>? = null

        /**
         * Set the Application that will be used to execute tasks if the Activity won't be available.
         * @param application the application to use as the fallback
         */
        @JvmStatic
        fun setApplication(application: Application) {
            this.sApplication = WeakReference(application)
        }

        /**
         * Clear the Application previously set, so that ContextExecutor will notify the user of a critical error
         * that is executing code after the application is ended by the system.
         */
        @JvmStatic
        fun clearApplication() {
            this.sApplication?.clear()
        }

        /**
         * Set the Activity that this ContextExecutor will use for executing tasks
         * @param activity the activity to be used
         */
        @JvmStatic
        fun setActivity(activity: Activity) {
            this.sActivity = WeakReference(activity)
        }

        /**
         * Clear the Activity previously set, so the ContextExecutor won't use it to execute tasks.
         */
        @JvmStatic
        fun clearActivity() {
            this.sActivity?.clear()
        }

        /**
         * Schedules a ContextExecutorTask to be executed. For more info on tasks
         * @see ContextExecutorTask
         * @param task the task to be executed
         */
        @JvmStatic
        fun executeTask(task: ContextExecutorTask) {
            execute(
                activity = { activity ->
                    task.executeWithActivity(activity)
                },
                application = { application ->
                    task.executeWithApplication(application)
                }
            )
        }

        @JvmStatic
        fun executeTaskWithAllContext(task: AllContextExecutorTask) {
            execute(
                activity = { task.execute(it) },
                application = { task.execute(it) }
            )
        }

        private fun execute(activity: (Activity) -> Unit, application: (Application) -> Unit) {
            TaskExecutors.runInUIThread {
                Tools.getWeakReference(this.sActivity)?.let {
                    activity(it)
                    return@runInUIThread
                }
                Tools.getWeakReference(this.sApplication)?.let {
                    application(it)
                    return@runInUIThread
                }
                throw RuntimeException("The Context has not been set!")
            }
        }

        /** Busca a string pela Activity guardada; se não der, tenta pela Application. */
        @JvmStatic
        fun getString(resId: Int): String {
            return (this.sActivity?.get()?.getString(resId) ?: this.sApplication?.get()?.getString(resId))!!
        }

        @JvmStatic
        fun showToast(resId: Int, duration: Int) {
            executeTaskWithAllContext { context -> Toast.makeText(context, context.getString(resId), duration).show() }
        }

        @JvmStatic
        fun showToast(string: String, duration: Int) {
            executeTaskWithAllContext { context -> Toast.makeText(context, string, duration).show() }
        }

        @JvmStatic
        fun getActivity(): Activity {
            return this.sActivity?.get() ?: throw RuntimeException("Activity does not exist.")
        }

        @JvmStatic
        fun getApplication(): Application {
            return this.sApplication?.get() ?: throw RuntimeException("Application does not exist.")
        }
    }

    /**
     * A AllContextExecutorTask is a task that can dynamically change its behavior, based on the context
     * used for its execution. This can be used to implement for ex. error/finish notifications from
     * background threads that may live with the Service after the activity that started them died.
     */
    fun interface AllContextExecutorTask {
        fun execute(context: Context)
    }
}
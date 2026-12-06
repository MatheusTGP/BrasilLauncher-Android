package com.matheustgp.brasillauncher

import android.content.Context
import com.matheustgp.brasillauncher.InfoDistributor.APP_NAME

class InfoCenter {
    companion object {
        @JvmStatic
        fun replaceName(context: Context, resString: Int): String = context.getString(resString, APP_NAME)
    }
}

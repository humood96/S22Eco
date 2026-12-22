package com.s22eco.app

import android.app.Application
import com.topjohnwu.superuser.Shell

class S22EcoApp : Application() {
    companion object {
        init {
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(15)
            )
        }
    }
}

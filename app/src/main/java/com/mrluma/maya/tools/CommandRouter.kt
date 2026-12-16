package com.mrluma.maya.tools

import com.mrluma.maya.MayaApp

object CommandRouter {
    /** Delegates to the ActionEngine so all text, voice, and global assistant inputs share one verified pipeline. */
    suspend fun tryHandle(app: MayaApp, raw: String): String? = ActionEngine.tryHandle(app, raw)
}

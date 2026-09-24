package app.taigaclient.android

import android.app.Application
import app.taigaclient.feature.TaigaApp
import app.taigaclient.model.Project
import java.util.concurrent.ConcurrentHashMap

class TaigaApplication : Application() {
    lateinit var taiga: TaigaApp
        internal set

    /**
     * Last loaded detail of each project. Screens inside a project read it synchronously so they
     * render immediately instead of each re-fetching the (large) project detail.
     */
    val projectCache = ConcurrentHashMap<Long, Project>()

    override fun onCreate() {
        super.onCreate()
        taiga = TaigaApp(AndroidSecureStore(this))
    }
}

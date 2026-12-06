package com.aquanode.music

import android.app.Application
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.fx.FxCatalog
import com.aquanode.music.fx.FxChain
import com.aquanode.music.player.PlayerController

class App : Application() {
    lateinit var player: PlayerController
        private set
    lateinit var fx: FxChain
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReport.install(this)
        BuildConfigInfo.version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        CrashReport.crumb("app started")
        com.aquanode.music.ui.Collapse.init(this)
        com.aquanode.music.ui.LevelBars.init(this)
        player = PlayerController(this)          // creates the native engine
        FxCatalog.load(NativeEngine.catalog())
        fx = FxChain(this).also { it.restore() }
        fx.onScratchOff = { player.scratchEnd() }
        com.aquanode.music.fx.Recording.init(this)
        com.aquanode.music.fx.Recording.onSaved = { player.rescan() }
    }
}

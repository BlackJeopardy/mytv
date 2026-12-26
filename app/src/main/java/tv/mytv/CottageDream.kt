package tv.mytv

import android.service.dreams.DreamService

/**
 * MyTV's screen saver: the Woodland Cottage scene for today's season and time of day.
 * Installing MyTV doesn't turn it on; it's chosen in the TV's own screen saver settings.
 * Any button on the remote ends it, as with any Android TV screen saver.
 */
class CottageDream : DreamService() {
    private var scene: CottageScene? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        scene = CottageScene(this).also { it.easeInClock = true; setContentView(it.root) }
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); scene?.start() }
    override fun onDreamingStopped() { scene?.stop(); super.onDreamingStopped() }
    override fun onDetachedFromWindow() { scene?.stop(); scene = null; super.onDetachedFromWindow() }
}

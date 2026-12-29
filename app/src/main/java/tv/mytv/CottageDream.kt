package tv.mytv

import android.service.dreams.DreamService

/**
 * MyTV's screen saver: any of the Home backgrounds (see [Saver]; by default the same one Home shows). The class keeps its old name because the TV's
 * screen saver setting points to it.
 * Installing MyTV doesn't turn it on; it's chosen in the TV's own screen saver settings.
 * Any button on the remote ends it, as with any Android TV screen saver.
 */
class CottageDream : DreamService() {
    private var scene: CottageScene? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Interactive so the number keys can open a favorite straight from the screen saver;
        // every other button just ends it, as usual.
        isInteractive = true
        isFullscreen = true
        isScreenBright = true
        scene = CottageScene(this).also { it.easeInClock = true; setContentView(it.root) }
    }

    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (e.action == android.view.KeyEvent.ACTION_UP) {
            val n = Favorites.number(e.keyCode)
            val open = if (n > 0) Favorites.launchIntent(this, n) else null
            if (open != null) try { startActivity(open) } catch (_: Exception) { }
            finish()
        }
        return true
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); scene?.start() }
    override fun onDreamingStopped() { scene?.stop(); super.onDreamingStopped() }
    override fun onDetachedFromWindow() { scene?.stop(); scene = null; super.onDetachedFromWindow() }
}

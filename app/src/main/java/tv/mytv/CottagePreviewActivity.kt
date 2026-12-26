package tv.mytv

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent

/**
 * Shows the screen saver full screen without waiting for the TV to go idle. Any button closes it.
 * Extras: timelapse=true steps through all 24 pictures; set=<spring|…|christmas> and stage=<0..3> hold one.
 */
class CottagePreviewActivity : Activity() {
    private lateinit var scene: CottageScene

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        scene = CottageScene(this)
        scene.timelapse = intent.getBooleanExtra("timelapse", false)
        val set = intent.getStringExtra("set")?.let { k -> Cottage.Set.values().firstOrNull { it.key == k } }
        if (set != null) scene.fixed = set to intent.getIntExtra("stage", Cottage.DAY).coerceIn(0, 3)
        setContentView(scene.root)
    }

    override fun onResume() { super.onResume(); scene.start() }
    override fun onPause() { scene.stop(); super.onPause() }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP) finish()
        return true
    }
}

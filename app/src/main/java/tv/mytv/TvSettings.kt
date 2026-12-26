package tv.mytv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Opens the TV's own settings screens. Each entry lists candidates, most specific first; the first one
 * this TV actually has is used, and the main Settings screen is the last resort. The Sony-specific
 * entries are confirmed on the TV itself.
 */
object TvSettings {
    enum class Screen { INPUTS, CEC, RENAME, DEVICES, PICTURE, SOUND, NETWORK, SLEEP, ABOUT, RESTART }

    // Sony screens (checked on the XBR-55X850D, Android 8) come first; the stock Android ones follow.
    private const val TV = "com.android.tv.settings"
    private const val SONY = "com.sony.dtv.settings"

    private val CANDIDATES: Map<Screen, List<Intent>> = mapOf(
        Screen.INPUTS to listOf(
            comp(TV, "$SONY.externalinputs.ExternalInputsActivity"),
            comp(TV, "com.android.tv.settings.inputs.InputsActivity"),
        ),
        // Sony calls HDMI-CEC "BRAVIA Sync"; it lives in External inputs.
        Screen.CEC to listOf(
            comp(TV, "$SONY.externalinputs.ExternalInputsActivity"),
            Intent("android.settings.HDMI_CEC_SETTINGS"),
        ),
        Screen.RENAME to listOf(
            comp(TV, "$SONY.externalinputs.HdmiListActivity"),
            comp(TV, "$SONY.externalinputs.ExternalInputsActivity"),
            comp(TV, "com.android.tv.settings.inputs.InputsActivity"),
        ),
        Screen.DEVICES to listOf(
            comp(TV, "$SONY.externalinputs.ExternalInputsActivity"),
            Intent("android.settings.HDMI_CEC_SETTINGS"),
        ),
        Screen.PICTURE to listOf(comp(TV, "$SONY.picture.PictureSettingsActivity"), Intent("android.settings.DISPLAY_SETTINGS")),
        // Sony's own Sound screen (sound.SoundActivity, also what SOUND_SETTINGS opens) crashes on this firmware:
        // its code is missing. Sony's main Settings panel opens fine and has Sound in it.
        Screen.SOUND to listOf(comp(TV, "$SONY.MainSettings")),
        Screen.NETWORK to listOf(comp(TV, "$SONY.connectivity.NetworkActivity"), Intent(Settings.ACTION_WIFI_SETTINGS)),
        Screen.SLEEP to listOf(comp("com.sony.dtv.timers", "com.sony.dtv.activity.TimersMainActivity"), Intent(Settings.ACTION_DATE_SETTINGS)),
        Screen.ABOUT to listOf(comp(TV, "$SONY.about.AboutActivity"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)),
        // Apps can't restart the TV themselves; Sony's Restart is in About.
        Screen.RESTART to listOf(comp(TV, "$SONY.about.AboutActivity"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)),
    )

    private fun comp(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    fun open(ctx: Context, screen: Screen): Boolean {
        val pm = ctx.packageManager
        for (i in CANDIDATES[screen].orEmpty() + Intent(Settings.ACTION_SETTINGS)) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(pm) == null) continue
            try { ctx.startActivity(i); return true } catch (_: Exception) { }
        }
        return false
    }
}

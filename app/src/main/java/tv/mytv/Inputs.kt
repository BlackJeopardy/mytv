package tv.mytv

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

/** The TV's physical inputs (HDMI 1–4 and AV), what's plugged into each, and switching to them. */
object Inputs {

    class Port(
        val id: String?,            // null in the emulator demo
        val portName: String,       // "HDMI 3"
        val device: String,         // "Wii", "Receiver", "Nothing connected"
        val profile: Profile,
        val connected: Boolean,
        val chosenByUser: Boolean,
    )

    private const val PREFS = "inputs"

    fun override(ctx: Context, id: String): Profile? =
        Profile.of(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(id, null))

    fun setOverride(ctx: Context, id: String, p: Profile?) {
        val e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (p == null) e.remove(id) else e.putString(id, p.key)
        e.apply()
    }

    fun load(ctx: Context, demo: Boolean): List<Port> {
        if (demo) return DEMO
        val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        val all: List<TvInputInfo> = try { tim.tvInputList } catch (_: Exception) { emptyList() }
        val physical = all.filter { it.parentId == null && it.type in KINDS }
            .sortedWith(compareBy({ if (it.type == TvInputInfo.TYPE_HDMI) 0 else 1 }, { portNumber(it.id) }, { it.id }))
        return physical.map { info ->
            val state = try { tim.getInputState(info.id) } catch (_: Exception) { TvInputManager.INPUT_STATE_DISCONNECTED }
            val connected = state != TvInputManager.INPUT_STATE_DISCONNECTED
            val hdmi = info.type == TvInputInfo.TYPE_HDMI
            val defaultName = info.loadLabel(ctx).toString().trim().ifEmpty {
                if (hdmi) "HDMI ${portNumber(info.id)}" else "AV"
            }
            val custom = info.loadCustomLabel(ctx)?.toString()?.trim().orEmpty()
            // HDMI-CEC devices (PS5, receivers…) appear as child inputs of the port.
            val cec = all.filter { it.parentId == info.id }.map { it.loadLabel(ctx).toString().trim() }.filter { it.isNotEmpty() }
            val user = override(ctx, info.id)
            // The name you gave the port wins; several CEC devices on one port means a receiver or switch
            // with things plugged into it (e.g. a PS5 and a Blu-ray player behind an AV amp).
            val guessed = Profile.guess(listOf(custom))
                ?: if (cec.size >= 2) Profile.RECEIVER else Profile.guess(cec)
            val profile = user ?: when {
                !hdmi -> Profile.AV
                guessed != null -> guessed
                connected -> Profile.DEVICE
                else -> Profile.NONE
            }
            val device = when {
                profile == Profile.NONE -> "Nothing connected"
                profile == Profile.AV -> if (connected) "Legacy" else "Nothing connected"
                profile == Profile.DEVICE -> (cec.firstOrNull() ?: custom.takeIf { it.isNotEmpty() && it != defaultName } ?: "Device")
                else -> profile.title
            } + behind(profile, cec)
            Port(info.id, defaultName, device, profile, connected, user != null)
        }
    }

    /** For a receiver, the devices plugged into it, e.g. " · PS5, BDP-S3500". */
    private fun behind(profile: Profile, cec: List<String>): String {
        if (profile != Profile.RECEIVER || cec.isEmpty()) return ""
        return " · " + cec.joinToString(", ") { if (Profile.guess(listOf(it)) == Profile.PS5 && it.contains("5")) "PS5" else it }
    }

    fun switchTo(ctx: Context, port: Port): Boolean {
        val id = port.id ?: return false
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) { false }
    }

    private val KINDS = setOf(
        TvInputInfo.TYPE_HDMI, TvInputInfo.TYPE_COMPOSITE, TvInputInfo.TYPE_COMPONENT,
        TvInputInfo.TYPE_SVIDEO, TvInputInfo.TYPE_SCART, TvInputInfo.TYPE_VGA, TvInputInfo.TYPE_DVI,
    )

    private fun portNumber(id: String): Int = Regex("(\\d+)$").find(id)?.groupValues?.get(1)?.toIntOrNull() ?: 99

    /** Emulator preview only: the user's real line-up, plus a PS5 on HDMI 1 to show that profile. */
    private val DEMO = listOf(
        Port(null, "HDMI 1", "PlayStation 5", Profile.PS5, true, false),
        Port(null, "HDMI 2", "Nothing connected", Profile.NONE, false, false),
        Port(null, "HDMI 3", "Wii", Profile.WII, true, false),
        Port(null, "HDMI 4", "Receiver", Profile.RECEIVER, true, false),
        Port(null, "AV", "Nothing connected", Profile.AV, false, false),
    )
}

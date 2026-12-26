package tv.mytv

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** What is plugged into an input. Each has its own original drawing and card tint. */
enum class Profile(val key: String, val title: String, val tint: Int) {
    NONE("none", "Nothing connected", 0xFF2A3145.toInt()),
    DEVICE("device", "Device", 0xFF3A4A6B.toInt()),
    WII("wii", "Wii", 0xFF3B8EEA.toInt()),
    PS5("ps5", "PlayStation 5", 0xFF3D63FF.toInt()),
    XBOX("xbox", "Xbox", 0xFF2E9E3E.toInt()),
    SWITCH("switch", "Nintendo Switch", 0xFFE4002B.toInt()),
    RECEIVER("receiver", "Receiver", 0xFFC88A2E.toInt()),
    CABLE("cable", "Cable / Satellite", 0xFF7A3FD0.toInt()),
    PC("pc", "PC", 0xFF2F6FD6.toInt()),
    STREAMER("streamer", "Streaming box", 0xFF5A6378.toInt()),
    DISC("disc", "Blu-ray / DVD", 0xFF3A7CA5.toInt()),
    AV("av", "Legacy", 0xFF8A6A3A.toInt());

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key }

        /** Guess from the names the TV knows: the input's label and any HDMI-CEC device names. */
        fun guess(names: List<String>): Profile? {
            val s = names.joinToString(" ").lowercase()
            fun has(vararg w: String) = w.any { s.contains(it) }
            return when {
                has("ps5", "playstation 5", "playstation5") -> PS5
                has("playstation", "ps4", "ps3") -> PS5
                has("xbox") -> XBOX
                has("wii") -> WII
                has("switch", "nintendo") -> SWITCH
                has("rcvr", "receiver", "avr", "amplifier", "denon", "yamaha", "onkyo", "marantz", "pioneer", "str-", "soundbar", "sound bar", "sonos", "bose") -> RECEIVER
                has("cable", "sat", "dvr", "tivo", "directv", "xfinity", "dish", "spectrum", "set-top", "stb") -> CABLE
                has("pc", "computer", "laptop", "mac", "desktop") -> PC
                has("apple tv", "roku", "fire tv", "firetv", "chromecast", "shield") -> STREAMER
                has("blu-ray", "bluray", "blu ray", "dvd", "bdp", "disc") -> DISC
                else -> null
            }
        }
    }
}

/** Draws a stylized, original illustration of a [Profile] (no logos or product photos). */
class DeviceArt(ctx: Context) : View(ctx) {
    var profile: Profile = Profile.NONE
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val u = minOf(width, height).toFloat()          // drawing unit
        val cx = width / 2f; val cy = height / 2f
        p.shader = null; p.style = Paint.Style.FILL; p.strokeWidth = 0f
        when (profile) {
            Profile.WII -> {
                // Slim upright console on a stand, with a blue glow along the disc slot.
                rect(c, cx - u * 0.11f, cy - u * 0.40f, cx + u * 0.11f, cy + u * 0.34f, u * 0.05f, 0xFFF2F4F7.toInt(), 0xFFC9CED8.toInt())
                fill(0xFF3B8EEA.toInt()); r.set(cx - u * 0.015f, cy - u * 0.33f, cx + u * 0.015f, cy + u * 0.06f); c.drawRoundRect(r, u * 0.02f, u * 0.02f, p)
                fill(0xFFB9C0CC.toInt()); r.set(cx - u * 0.20f, cy + u * 0.34f, cx + u * 0.20f, cy + u * 0.40f); c.drawRoundRect(r, u * 0.03f, u * 0.03f, p)
                fill(0xFF9AA3B2.toInt()); c.drawCircle(cx, cy + u * 0.20f, u * 0.025f, p)
            }
            Profile.PS5 -> {
                // Tall console: black core between two curved white wings.
                fill(0xFF14171F.toInt()); r.set(cx - u * 0.07f, cy - u * 0.42f, cx + u * 0.07f, cy + u * 0.40f); c.drawRoundRect(r, u * 0.03f, u * 0.03f, p)
                wing(c, cx - u * 0.07f, cy, u, -1f)
                wing(c, cx + u * 0.07f, cy, u, 1f)
                fill(0xFF3D63FF.toInt()); r.set(cx - u * 0.012f, cy - u * 0.38f, cx + u * 0.012f, cy + u * 0.36f); c.drawRect(r, p)
                fill(0xFF0B0D12.toInt()); r.set(cx - u * 0.24f, cy + u * 0.40f, cx + u * 0.24f, cy + u * 0.44f); c.drawRoundRect(r, u * 0.02f, u * 0.02f, p)
            }
            Profile.XBOX -> {
                rect(c, cx - u * 0.17f, cy - u * 0.36f, cx + u * 0.17f, cy + u * 0.40f, u * 0.03f, 0xFF20242B.toInt(), 0xFF0E1014.toInt())
                fill(0xFF0A0B0D.toInt()); c.drawCircle(cx, cy - u * 0.36f, u * 0.13f, p)
                fill(0xFF2E9E3E.toInt()); c.drawCircle(cx, cy - u * 0.36f, u * 0.10f, p)
                fill(0xFF0A0B0D.toInt()); c.drawCircle(cx, cy - u * 0.36f, u * 0.085f, p)
                fill(0xFFE8ECF2.toInt()); c.drawCircle(cx - u * 0.10f, cy - u * 0.20f, u * 0.015f, p)
            }
            Profile.SWITCH -> {
                fill(0xFFE4002B.toInt()); r.set(cx - u * 0.40f, cy - u * 0.20f, cx - u * 0.25f, cy + u * 0.20f); c.drawRoundRect(r, u * 0.07f, u * 0.07f, p)
                fill(0xFF00A6E0.toInt()); r.set(cx + u * 0.25f, cy - u * 0.20f, cx + u * 0.40f, cy + u * 0.20f); c.drawRoundRect(r, u * 0.07f, u * 0.07f, p)
                fill(0xFF1B1E24.toInt()); r.set(cx - u * 0.26f, cy - u * 0.20f, cx + u * 0.26f, cy + u * 0.20f); c.drawRect(r, p)
                fill(0xFF3A4252.toInt()); r.set(cx - u * 0.21f, cy - u * 0.15f, cx + u * 0.21f, cy + u * 0.15f); c.drawRect(r, p)
            }
            Profile.RECEIVER -> {
                rect(c, cx - u * 0.44f, cy - u * 0.16f, cx + u * 0.44f, cy + u * 0.16f, u * 0.03f, 0xFF2A2D33.toInt(), 0xFF121418.toInt())
                fill(0xFF0B2A3A.toInt()); r.set(cx - u * 0.18f, cy - u * 0.07f, cx + u * 0.18f, cy + u * 0.03f); c.drawRoundRect(r, u * 0.01f, u * 0.01f, p)
                fill(0xFF4FD1FF.toInt()); r.set(cx - u * 0.14f, cy - u * 0.035f, cx + u * 0.06f, cy - u * 0.005f); c.drawRect(r, p)
                fill(0xFF8A8F99.toInt()); c.drawCircle(cx + u * 0.31f, cy - u * 0.01f, u * 0.09f, p)
                fill(0xFF5A5F69.toInt()); c.drawCircle(cx + u * 0.31f, cy - u * 0.01f, u * 0.065f, p)
                fill(0xFF8A8F99.toInt()); c.drawCircle(cx - u * 0.33f, cy - u * 0.01f, u * 0.045f, p)
                fill(0xFFC88A2E.toInt()); r.set(cx - u * 0.18f, cy + u * 0.08f, cx + u * 0.18f, cy + u * 0.10f); c.drawRect(r, p)
            }
            Profile.CABLE -> {
                rect(c, cx - u * 0.40f, cy - u * 0.09f, cx + u * 0.40f, cy + u * 0.09f, u * 0.03f, 0xFF3A3F4B.toInt(), 0xFF1A1D24.toInt())
                fill(0xFF1F2530.toInt()); r.set(cx - u * 0.40f, cy - u * 0.02f, cx + u * 0.40f, cy + u * 0.0f); c.drawRect(r, p)
                fill(0xFF2EE07A.toInt()); c.drawCircle(cx + u * 0.30f, cy + u * 0.035f, u * 0.015f, p)
                fill(0xFFB9C0CC.toInt()); r.set(cx - u * 0.30f, cy + u * 0.03f, cx - u * 0.12f, cy + u * 0.045f); c.drawRect(r, p)
            }
            Profile.PC -> {
                rect(c, cx - u * 0.36f, cy - u * 0.28f, cx + u * 0.36f, cy + u * 0.16f, u * 0.03f, 0xFF2B3240.toInt(), 0xFF151A22.toInt())
                p.shader = LinearGradient(0f, cy - u * 0.24f, 0f, cy + u * 0.12f, 0xFF4C8DFF.toInt(), 0xFF1B3A7A.toInt(), Shader.TileMode.CLAMP)
                r.set(cx - u * 0.32f, cy - u * 0.24f, cx + u * 0.32f, cy + u * 0.12f); c.drawRect(r, p); p.shader = null
                fill(0xFF8A93A3.toInt()); r.set(cx - u * 0.04f, cy + u * 0.16f, cx + u * 0.04f, cy + u * 0.28f); c.drawRect(r, p)
                r.set(cx - u * 0.18f, cy + u * 0.28f, cx + u * 0.18f, cy + u * 0.31f); c.drawRoundRect(r, u * 0.015f, u * 0.015f, p)
            }
            Profile.STREAMER -> {
                rect(c, cx - u * 0.20f, cy - u * 0.08f, cx + u * 0.20f, cy + u * 0.10f, u * 0.06f, 0xFF2B2F36.toInt(), 0xFF101215.toInt())
                fill(0xFFE8ECF2.toInt()); c.drawCircle(cx, cy + u * 0.01f, u * 0.012f, p)
            }
            Profile.DISC -> {
                rect(c, cx - u * 0.42f, cy - u * 0.08f, cx + u * 0.42f, cy + u * 0.08f, u * 0.02f, 0xFF2E333C.toInt(), 0xFF14171C.toInt())
                fill(0xFF0E1014.toInt()); r.set(cx - u * 0.30f, cy - u * 0.02f, cx + u * 0.05f, cy + u * 0.005f); c.drawRect(r, p)
                fill(0xFF3A7CA5.toInt()); c.drawCircle(cx + u * 0.28f, cy, u * 0.02f, p)
            }
            Profile.AV -> {
                // Three classic RCA jacks: yellow, white, red.
                for ((i, col) in intArrayOf(0xFFF2C230.toInt(), 0xFFF2F4F7.toInt(), 0xFFE04545.toInt()).withIndex()) {
                    val x = cx + (i - 1) * u * 0.24f
                    fill(col); c.drawCircle(x, cy, u * 0.09f, p)
                    fill(0xFF1A1D24.toInt()); c.drawCircle(x, cy, u * 0.045f, p)
                }
            }
            Profile.DEVICE, Profile.NONE -> {
                // A plain HDMI plug: solid when something is connected, an outline when empty.
                val outline = profile == Profile.NONE
                p.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
                p.strokeWidth = u * 0.025f
                p.color = if (outline) 0xFF5B6478.toInt() else 0xFFD6DBE5.toInt()
                val path = android.graphics.Path().apply {
                    moveTo(cx - u * 0.26f, cy - u * 0.10f); lineTo(cx + u * 0.26f, cy - u * 0.10f)
                    lineTo(cx + u * 0.26f, cy + u * 0.02f); lineTo(cx + u * 0.18f, cy + u * 0.10f)
                    lineTo(cx - u * 0.18f, cy + u * 0.10f); lineTo(cx - u * 0.26f, cy + u * 0.02f); close()
                }
                c.drawPath(path, p)
                if (!outline) {
                    fill(0xFF2A3145.toInt()); r.set(cx - u * 0.18f, cy - u * 0.04f, cx + u * 0.18f, cy + u * 0.02f); c.drawRect(r, p)
                }
            }
        }
    }

    private fun fill(color: Int) { p.shader = null; p.style = Paint.Style.FILL; p.color = color }

    private fun rect(c: Canvas, l: Float, t: Float, rr: Float, b: Float, radius: Float, top: Int, bottom: Int) {
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, t, 0f, b, top, bottom, Shader.TileMode.CLAMP)
        r.set(l, t, rr, b)
        c.drawRoundRect(r, radius, radius, p)
        p.shader = null
    }

    private fun wing(c: Canvas, x: Float, cy: Float, u: Float, dir: Float) {
        val path = android.graphics.Path().apply {
            moveTo(x, cy - u * 0.42f)
            cubicTo(x + dir * u * 0.16f, cy - u * 0.40f, x + dir * u * 0.20f, cy - u * 0.10f, x + dir * u * 0.17f, cy + u * 0.38f)
            lineTo(x, cy + u * 0.40f); close()
        }
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(x, 0f, x + dir * u * 0.2f, 0f, 0xFFFFFFFF.toInt(), 0xFFC9CED8.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null
    }
}

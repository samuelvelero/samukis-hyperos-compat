package xyz.samukis.hyperoscompat.island

import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.ActionRole

/** Colour and glyph of each button role, shared by the real island and the editor's preview. */
object IslandStyle {
    fun colorFor(role: ActionRole) = when (role) {
        ActionRole.DECLINE, ActionRole.HANGUP, ActionRole.CANCEL -> "#FF3B30"
        ActionRole.ANSWER, ActionRole.JOIN, ActionRole.CALL -> "#34C759"
        ActionRole.UNMUTE -> "#FF9F0A" // currently muted: warm so it stands out
        else -> "#3A3A3C"
    }

    fun glyphFor(role: ActionRole) = when (role) {
        ActionRole.DECLINE, ActionRole.HANGUP -> R.drawable.ic_call_end
        ActionRole.ANSWER, ActionRole.CALL -> R.drawable.ic_call
        ActionRole.JOIN -> R.drawable.ic_videocam
        ActionRole.MUTE -> R.drawable.ic_mic
        ActionRole.UNMUTE -> R.drawable.ic_mic_off
        ActionRole.CAMERA -> R.drawable.ic_videocam
        ActionRole.SPEAKER -> R.drawable.ic_speaker
        ActionRole.CANCEL -> R.drawable.ic_close
        ActionRole.PAUSE -> R.drawable.ic_pause
        ActionRole.RESUME -> R.drawable.ic_play
        ActionRole.SHARE -> R.drawable.ic_share
        ActionRole.MESSAGE -> R.drawable.ic_chat
        ActionRole.DEAFEN, ActionRole.OTHER -> R.drawable.ic_stat_island
    }

    /** Text on a chip of colour [hex]: black on the light ones (white is Uber's accent). */
    fun onColor(hex: String): String = try {
        if (ColorUtils.calculateLuminance(hex.toColorInt()) > 0.5) "#000000" else "#FFFFFF"
    } catch (_: Exception) {
        "#FFFFFF"
    }
}

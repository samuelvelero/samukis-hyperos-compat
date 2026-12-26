package xyz.samukis.hyperoscompat.bridge

import androidx.annotation.StringRes
import xyz.samukis.hyperoscompat.R

/**
 * A moment a translator recognises by itself ("driver arrived", "in call"). Each one is a built-in
 * rule in the editor: the user can switch it off or change how its island looks.
 */
enum class Scene(
    @StringRes val titleRes: Int,
    /** Plain-words explanation of what triggers it. */
    @StringRes val whenRes: Int,
    /** Calls and recordings still get an island while Do Not Disturb is respected. */
    val isCall: Boolean = false,
    /** Values this moment offers besides the ones every notification has. */
    val vars: List<Var> = emptyList(),
) {
    CALL_INCOMING(R.string.scene_call_incoming, R.string.scene_call_incoming_when, isCall = true),
    CALL_ONGOING(R.string.scene_call_ongoing, R.string.scene_call_ongoing_when, isCall = true, vars = listOf(Var.CALL)),
    VOICE_NOTE(R.string.scene_voice_note, R.string.scene_voice_note_when, isCall = true),
    MEETING_SOON(R.string.scene_meeting_soon, R.string.scene_meeting_soon_when),
    RIDE_SEARCHING(R.string.scene_ride_searching, R.string.scene_ride_searching_when),
    RIDE_PICKUP(R.string.scene_ride_pickup, R.string.scene_ride_pickup_when, vars = listOf(Var.PIN, Var.PLATE, Var.VEHICLE)),
    RIDE_ARRIVED(R.string.scene_ride_arrived, R.string.scene_ride_arrived_when, vars = listOf(Var.PIN, Var.PLATE, Var.VEHICLE)),
    RIDE_TRIP(R.string.scene_ride_trip, R.string.scene_ride_trip_when, vars = listOf(Var.PLATE, Var.VEHICLE, Var.DESTINATION)),
    ORDER(R.string.scene_order, R.string.scene_order_when),
    ORDER_DONE(R.string.scene_order_done, R.string.scene_order_done_when),
    TRANSFER(R.string.scene_transfer, R.string.scene_transfer_when),
    TRANSFERS(R.string.scene_transfers, R.string.scene_transfers_when, vars = listOf(Var.COUNT)),
}

/** A value the user can drop into an island text. Stored as `{key}`, shown with its translated name. */
enum class Var(val key: String, @StringRes val labelRes: Int) {
    TITLE("title", R.string.var_title),
    TEXT("text", R.string.var_text),
    SUBTEXT("subtext", R.string.var_subtext),
    APP("app", R.string.var_app),
    MINUTES("minutes", R.string.var_minutes),
    CLOCK("clock", R.string.var_clock),
    PERCENT("percent", R.string.var_percent),
    CALL("call", R.string.var_call),
    PIN("pin", R.string.var_pin),
    PLATE("plate", R.string.var_plate),
    VEHICLE("vehicle", R.string.var_vehicle),
    DESTINATION("destination", R.string.var_destination),
    COUNT("count", R.string.var_count);

    companion object {
        /** Available for any notification. */
        val COMMON = listOf(TITLE, TEXT, SUBTEXT, APP, MINUTES, CLOCK, PERCENT)
    }
}

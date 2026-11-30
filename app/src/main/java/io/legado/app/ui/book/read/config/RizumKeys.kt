package io.legado.app.ui.book.read.config

import android.content.Context
import android.view.KeyEvent
import androidx.annotation.StringRes
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefString

/**
 * Rizum: reader actions bound to phone keys (按键设置), so a keypad phone needs no Key Mapper in the reader. Page turns
 * keep upstream's prefs (prevKeyCodes, nextKeyCodes: key codes joined by commas); the other actions use the same
 * format under their own keys. A key belongs to one action at most.
 */
object RizumKeys {

    enum class Action(val pref: String, @StringRes val title: Int) {
        PREV(PreferKey.prevKeys, R.string.prev_page_key),
        NEXT(PreferKey.nextKeys, R.string.next_page_key),
        REVIEWS("rizumKeyReviews", R.string.rizum_key_reviews),
        READ_ALOUD("rizumKeyReadAloud", R.string.rizum_key_read_aloud),
        READ_ALOUD_PREV("rizumKeyReadAloudPrev", R.string.rizum_key_read_aloud_prev),
        READ_ALOUD_NEXT("rizumKeyReadAloudNext", R.string.rizum_key_read_aloud_next),
        READ_FROM_HERE("rizumKeyReadFromHere", R.string.read_aloud_from_here),
        BACK_TO_SPEECH("rizumKeyBackToSpeech", R.string.rizum_key_back_to_speech),
        MENU("rizumKeyMenu", R.string.menu),
    }

    fun keys(context: Context, action: Action): List<Int> =
        context.getPrefString(action.pref).orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }

    /** Adds the key to the action, or takes it off if it was there; it leaves any other action. */
    fun toggle(context: Context, action: Action, keyCode: Int) {
        Action.entries.forEach { other ->
            val keys = keys(context, other)
            val next = when {
                other == action && keyCode in keys -> keys - keyCode
                other == action -> keys + keyCode
                else -> keys - keyCode
            }
            if (next != keys) context.putPrefString(other.pref, next.joinToString(","))
        }
    }

    fun clear(context: Context) {
        Action.entries.forEach { context.putPrefString(it.pref, "") }
    }

    fun actionOf(context: Context, keyCode: Int): Action? {
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return null
        return Action.entries.firstOrNull { keyCode in keys(context, it) }
    }

    /** A key's name as Android gives it, without the KEYCODE_ prefix (DPAD_LEFT, CALL, 1). */
    fun name(keyCode: Int): String = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
}

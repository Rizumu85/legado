package io.legado.app.ui.book.read.config

import android.content.Context
import android.view.KeyEvent
import androidx.annotation.StringRes
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.service.BaseReadAloudService
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefString

/**
 * Rizum: reader actions bound to phone keys (按键设置), so a keypad phone needs no Key Mapper in the reader. Page turns
 * keep upstream's prefs (prevKeyCodes, nextKeyCodes: key codes joined by commas); the other actions use the same
 * format under their own keys. A key belongs to one action at most, except that the 朗读 paragraph steps, which
 * only act while reading aloud, may share a key with an action for the rest of the time (* skips back a paragraph
 * while reading aloud and turns back a page otherwise).
 */
object RizumKeys {

    /** 段落聚焦 (reader setting): marks one paragraph while not reading aloud; see ReadBookActivity. */
    const val PARAGRAPH_FOCUS = "rizumParagraphFocus"

    enum class Action(val pref: String, @StringRes val title: Int) {
        PREV(PreferKey.prevKeys, R.string.prev_page_key),
        NEXT(PreferKey.nextKeys, R.string.next_page_key),
        REVIEWS("rizumKeyReviews", R.string.rizum_key_reviews),
        READ_ALOUD("rizumKeyReadAloud", R.string.rizum_key_read_aloud),
        READ_ALOUD_PREV("rizumKeyReadAloudPrev", R.string.rizum_key_read_aloud_prev),
        READ_ALOUD_NEXT("rizumKeyReadAloudNext", R.string.rizum_key_read_aloud_next),
        READ_FROM_HERE("rizumKeyReadFromHere", R.string.read_aloud_from_here),
        BACK_TO_SPEECH("rizumKeyBackToSpeech", R.string.rizum_key_back_to_speech),
        MENU("rizumKeyMenu", R.string.menu);

        val whileReadingAloud get() = this == READ_ALOUD_PREV || this == READ_ALOUD_NEXT
    }

    fun keys(context: Context, action: Action): List<Int> =
        context.getPrefString(action.pref).orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }

    /** Adds the key to the action, or takes it off if it was there; it leaves any other action it would clash with. */
    fun toggle(context: Context, action: Action, keyCode: Int) {
        Action.entries.forEach { other ->
            val keys = keys(context, other)
            val next = when {
                other == action && keyCode in keys -> keys - keyCode
                other == action -> keys + keyCode
                other.whileReadingAloud == action.whileReadingAloud -> keys - keyCode
                else -> keys
            }
            if (next != keys) context.putPrefString(other.pref, next.joinToString(","))
        }
    }

    fun clear(context: Context) {
        Action.entries.forEach { context.putPrefString(it.pref, "") }
    }

    fun actionOf(context: Context, keyCode: Int): Action? {
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return null
        val bound = Action.entries.filter { keyCode in keys(context, it) }
        return bound.firstOrNull { it.whileReadingAloud == BaseReadAloudService.isRun } ?: bound.firstOrNull()
    }

    /** A key's name as Android gives it, without the KEYCODE_ prefix (DPAD_LEFT, CALL, 1). */
    fun name(keyCode: Int): String = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
}

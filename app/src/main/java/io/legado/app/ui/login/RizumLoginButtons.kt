package io.legado.app.ui.login

import android.widget.TextView
import io.legado.app.utils.dpToPx

/**
 * Rizum: padding for a login page's buttons and toggles. Upstream pads them 16 dp on every side on one line; on a
 * screen under 360 dp wide, five to a row then leave two or three characters each. There they get 6 dp at the sides
 * and may wrap to two lines; wider screens keep upstream's look.
 */
internal fun TextView.loginButtonPadding() {
    if (resources.configuration.screenWidthDp < 360) {
        setPadding(6.dpToPx(), 10.dpToPx(), 6.dpToPx(), 10.dpToPx())
        maxLines = 2
    } else {
        setPadding(16.dpToPx(), 16.dpToPx(), 16.dpToPx(), 16.dpToPx())
    }
}

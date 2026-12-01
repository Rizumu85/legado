package io.legado.app.ui.widget.text

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.AppCompatAutoCompleteTextView

/**
 * Rizum: a text field that password managers leave alone. importantForAutofill="no" is not enough since Android
 * 14 may still ask the autofill service for unimportant fields (the 发现 search rows got 1Password's identities);
 * a view with no autofill type is never filled.
 */
class NoAutofillAutoCompleteTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatAutoCompleteTextView(context, attrs) {

    override fun getAutofillType(): Int = View.AUTOFILL_TYPE_NONE
}

package io.legado.app.ui.book.read.config

import android.app.Dialog
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.legado.app.R
import io.legado.app.databinding.DialogPageKeyBinding
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatColor
import io.legado.app.utils.gone
import io.legado.app.utils.setLayout
import io.legado.app.utils.visible
import splitties.views.onClick

/**
 * 按键设置. Rizum: one row per reader action (RizumKeys) instead of upstream's two text fields of key codes, which a
 * keypad phone cannot fill: its input method takes the digit keys, and the arrows move the cursor. OK (or a tap) on
 * a row, then a key, adds that key to the action or takes it off again; Back stops listening. Saved at once.
 */
class PageKeyDialog(context: Context) : Dialog(context) {

    private val binding = DialogPageKeyBinding.inflate(layoutInflater)
    private var listening: RizumKeys.Action? = null

    override fun onStart() {
        super.onStart()
        setLayout(0.9f, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    init {
        setContentView(binding.root)
        binding.run {
            contentView.setBackgroundColor(context.backgroundColor)
            tvReset.onClick {
                RizumKeys.clear(context)
                listen(null)
            }
            tvOk.setOnClickListener { dismiss() }
        }
        render()
        binding.llActions.getChildAt(0)?.requestFocus()
    }

    private fun render() {
        val focused = binding.llActions.indexOfChild(binding.llActions.focusedChild)
        binding.llActions.removeAllViews()
        val outValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
        RizumKeys.Action.entries.forEach { action ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = 44.dpToPx()
                setPadding(8.dpToPx(), 0, 8.dpToPx(), 0)
                setBackgroundResource(outValue.resourceId)
                isFocusable = true
                isClickable = true
                setOnClickListener { listen(if (listening == action) null else action) }
            }
            row.addView(TextView(context).apply {
                setText(action.title)
                textSize = 15f
                setTextColor(context.getCompatColor(R.color.primaryText))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(context).apply {
                text = if (listening == action) "…" else RizumKeys.keys(context, action).joinToString(" ") {
                    RizumKeys.name(it)
                }
                textSize = 13f
                setTextColor(context.getCompatColor(if (listening == action) R.color.accent else R.color.secondaryText))
            })
            binding.llActions.addView(row)
        }
        binding.llActions.getChildAt(focused)?.requestFocus()
    }

    private fun listen(action: RizumKeys.Action?) {
        listening = action
        if (action == null) {
            binding.tvHint.gone()
        } else {
            binding.tvHint.text = context.getString(R.string.rizum_key_listening, context.getString(action.title))
            binding.tvHint.visible()
        }
        render()
    }

    // The key just recorded, so its release does nothing more (a recorded OK would open the row again).
    private var swallowUp = KeyEvent.KEYCODE_UNKNOWN

    // While listening, every key goes to onKeyDown first: OK would otherwise be taken as a click by the focused row.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (listening != null && event.action == KeyEvent.ACTION_DOWN) return onKeyDown(event.keyCode, event)
        if (event.keyCode == swallowUp && event.action == KeyEvent.ACTION_UP) return onKeyUp(event.keyCode, event)
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val action = listening ?: return super.onKeyDown(keyCode, event)
        if (keyCode != KeyEvent.KEYCODE_BACK) RizumKeys.toggle(context, action, keyCode)
        swallowUp = keyCode
        listen(null)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == swallowUp) {
            swallowUp = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

}
package com.sarge.localflix.presentation.dialog

import com.sarge.localflix.presentation.view.useFocusInk
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sarge.localflix.FocusTrap
import com.sarge.localflix.R

/**
 * TV-hardened text and server IP dialog.
 * Waits for window focus before raising the system IME and provides an inline D-pad quick-key strip
 * for IP entry so broken Android TV keyboards never block setup.
 */
object TvInputOverlay {

    fun show(
        activity: Activity,
        title: String,
        initialValue: String,
        hint: String,
        kind: String,
        confirmLabel: String,
        onResult: (text: String?, submitted: Boolean) -> Unit,
    ): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        val d = object : Dialog(activity) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    if (event.action == KeyEvent.ACTION_UP) cancel()
                    return true
                }
                val content = window?.decorView?.findViewById<View>(android.R.id.content)
                if (content != null && FocusTrap.blocks(event, currentFocus, content)) return true
                return super.dispatchKeyEvent(event)
            }
        }

        var completed = false
        fun finishDialog(value: String?, submit: Boolean) {
            if (completed) return
            completed = true
            runCatching { d.dismiss() }
            if (!activity.isFinishing && !activity.isDestroyed) {
                onResult(value, submit)
            }
        }

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val openedAt = SystemClock.uptimeMillis()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }

        val header = TextView(activity).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(header)

        val edit = EditText(activity).apply {
            setText(initialValue)
            setSelection(initialValue.length)
            this.hint = hint
            setHintTextColor(ContextCompat.getColor(activity, R.color.muted))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(16), 0, dp(16), 0)
            setSingleLine()
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = when (kind) {
                "url" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                else -> InputType.TYPE_CLASS_TEXT
            }
            imeOptions = if (kind == "search") EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, ev ->
                if (ev != null && (ev.repeatCount > 0 || SystemClock.uptimeMillis() - openedAt < 650)) {
                    return@setOnEditorActionListener true
                }
                finishDialog(text.toString().trim(), true)
                true
            }
            setOnClickListener {
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(this, 0)
            }
        }
        root.addView(edit, LinearLayout.LayoutParams(dp(560), dp(54)).apply { topMargin = dp(16) })

        // Built-in D-pad quick keypad for URL/IP input so remotes work even without a system keyboard
        if (kind == "url") {
            val quickRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".", ":", "⌫")
            for (k in keys) {
                val kb = Button(activity).apply {
                    text = k
                    isAllCaps = false
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(typeface, Typeface.BOLD)
                    setBackgroundResource(R.drawable.bg_key_btn)
                    setTextColor(Color.WHITE)
                    minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    setOnFocusChangeListener { _, has ->
                        setTextColor(if (has) ContextCompat.getColor(activity, R.color.bg) else Color.WHITE)
                    }
                    setOnClickListener {
                        val cur = edit.text?.toString().orEmpty()
                        if (k == "⌫") {
                            if (cur.isNotEmpty()) {
                                edit.setText(cur.dropLast(1))
                                edit.setSelection(edit.text.length)
                            }
                        } else {
                            edit.append(k)
                        }
                    }
                }
                quickRow.addView(kb, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) })
            }
            root.addView(quickRow, LinearLayout.LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            })
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
            Button(activity).apply {
                text = label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(24), 0, dp(24), 0)
                setBackgroundResource(if (primary) R.drawable.bg_netflix_play else R.drawable.bg_netflix_glass)
                useFocusInk()
                setOnClickListener { onClick() }
            }

        val clearBtn = actionButton("Clear", primary = false) {
            edit.setText("")
            edit.requestFocus()
        }
        val cancelBtn = actionButton("Cancel", primary = false) { finishDialog(null, false) }
        val okBtn = actionButton(confirmLabel, primary = true) { finishDialog(edit.text.toString().trim(), true) }

        btnRow.addView(clearBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply { marginEnd = dp(8) })
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply { marginEnd = dp(8) })
        btnRow.addView(okBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)))

        root.addView(btnRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.setOnCancelListener { finishDialog(null, false) }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            )
        }

        d.show()
        edit.requestFocus()

        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val focusListener = object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if (hasFocus && d.isShowing) {
                    edit.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                    edit.post {
                        if (d.isShowing && edit.requestFocus()) {
                            imm.showSoftInput(edit, 0)
                        }
                    }
                }
            }
        }
        edit.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        edit.postDelayed({
            if (d.isShowing && edit.hasFocus()) imm.showSoftInput(edit, 0)
        }, 220)

        return d
    }
}


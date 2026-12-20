package com.cabgon.blackhawk.ui.widgets

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

/**
 * EditText used by the login form's end-icon touch interaction.
 *
 * The explicit click contract keeps touch exploration and accessibility
 * services informed when the visibility icon is activated.
 */
class PasswordEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

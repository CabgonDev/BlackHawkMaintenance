package com.cabgon.blackhawk.ui.widgets

import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.fragments.PartNumbersFragment

/** Disposable host for the real parts fragment, without authentication fixtures. */
class PartsFlowTestActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this).apply { id = R.id.fragmentContainer })
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, PartNumbersFragment())
                .commitNow()
        }
    }
}

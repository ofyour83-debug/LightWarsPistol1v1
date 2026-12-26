package com.lightwars.pistol

import android.os.Bundle
import android.view.Gravity
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class CrashReportActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = intent.getStringExtra(EXTRA_STACK_TRACE) ?: "No stack trace was provided."
        val text = TextView(this).apply {
            setPadding(20, 20, 20, 20)
            textSize = 13f
            gravity = Gravity.START
            setTextIsSelectable(true)
            text = "LIGHT WARS CRASH REPORT\n\n$report"
        }
        setContentView(ScrollView(this).apply { addView(text) })
    }

    companion object {
        const val EXTRA_STACK_TRACE = "lightwars.stack_trace"
    }
}

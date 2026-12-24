package com.shadowsiul.pandalauncher

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

enum class WidgetTheme { LIGHT, DARK }

/** Remembers whether each storage widget is light or dark. */
object WidgetPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("storage_widgets", Context.MODE_PRIVATE)
    private fun key(id: Int) = "theme_$id"

    fun getTheme(context: Context, id: Int): WidgetTheme {
        val saved = prefs(context).getString(key(id), null)
        return WidgetTheme.values().firstOrNull { it.name == saved } ?: WidgetTheme.LIGHT
    }

    fun setTheme(context: Context, id: Int, theme: WidgetTheme) =
        prefs(context).edit().putString(key(id), theme.name).apply()

    fun remove(context: Context, id: Int) = prefs(context).edit().remove(key(id)).apply()
}

/** Asks for light or dark, when a storage widget is added and again whenever it is tapped. */
class StorageLookActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(this)
        // Other apps can open this screen, so only accept a widget that is really ours.
        if (id !in manager.getAppWidgetIds(ComponentName(this, StorageWidgetProvider::class.java))) {
            finish()
            return
        }
        setTitle(R.string.storage_look)

        val group = RadioGroup(this)
        for ((theme, label) in listOf(WidgetTheme.LIGHT to R.string.look_light, WidgetTheme.DARK to R.string.look_dark)) {
            group.addView(RadioButton(this).apply {
                this.id = theme.ordinal + 1
                text = getString(label)
                textSize = 17f
                minHeight = dp(48)
            })
        }
        group.check(WidgetPrefs.getTheme(this, id).ordinal + 1)

        val adding = intent.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
        val save = Button(this, null, android.R.attr.buttonBarButtonStyle).apply {
            text = getString(if (adding) R.string.look_add else R.string.save)
            setOnClickListener {
                WidgetPrefs.setTheme(context, id, WidgetTheme.values()[group.checkedRadioButtonId - 1])
                StorageWidgetProvider.updateWidget(context, manager, id)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(16), dp(8))
            addView(TextView(context).apply {
                text = getString(R.string.look_hint)
                textSize = 14f
                setTextColor(getColor(R.color.ink_soft))
                setPadding(0, 0, 0, dp(8))
            })
            addView(group)
            addView(save, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.END })
        })
    }
}

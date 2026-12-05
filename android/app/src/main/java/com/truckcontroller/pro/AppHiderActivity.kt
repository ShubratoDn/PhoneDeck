package com.truckcontroller.pro

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.truckcontroller.pro.hider.AppHider
import com.truckcontroller.pro.hider.PatternView
import java.util.Locale
import kotlin.concurrent.thread

/**
 * App Hider (root): hide other apps from the launcher and Settings, and bring them back.
 * The hidden list is guarded by a pattern; it locks again whenever the app leaves the screen.
 */
class AppHiderActivity : ToolActivity() {

    private class AppEntry(val pkg: String, val label: String, val icon: Drawable)

    private enum class State { CHECKING, NO_ROOT, SETUP, CONFIRM, LOCKED, UNLOCKED }

    private val accent = Color.parseColor("#FB923C")
    private var state = State.CHECKING
    private var firstPattern: List<Int> = emptyList()
    private var changingPattern = false
    private var apps: List<AppEntry> = emptyList()
    private var busy = false
    private var query = ""
    private var appsList: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the hidden list out of screenshots and the recent apps preview
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        show()
        thread {
            val root = AppHider.hasRoot()
            runOnUiThread {
                state = when {
                    !root -> State.NO_ROOT
                    AppHider.hasPattern(this) -> State.LOCKED
                    else -> State.SETUP
                }
                show()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Lock again as soon as the app leaves the screen
        if (state == State.UNLOCKED || state == State.CONFIRM) {
            changingPattern = false
            state = if (AppHider.hasPattern(this)) State.LOCKED else State.SETUP
            show()
        }
    }

    private fun show() {
        val content: View = when (state) {
            State.CHECKING -> message("Checking root access…", "Allow the request from your root manager.")
            State.NO_ROOT -> message("Root access not available",
                "App Hider needs a rooted phone. Grant PhoneDeck root in Magisk, KernelSU or APatch, then reopen this screen.")
            State.SETUP -> patternScreen(if (changingPattern) "Draw a new pattern" else "Draw a pattern",
                "Connect at least ${AppHider.MIN_PATTERN_DOTS} dots. You will need it to see or unhide your hidden apps.") { p ->
                if (p.size < AppHider.MIN_PATTERN_DOTS) false.also { toast("Connect at least ${AppHider.MIN_PATTERN_DOTS} dots") }
                else { firstPattern = p; state = State.CONFIRM; show(); true }
            }
            State.CONFIRM -> patternScreen("Draw it again to confirm", "Same pattern once more.") { p ->
                if (p == firstPattern) {
                    AppHider.setPattern(this, p)
                    changingPattern = false
                    state = State.UNLOCKED
                    show()
                    true
                } else {
                    toast("Patterns did not match, start again")
                    state = State.SETUP
                    show()
                    false
                }
            }
            State.LOCKED -> patternScreen("Draw your pattern", "To see and unhide your hidden apps.") { p ->
                if (AppHider.checkPattern(this, p)) { state = State.UNLOCKED; show(); true } else false
            }
            State.UNLOCKED -> unlockedScreen()
        }
        val actions = if (state == State.UNLOCKED) arrayOf<Pair<Int, () -> Unit>>(R.drawable.ic_lock to { lockNow() }) else emptyArray()
        setContentView(toolPage("App Hider", R.drawable.ic_eye, accent, content, *actions))
        if (state == State.UNLOCKED) loadApps()
    }

    private fun lockNow() {
        state = State.LOCKED
        show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------
    // Screens
    // ------------------------------------------------------------------

    private fun message(title: String, body: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(32), 0, dp(32), 0)
        addView(TextView(context).apply {
            text = title
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        addView(TextView(context).apply {
            text = body
            textSize = 14f
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setTextColor(color(R.color.slate_400))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    }

    /** Pattern pad with a title; [onDone] returns true to accept the pattern, false to flash an error. */
    private fun patternScreen(title: String, hint: String, onDone: (List<Int>) -> Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(24), dp(24), dp(24))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_lock)
            setColorFilter(accent)
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        addView(TextView(context).apply {
            text = hint
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.slate_400))
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        val pad = PatternView(context).apply {
            accent = this@AppHiderActivity.accent
            onPattern = { p -> if (!onDone(p)) showError() }
        }
        addView(pad, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(16) })
        if (state == State.SETUP && changingPattern) {
            addView(textButton("Cancel") { changingPattern = false; state = State.UNLOCKED; show() })
        }
    }

    private fun unlockedScreen(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }

        // Hidden apps
        val hidden = AppHider.load(this)
        val hiddenCard = titledCard("HIDDEN APPS · ${hidden.size}", R.drawable.ic_eye, accent)
        if (hidden.isEmpty()) {
            hiddenCard.addView(TextView(this).apply {
                text = "Nothing hidden yet. Pick an app below."
                textSize = 13f
                setTextColor(color(R.color.slate_400))
            })
        } else {
            hidden.forEach { entry ->
                hiddenCard.addView(appRow(entry.label, entry.pkg, AppHider.loadIcon(this, entry.pkg)?.let { BitmapDrawable(resources, it) },
                    "Unhide") { unhide(entry.pkg, entry.label) })
            }
            hiddenCard.addView(textButton("Unhide all") { unhideAll(hidden.map { it.pkg }) })
        }
        page.addView(hiddenCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        // Pick an app to hide
        val pickCard = titledCard("HIDE AN APP", R.drawable.ic_grid, accent)
        pickCard.addView(EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(color(R.color.slate_500))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            setText(query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) { query = s.toString(); renderApps() }
            })
        })
        appsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pickCard.addView(appsList)
        page.addView(pickCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        // Pattern
        val patternCard = titledCard("PATTERN", R.drawable.ic_shield, accent)
        patternCard.addView(textButton("Change pattern") { changingPattern = true; state = State.SETUP; show() })
        page.addView(patternCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        page.addView(TextView(this).apply {
            text = "Hidden apps keep their data and stay installed. They disappear from the launcher, recents and Settings " +
                "until you unhide them here. If PhoneDeck is uninstalled, they stay hidden: unhide them first."
            textSize = 12f
            setLineSpacing(0f, 1.15f)
            setTextColor(color(R.color.slate_500))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        return ScrollView(this).apply { addView(page) }
    }

    // ------------------------------------------------------------------
    // Apps
    // ------------------------------------------------------------------

    private fun loadApps() {
        thread {
            val pm = packageManager
            val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != packageName && it !in homes && it != "com.android.settings" }
                .mapNotNull { pkg ->
                    runCatching {
                        val info = pm.getApplicationInfo(pkg, 0)
                        AppEntry(pkg, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info))
                    }.getOrNull()
                }
                .sortedBy { it.label.lowercase(Locale.getDefault()) }
            runOnUiThread {
                apps = list
                renderApps()
            }
        }
    }

    private fun renderApps() {
        val list = appsList ?: return
        list.removeAllViews()
        val q = query.trim().lowercase(Locale.getDefault())
        val shown = apps.filter { q.isEmpty() || it.label.lowercase(Locale.getDefault()).contains(q) || it.pkg.contains(q) }
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (apps.isEmpty()) "Loading apps…" else "No apps found"
                textSize = 13f
                setTextColor(color(R.color.slate_400))
                setPadding(0, dp(8), 0, 0)
            })
            return
        }
        shown.forEach { app -> list.addView(appRow(app.label, app.pkg, app.icon, "Hide") { confirmHide(app) }) }
    }

    private fun appRow(label: String, pkg: String, icon: Drawable?, action: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(ImageView(context).apply {
            if (icon != null) setImageDrawable(icon) else setImageResource(R.drawable.ic_grid)
        }, LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = label
                textSize = 14f
                maxLines = 1
                setTextColor(Color.WHITE)
            })
            addView(TextView(context).apply {
                text = pkg
                textSize = 10f
                maxLines = 1
                setTextColor(color(R.color.slate_500))
            })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        addView(textButton(action, onClick), LinearLayout.LayoutParams(WRAP, dp(34)))
    }

    private fun textButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accent)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor("#1E293B"))
        }
        setOnClickListener { haptics.performButtonClickHaptic(); onClick() }
    }

    private fun confirmHide(app: AppEntry) {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle("Hide ${app.label}?")
            .setMessage("It will disappear from the launcher and Settings. Unhide it from here with your pattern.")
            .setPositiveButton("Hide") { _, _ -> hide(app) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun hide(app: AppEntry) {
        busy = true
        thread {
            val ok = AppHider.hide(this, app.pkg, app.label, app.icon)
            runOnUiThread {
                busy = false
                toast(if (ok) "${app.label} hidden" else "Could not hide ${app.label}")
                if (state == State.UNLOCKED) show()
            }
        }
    }

    private fun unhide(pkg: String, label: String) {
        if (busy) return
        busy = true
        thread {
            val ok = AppHider.unhide(this, pkg)
            runOnUiThread {
                busy = false
                toast(if (ok) "$label is visible again" else "Could not unhide $label")
                if (state == State.UNLOCKED) show()
            }
        }
    }

    private fun unhideAll(packages: List<String>) {
        if (busy) return
        busy = true
        thread {
            val failed = packages.count { !AppHider.unhide(this, it) }
            runOnUiThread {
                busy = false
                toast(if (failed == 0) "All apps are visible again" else "$failed app(s) could not be unhidden")
                if (state == State.UNLOCKED) show()
            }
        }
    }
}

package com.truckcontroller.pro.hider

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * App Hider (root): hides other apps with `pm hide` (falls back to `pm disable-user`), so they
 * vanish from the launcher, recents and Settings until unhidden. The list of hidden apps and the
 * pattern that guards it are kept in private preferences.
 */
object AppHider {

    class Hidden(val pkg: String, val label: String, val method: String)

    private const val PREFS = "app_hider"
    private const val KEY_HASH = "pattern_hash"
    private const val KEY_SALT = "pattern_salt"
    private const val KEY_HIDDEN = "hidden"
    const val MIN_PATTERN_DOTS = 4

    private val PACKAGE_NAME = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------
    // Root
    // ------------------------------------------------------------------

    /** Runs [command] as root. Returns the exit code and combined output, or null when `su` is missing. */
    private fun su(command: String): Pair<Int, String>? = runCatching {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor() to output
    }.getOrNull()

    /** Blocking: true when the app was granted root (shows the root manager's prompt the first time). */
    fun hasRoot(): Boolean = su("id")?.second?.contains("uid=0") == true

    // ------------------------------------------------------------------
    // Hide / unhide
    // ------------------------------------------------------------------

    /** Blocking. Returns the method used ("hide" or "disable") or null when it failed. */
    private fun hideNow(pkg: String): String? {
        if (!PACKAGE_NAME.matches(pkg)) return null
        val hidden = su("pm hide --user 0 $pkg")
        if (hidden != null && hidden.second.contains("hidden state: true")) return "hide"
        val disabled = su("pm disable-user --user 0 $pkg")
        if (disabled != null && disabled.first == 0 && disabled.second.contains("disabled", ignoreCase = true)) return "disable"
        return null
    }

    /** Blocking. Hides [pkg] and remembers it. Returns true on success. */
    fun hide(context: Context, pkg: String, label: String, icon: Drawable?): Boolean {
        // Save the icon first: a hidden app can no longer be queried for it
        icon?.let { saveIcon(context, pkg, it) }
        val method = hideNow(pkg) ?: return false
        val list = load(context).filter { it.pkg != pkg } + Hidden(pkg, label, method)
        save(context, list)
        return true
    }

    /** Blocking. Makes [pkg] visible again and forgets it. Returns true on success. */
    fun unhide(context: Context, pkg: String): Boolean {
        if (!PACKAGE_NAME.matches(pkg)) return false
        val entry = load(context).firstOrNull { it.pkg == pkg }
        val ok = when (entry?.method) {
            "disable" -> su("pm enable --user 0 $pkg")?.first == 0
            else -> su("pm unhide --user 0 $pkg")?.second?.contains("hidden state: false") == true ||
                su("pm enable --user 0 $pkg")?.first == 0
        }
        if (ok) {
            save(context, load(context).filter { it.pkg != pkg })
            iconFile(context, pkg).delete()
        }
        return ok
    }

    // ------------------------------------------------------------------
    // Hidden list and icons
    // ------------------------------------------------------------------

    fun load(context: Context): List<Hidden> = runCatching {
        val array = JSONArray(prefs(context).getString(KEY_HIDDEN, "[]"))
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Hidden(o.getString("pkg"), o.getString("label"), o.optString("method", "hide"))
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<Hidden>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("method", it.method)) }
        prefs(context).edit().putString(KEY_HIDDEN, array.toString()).apply()
    }

    private fun iconFile(context: Context, pkg: String) = File(File(context.filesDir, "hidden_icons"), "$pkg.png")

    private fun saveIcon(context: Context, pkg: String, icon: Drawable) {
        runCatching {
            val file = iconFile(context, pkg)
            file.parentFile?.mkdirs()
            file.outputStream().use { icon.toBitmap(96, 96).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    fun loadIcon(context: Context, pkg: String): Bitmap? =
        iconFile(context, pkg).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }

    // ------------------------------------------------------------------
    // Pattern (dots are numbered 0..8, row by row)
    // ------------------------------------------------------------------

    fun hasPattern(context: Context) = prefs(context).getString(KEY_HASH, null) != null

    fun setPattern(context: Context, pattern: List<Int>) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        prefs(context).edit().putString(KEY_SALT, salt).putString(KEY_HASH, hash(salt, pattern)).apply()
    }

    fun checkPattern(context: Context, pattern: List<Int>): Boolean {
        val salt = prefs(context).getString(KEY_SALT, null) ?: return false
        val expected = prefs(context).getString(KEY_HASH, null) ?: return false
        return MessageDigest.isEqual(hash(salt, pattern).toByteArray(), expected.toByteArray())
    }

    private fun hash(salt: String, pattern: List<Int>): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:${pattern.joinToString(",")}".toByteArray())
            .joinToString("") { "%02x".format(it) }
}

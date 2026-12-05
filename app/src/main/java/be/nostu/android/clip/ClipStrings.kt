package be.nostu.android.clip

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.text.NumberFormat
import java.util.Locale

/**
 * Clip's UI text lives in the res/values-xx/clip_strings.xml files (generated from the web app's i18n files).
 * Keys keep the web names ("camera.deleteLast"); {placeholders} are replaced by name.
 */
fun clipString(context: Context, key: String, vararg vars: Pair<String, Any>): String {
    val id = context.resources.getIdentifier("clip_" + key.replace('.', '_'), "string", context.packageName)
    var text = if (id != 0) context.getString(id) else key
    for ((name, value) in vars) text = text.replace("{$name}", value.toString())
    return text
}

@Composable
fun ct(key: String, vararg vars: Pair<String, Any>): String {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(key, config, vars.toList()) { clipString(context, key, *vars) }
}

fun formatNumber(value: Double, maxFraction: Int = 1, minFraction: Int = 0): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        maximumFractionDigits = maxFraction
        minimumFractionDigits = minFraction
    }.format(value)

fun speedLabel(speed: Float): String = "${formatNumber(speed.toDouble())}×"

fun secondsLabel(n: Double): String =
    "${formatNumber(n, 1, if (n < 10) 1 else 0)} s"

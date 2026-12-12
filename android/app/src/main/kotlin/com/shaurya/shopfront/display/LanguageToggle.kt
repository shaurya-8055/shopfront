package com.shaurya.shopfront.display

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import java.util.Locale

/**
 * Hindi / English for the whole app. One path for API 29 and up: the saved language is applied in
 * `MainActivity.attachBaseContext`, and a toggle saves the other one and recreates the activity.
 * (`AppCompatDelegate.setApplicationLocales` needs an AppCompatActivity and an AppCompat theme below API 33;
 * `LocaleManager` is 33+ only. This needs neither, and no new dependency.)
 */
object AppLocale {
    private const val PREFS = "locale"
    private const val KEY = "lang"

    fun wrap(base: Context): Context {
        val lang = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        val cfg = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
        return base.createConfigurationContext(cfg)
    }

    fun toggle(activity: Activity) {
        val now = activity.resources.configuration.locales[0].language
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, if (now == "hi") "en" else "hi").apply()
        activity.recreate()
    }
}

@Composable
fun isHindi(): Boolean = LocalConfiguration.current.locales[0].language == "hi"

@Composable
fun LanguageToggle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Sits on the blue header: white text and outline.
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
    ) {
        Text(stringResource(R.string.display_lang_toggle), fontWeight = FontWeight.W700)
    }
}

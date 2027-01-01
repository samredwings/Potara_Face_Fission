package com.potara.facefission.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

enum class AppIconVariant(val id: String, val label: String, val description: String, val alias: String) {
    CLASSIC("classic", "Potara Classic", "Original app icon", "MainActivityAliasDefault"),
    EMERALD("emerald", "Potara Emerald", "Gold earrings with emerald gems", "MainActivityAliasEmerald")
}
object LauncherIconManager {
    private const val PREFS = "launcher_icon_preferences"
    private const val KEY = "selected_variant"
    // Activity-alias class names use the Android namespace, not applicationId.
    // The debug applicationId adds ".debug" but the alias class remains in this package.
    private const val COMPONENT_NAMESPACE = "com.potara.facefission"

    private fun component(context: Context, alias: String) =
        ComponentName(context.packageName, "$COMPONENT_NAMESPACE.$alias")
    fun active(context: Context): AppIconVariant {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, AppIconVariant.EMERALD.id)
        return AppIconVariant.entries.firstOrNull { it.id == saved } ?: AppIconVariant.EMERALD
    }
    fun select(context: Context, variant: AppIconVariant) {
        val pm = context.packageManager
        val target = component(context, variant.alias)
        pm.setComponentEnabledSetting(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP)
        AppIconVariant.entries.filterNot { it == variant }.forEach { other ->
            pm.setComponentEnabledSetting(component(context, other.alias),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, variant.id).apply()
    }
}
@Composable
fun LauncherIconSelectorSection() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(LauncherIconManager.active(context)) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("App icon", style = MaterialTheme.typography.titleMedium)
            AppIconVariant.entries.forEach { variant ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == variant, onClick = {
                        LauncherIconManager.select(context, variant); selected = variant
                    })
                    Column {
                        Text(variant.label, style = MaterialTheme.typography.bodyLarge)
                        Text(variant.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

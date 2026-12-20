package com.rush.flashcards.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Synchronizes Android's active `<activity-alias>` launcher icon with the user's selected
 * [RushAppTheme]. Black Glossy (`DARK_GLASSY_GLOSS`) is enabled by default in AndroidManifest.xml
 * so initial installs always display the official black glossy app icon.
 */
object RushLauncherIconManager {
    const val APP_PACKAGE_NAME = "com.rush.flashcards"

    fun aliasClassNameFor(
        theme: RushAppTheme,
        packageName: String = APP_PACKAGE_NAME
    ): String {
        val suffix = when (theme) {
            RushAppTheme.SOFT_APRICOT -> "MainActivitySoftApricot"
            RushAppTheme.LIGHT_GLOSSY_PINK -> "MainActivityLightGlossyPink"
            RushAppTheme.PLATINUM_SLATE -> "MainActivityPlatinumSlate"
            RushAppTheme.DEEP_BURGUNDY -> "MainActivityDeepBurgundy"
            RushAppTheme.MUTED_VIOLET -> "MainActivityMutedViolet"
            RushAppTheme.DARK_AMETHYST -> "MainActivityDarkAmethyst"
            RushAppTheme.DARK_GLASSY_GLOSS -> "MainActivityDarkGlassyGloss"
        }
        return "$packageName.$suffix"
    }

    fun isManifestDefaultAlias(theme: RushAppTheme): Boolean =
        theme == RushAppTheme.DARK_GLASSY_GLOSS

    fun syncLauncherIcon(context: Context, theme: RushAppTheme) {
        runCatching {
            val pkg = context.packageName
            val pm = context.packageManager

            val alreadyMatches = RushAppTheme.entries.all { candidate ->
                val component = ComponentName(pkg, aliasClassNameFor(candidate, pkg))
                val state = pm.getComponentEnabledSetting(component)
                if (candidate == theme) {
                    state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                        (isManifestDefaultAlias(candidate) &&
                            state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                } else {
                    state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                        (!isManifestDefaultAlias(candidate) &&
                            state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                }
            }
            if (alreadyMatches) return

            val targetComponent = ComponentName(pkg, aliasClassNameFor(theme, pkg))
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )

            RushAppTheme.entries.forEach { candidate ->
                if (candidate != theme) {
                    val otherComponent = ComponentName(pkg, aliasClassNameFor(candidate, pkg))
                    pm.setComponentEnabledSetting(
                        otherComponent,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
        }
    }
}

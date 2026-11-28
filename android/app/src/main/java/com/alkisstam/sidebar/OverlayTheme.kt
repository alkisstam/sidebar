package com.alkisstam.sidebar

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.annotation.AttrRes
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors

/**
 * Material 3 color roles shared by the overlay service and the RN settings screen
 * (via SidebarModule.getM3Colors). On Android 12+ the roles come from the wallpaper
 * (Material You dynamic color); on older versions from the static baseline palette
 * declared in Theme.Sidebar.Overlay (res/values/styles.xml).
 */
data class M3Roles(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val inversePrimary: Int,
    val outline: Int,
    val outlineVariant: Int,
) {
    fun toMap(): Map<String, Int> = linkedMapOf(
        "primary" to primary, "onPrimary" to onPrimary,
        "primaryContainer" to primaryContainer, "onPrimaryContainer" to onPrimaryContainer,
        "secondary" to secondary, "onSecondary" to onSecondary,
        "secondaryContainer" to secondaryContainer, "onSecondaryContainer" to onSecondaryContainer,
        "tertiary" to tertiary, "onTertiary" to onTertiary,
        "tertiaryContainer" to tertiaryContainer, "onTertiaryContainer" to onTertiaryContainer,
        "error" to error, "onError" to onError,
        "errorContainer" to errorContainer, "onErrorContainer" to onErrorContainer,
        "background" to background, "onBackground" to onBackground,
        "surface" to surface, "onSurface" to onSurface,
        "surfaceVariant" to surfaceVariant, "onSurfaceVariant" to onSurfaceVariant,
        "surfaceContainerLowest" to surfaceContainerLowest,
        "surfaceContainerLow" to surfaceContainerLow,
        "surfaceContainer" to surfaceContainer,
        "surfaceContainerHigh" to surfaceContainerHigh,
        "surfaceContainerHighest" to surfaceContainerHighest,
        "inverseSurface" to inverseSurface, "inverseOnSurface" to inverseOnSurface,
        "inversePrimary" to inversePrimary,
        "outline" to outline, "outlineVariant" to outlineVariant,
    )
}

object OverlayTheme {

    /**
     * A context carrying the Material 3 theme (with dynamic color when available) and a
     * forced light/dark uiMode, so Material Components views inflated from it pick up the
     * right roles regardless of the system night mode.
     */
    fun themedContext(base: Context, light: Boolean): Context {
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES)
        }
        val configured = base.createConfigurationContext(config)
        val themed = ContextThemeWrapper(configured, R.style.Theme_Sidebar_Overlay)
        return DynamicColors.wrapContextIfAvailable(themed)
    }

    fun roles(ctx: Context): M3Roles {
        fun c(@AttrRes attr: Int) = MaterialColors.getColor(ctx, attr, 0)
        return M3Roles(
            primary = c(androidx.appcompat.R.attr.colorPrimary),
            onPrimary = c(com.google.android.material.R.attr.colorOnPrimary),
            primaryContainer = c(com.google.android.material.R.attr.colorPrimaryContainer),
            onPrimaryContainer = c(com.google.android.material.R.attr.colorOnPrimaryContainer),
            secondary = c(com.google.android.material.R.attr.colorSecondary),
            onSecondary = c(com.google.android.material.R.attr.colorOnSecondary),
            secondaryContainer = c(com.google.android.material.R.attr.colorSecondaryContainer),
            onSecondaryContainer = c(com.google.android.material.R.attr.colorOnSecondaryContainer),
            tertiary = c(com.google.android.material.R.attr.colorTertiary),
            onTertiary = c(com.google.android.material.R.attr.colorOnTertiary),
            tertiaryContainer = c(com.google.android.material.R.attr.colorTertiaryContainer),
            onTertiaryContainer = c(com.google.android.material.R.attr.colorOnTertiaryContainer),
            error = c(androidx.appcompat.R.attr.colorError),
            onError = c(com.google.android.material.R.attr.colorOnError),
            errorContainer = c(com.google.android.material.R.attr.colorErrorContainer),
            onErrorContainer = c(com.google.android.material.R.attr.colorOnErrorContainer),
            background = c(android.R.attr.colorBackground),
            onBackground = c(com.google.android.material.R.attr.colorOnBackground),
            surface = c(com.google.android.material.R.attr.colorSurface),
            onSurface = c(com.google.android.material.R.attr.colorOnSurface),
            surfaceVariant = c(com.google.android.material.R.attr.colorSurfaceVariant),
            onSurfaceVariant = c(com.google.android.material.R.attr.colorOnSurfaceVariant),
            surfaceContainerLowest = c(com.google.android.material.R.attr.colorSurfaceContainerLowest),
            surfaceContainerLow = c(com.google.android.material.R.attr.colorSurfaceContainerLow),
            surfaceContainer = c(com.google.android.material.R.attr.colorSurfaceContainer),
            surfaceContainerHigh = c(com.google.android.material.R.attr.colorSurfaceContainerHigh),
            surfaceContainerHighest = c(com.google.android.material.R.attr.colorSurfaceContainerHighest),
            inverseSurface = c(com.google.android.material.R.attr.colorSurfaceInverse),
            inverseOnSurface = c(com.google.android.material.R.attr.colorOnSurfaceInverse),
            inversePrimary = c(com.google.android.material.R.attr.colorPrimaryInverse),
            outline = c(com.google.android.material.R.attr.colorOutline),
            outlineVariant = c(com.google.android.material.R.attr.colorOutlineVariant),
        )
    }

    fun roles(base: Context, light: Boolean): M3Roles = roles(themedContext(base, light))

    fun hex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)
}

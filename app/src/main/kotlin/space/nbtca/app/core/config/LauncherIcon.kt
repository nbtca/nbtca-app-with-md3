package space.nbtca.app.core.config

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import space.nbtca.app.R

internal enum class LauncherIcon(
    val label: String,
    @DrawableRes val drawable: Int,
    private val alias: String
) {
    Modern("MD3风", R.mipmap.ic_launcher, "ModernLauncher"),
    Classic("经典图标", R.mipmap.ic_launcher_classic, "ClassicLauncher"),
    Frog("可爱小奶蛙", R.mipmap.ic_launcher_frog, "FrogLauncher");

    private fun component(context: Context) = ComponentName(context.packageName, "${context.packageName}.$alias")

    fun select(context: Context) {
        val manager = context.packageManager
        val enabled = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val disabled = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val flags = PackageManager.DONT_KILL_APP
        // The selected alias is enabled first on devices without the batch API.
        val orderedIcons = listOf(this) + entries.filterNot { it == this }
        val states = orderedIcons.associate { icon ->
            icon.component(context) to if (icon == this) enabled else disabled
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.setComponentEnabledSettings(
                states.map { (component, state) ->
                    PackageManager.ComponentEnabledSetting(component, state, flags)
                }
            )
        } else {
            val previous = states.keys.associateWith(manager::getComponentEnabledSetting)
            val applied = mutableListOf<ComponentName>()
            try {
                for ((component, state) in states) {
                    manager.setComponentEnabledSetting(component, state, flags)
                    applied.add(component)
                }
            } catch (failure: RuntimeException) {
                for (component in applied.asReversed()) {
                    manager.setComponentEnabledSetting(component, previous.getValue(component), flags)
                }
                throw failure
            }
        }
    }

    companion object {
        fun current(context: Context): LauncherIcon {
            val manager = context.packageManager
            return entries.firstOrNull { icon ->
                manager.getComponentEnabledSetting(icon.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } ?: Modern
        }
    }
}

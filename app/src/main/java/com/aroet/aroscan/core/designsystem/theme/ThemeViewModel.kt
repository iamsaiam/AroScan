package com.aroet.aroscan.core.designsystem.theme
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ThemeViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
    private val _activeBrandTheme = MutableStateFlow(AroBrandTheme.entries.find { it.id == preferences.getString("brand", null) } ?: AroBrandTheme.TITANIUM_MINIMAL)
    val activeBrandTheme = _activeBrandTheme.asStateFlow()
    private val _appearance = MutableStateFlow(preferences.getString("mode", "system") ?: "system")
    val appearance = _appearance.asStateFlow()
    fun setBrandTheme(theme: AroBrandTheme) { _activeBrandTheme.value = theme; preferences.edit().putString("brand", theme.id).apply() }
    fun setAppearance(mode: String) {
        require(mode in listOf("system", "dark", "light"))
        _appearance.value = mode; preferences.edit().putString("mode", mode).apply()
    }
}

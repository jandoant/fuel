package dev.jandoant.fuel

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.jandoant.fuel.ui.nav.FuelRoot
import dev.jandoant.fuel.ui.theme.FuelTheme
import dev.jandoant.fuel.widget.QuickAddLaunch
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A pending "Add food" request from the home screen widget; cleared once navigated. */
    private val quickAdd = MutableStateFlow<QuickAddLaunch?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a configuration change the back stack already holds the screen.
        if (savedInstanceState == null) quickAdd.value = QuickAddLaunch.from(intent)
        setContent { FuelTheme { FuelRoot(quickAdd) { quickAdd.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        QuickAddLaunch.from(intent)?.let { quickAdd.value = it }
    }
}

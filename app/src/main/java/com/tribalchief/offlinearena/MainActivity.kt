package com.tribalchief.offlinearena

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tribalchief.offlinearena.core.ui.ArenaFonts
import com.tribalchief.offlinearena.core.ui.ArenaTheme
import com.tribalchief.offlinearena.core.ui.LocalServices
import com.tribalchief.offlinearena.navigation.ArenaController
import com.tribalchief.offlinearena.navigation.ArenaRoot
import com.tribalchief.offlinearena.navigation.Screen

/** Keeps the running match and the Bluetooth session across configuration changes. */
class ArenaViewModel(app: android.app.Application) : AndroidViewModel(app) {
    val controller = ArenaController(app as ArenaApp, viewModelScope)
    override fun onCleared() = controller.dispose()
}

class MainActivity : ComponentActivity() {
    val model: ArenaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        val app = application as ArenaApp
        app.bluetooth.attach(this)
        val fonts = ArenaFonts(
            FontFamily(Font(R.font.red_hat_display_700, FontWeight.Bold), Font(R.font.red_hat_display_900, FontWeight.Black)),
            FontFamily(Font(R.font.red_hat_text_400, FontWeight.Normal), Font(R.font.red_hat_text_500, FontWeight.Medium), Font(R.font.red_hat_text_700, FontWeight.Bold)),
        )
        setContent {
            val c = model.controller
            CompositionLocalProvider(LocalServices provides app) {
                ArenaTheme(fonts) {
                    BackHandler(c.current != Screen.Home) { c.back() }
                    LaunchedEffect(c.current) {
                        if (c.current == Screen.Match) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    ArenaRoot(c)
                }
            }
        }
    }

    override fun onResume() { super.onResume(); (application as ArenaApp).bluetooth.refresh() }
    override fun onDestroy() { (application as ArenaApp).bluetooth.detach(this); super.onDestroy() }
}

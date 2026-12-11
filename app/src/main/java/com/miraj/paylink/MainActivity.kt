package com.miraj.paylink

import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.miraj.paylink.ui.AppViewModel
import com.miraj.paylink.ui.PayLinkRoot
import com.miraj.paylink.ui.PayLinkTheme

class PayLinkApp : Application()

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep balances and API keys out of screenshots and the recent-apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            PayLinkTheme {
                PayLinkRoot(vm)
            }
        }
    }
}

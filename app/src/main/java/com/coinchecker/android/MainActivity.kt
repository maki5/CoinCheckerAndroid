package com.coinchecker.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.coinchecker.android.ui.navigation.CoinCheckerNavHost
import com.coinchecker.android.ui.theme.CoinCheckerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CoinCheckerTheme {
                CoinCheckerNavHost()
            }
        }
    }
}

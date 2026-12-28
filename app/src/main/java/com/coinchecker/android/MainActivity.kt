package com.coinchecker.android

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.coinchecker.android.data.language.AppLanguageContext
import com.coinchecker.android.ui.navigation.CoinCheckerNavHost
import com.coinchecker.android.ui.theme.CoinCheckerTheme

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageContext.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CoinCheckerTheme {
                CoinCheckerNavHost()
            }
        }
    }
}

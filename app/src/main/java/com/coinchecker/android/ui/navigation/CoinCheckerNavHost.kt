package com.coinchecker.android.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.coinchecker.android.R
import com.coinchecker.android.ui.add.AddCoinScreen
import com.coinchecker.android.ui.detail.CoinDetailScreen
import com.coinchecker.android.ui.detail.CoinDetailViewModel
import com.coinchecker.android.ui.detail.CoinDetailViewModelFactory
import com.coinchecker.android.ui.main.MainScreen
import com.coinchecker.android.ui.main.MainViewModel
import com.coinchecker.android.ui.main.MainViewModelFactory
import com.coinchecker.android.ui.review.DuplicateReviewScreen
import com.coinchecker.android.ui.review.DuplicateReviewViewModel
import com.coinchecker.android.ui.review.DuplicateReviewViewModelFactory
import com.coinchecker.android.ui.settings.SettingsScreen
import com.coinchecker.android.ui.settings.SettingsViewModel
import com.coinchecker.android.ui.settings.SettingsViewModelFactory

object Routes {
    const val MAIN = "main"
    const val ADD_COIN = "add_coin"
    const val SETTINGS = "settings"
    const val COIN_DETAIL = "coin_detail/{coinId}"
    const val DUPLICATE_REVIEW = "duplicate_review/{coinId}"
    const val COIN_ID_ARG = "coinId"

    fun coinDetail(coinId: Long): String = "coin_detail/$coinId"

    fun duplicateReview(coinId: Long): String = "duplicate_review/$coinId"
}

@Composable
fun CoinCheckerNavHost(
    navController: NavHostController = rememberNavController(),
) {
    val context = LocalContext.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == Routes.MAIN ||
        currentRoute == Routes.ADD_COIN ||
        currentRoute == Routes.SETTINGS

    val onNavigate: (String) -> Unit = { route ->
        if (route != currentRoute) {
            navController.navigate(route) {
                popUpTo(Routes.MAIN) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentRoute == Routes.MAIN,
                        onClick = { onNavigate(Routes.MAIN) },
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.List,
                                contentDescription = stringResource(R.string.collection_navigation_label),
                            )
                        },
                        label = { Text(text = stringResource(R.string.collection_navigation_label)) },
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.ADD_COIN,
                        onClick = { onNavigate(Routes.ADD_COIN) },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.add_coin_navigation_label),
                            )
                        },
                        label = { Text(text = stringResource(R.string.add_coin_navigation_label)) },
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = { onNavigate(Routes.SETTINGS) },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.settings_navigation_label),
                            )
                        },
                        label = { Text(text = stringResource(R.string.settings_navigation_label)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            modifier = Modifier.padding(innerPadding),
            navController = navController,
            startDestination = Routes.MAIN,
        ) {
            composable(Routes.MAIN) {
                val mainViewModel: MainViewModel = viewModel(
                    factory = MainViewModelFactory(context),
                )
                MainScreen(
                    viewModel = mainViewModel,
                    onCoinClick = { coinId ->
                        navController.navigate(Routes.coinDetail(coinId)) {
                            launchSingleTop = true
                        }
                    },
                    onReviewClick = { coinId ->
                        navController.navigate(Routes.duplicateReview(coinId)) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(Routes.ADD_COIN) {
                AddCoinScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = {
                        if (!navController.popBackStack(Routes.MAIN, inclusive = false)) {
                            navController.navigate(Routes.MAIN) { launchSingleTop = true }
                        }
                    },
                )
            }
            composable(Routes.SETTINGS) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModelFactory(context),
                )
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onBack = { navController.popBackStack() },
                    onLanguageChanged = { context.findActivity()?.recreate() },
                    onDataRestored = { context.findActivity()?.recreate() },
                )
            }
            composable(
                route = Routes.DUPLICATE_REVIEW,
                arguments = listOf(
                    navArgument(Routes.COIN_ID_ARG) { type = NavType.LongType },
                ),
            ) { reviewEntry ->
                val coinId = reviewEntry.arguments?.getLong(Routes.COIN_ID_ARG)
                if (coinId != null) {
                    val reviewViewModel: DuplicateReviewViewModel = viewModel(
                        factory = DuplicateReviewViewModelFactory(context, coinId),
                    )
                    DuplicateReviewScreen(
                        coinId = coinId,
                        viewModel = reviewViewModel,
                        onBack = { navController.popBackStack() },
                        onCoinClick = { selectedCoinId ->
                            navController.navigate(Routes.coinDetail(selectedCoinId)) {
                                launchSingleTop = true
                            }
                        },
                        onAddPhotoClick = {
                            navController.navigate(Routes.ADD_COIN) { launchSingleTop = true }
                        },
                    )
                }
            }
            composable(
                route = Routes.COIN_DETAIL,
                arguments = listOf(
                    navArgument(Routes.COIN_ID_ARG) { type = NavType.LongType },
                ),
            ) { detailEntry ->
                val coinId = detailEntry.arguments?.getLong(Routes.COIN_ID_ARG)
                if (coinId != null) {
                    val detailViewModel: CoinDetailViewModel = viewModel(
                        factory = CoinDetailViewModelFactory(context, coinId),
                    )
                    CoinDetailScreen(
                        coinId = coinId,
                        viewModel = detailViewModel,
                        onBack = { navController.popBackStack() },
                        onDeleted = { navController.popBackStack() },
                        onSaved = {
                            if (!navController.popBackStack(Routes.MAIN, inclusive = false)) {
                                navController.navigate(Routes.MAIN) { launchSingleTop = true }
                            }
                        },
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

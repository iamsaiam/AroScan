package com.aroet.aroscan.navigation

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.aroet.aroscan.core.ads.AroAdsConsent
import com.aroet.aroscan.core.ads.AroInterstitialAds
import com.aroet.aroscan.core.ads.rememberAdNetworkAvailable
import com.aroet.aroscan.core.designsystem.theme.ThemeViewModel
import com.aroet.aroscan.feature.editor.EditorScreen
import com.aroet.aroscan.feature.home.HomeScreen
import com.aroet.aroscan.feature.home.HomeViewModel
import com.aroet.aroscan.feature.idcard.IdCardLandingScreen
import com.aroet.aroscan.feature.idcard.IdCardPreviewScreen
import com.aroet.aroscan.feature.idcard.IdCardScannerScreen
import com.aroet.aroscan.feature.onboarding.OnboardingScreen
import com.aroet.aroscan.feature.pdfviewer.PdfViewerScreen
import com.aroet.aroscan.feature.scanner.ScannerScreen
import com.aroet.aroscan.feature.settings.SettingsScreen
import com.aroet.aroscan.feature.splash.SplashScreen

@Composable
fun AroNavHost(
    navController: NavHostController,
    themeViewModel: ThemeViewModel,
    modifier: Modifier = Modifier,
    externalPdfUri: Uri? = null,
    externalPdfRequestId: Int = 0
) {
    val context = LocalContext.current
    val activity = AroAdsConsent.activityFrom(context)
    val adsCanRequest by AroAdsConsent.canRequestAds.collectAsState()
    val adNetworkAvailable = rememberAdNetworkAvailable()
    val homeViewModel: HomeViewModel = viewModel()
    val prefs = context.getSharedPreferences("aro_scanner_prefs", Context.MODE_PRIVATE)
    var completedScanCount by remember { mutableIntStateOf(0) }
    var showInterstitialAfterDocument by remember { mutableStateOf(false) }

    LaunchedEffect(activity) {
        activity?.let { AroAdsConsent.gatherConsent(it) }
    }
    LaunchedEffect(activity, adsCanRequest, adNetworkAvailable) {
        if (adsCanRequest && adNetworkAvailable) {
            activity?.let { AroInterstitialAds.preload(it.applicationContext) }
        }
    }

    NavHost(
        navController = navController,
        startDestination = if (externalPdfUri != null) AroScreen.ExternalPdfViewer.createRoute(externalPdfUri) else AroScreen.Splash.route,
        modifier = modifier
    ) {
        composable(AroScreen.Splash.route) {
            SplashScreen(
                onSplashComplete = {
                    val isOnboardingCompleted = prefs.getBoolean("onboarding_completed", false)
                    val nextRoute = if (isOnboardingCompleted) AroScreen.Home.route else AroScreen.Onboarding.route

                    navController.navigate(nextRoute) {
                        popUpTo(AroScreen.Splash.route) { inclusive = true }
                    }
                }
            )
        }

        composable(AroScreen.Onboarding.route) {
            OnboardingScreen(
                onOnboardingComplete = {
                    prefs.edit().putBoolean("onboarding_completed", true).apply()
                    navController.navigate(AroScreen.Home.route) {
                        popUpTo(AroScreen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(AroScreen.Home.route) {
            HomeScreen(
                viewModel = homeViewModel,
                onNavigateToScanner = { mode ->
                    if (mode.equals("ID_CARDS", ignoreCase = true)) {
                        navController.navigate(AroScreen.IdCardLanding.route) { launchSingleTop = true }
                    } else {
                        navController.navigate(AroScreen.Scanner.createRoute(mode))
                    }
                },
                onNavigateToIdScanner = {
                    navController.navigate(AroScreen.IdCardLanding.route) { launchSingleTop = true }
                },
                onNavigateToEditor = { docId -> navController.navigate(AroScreen.PdfViewer.createRoute(docId)) },
                onNavigateToSettings = { navController.navigate(AroScreen.Settings.route) }
            )
        }

        composable(
            route = AroScreen.Scanner.route,
            arguments = listOf(
                navArgument("initialMode") {
                    type = NavType.StringType
                    defaultValue = "SINGLE"
                }
            )
        ) { backStackEntry ->
            val initialMode = backStackEntry.arguments?.getString("initialMode") ?: "SINGLE"
            ScannerScreen(
                initialModeName = initialMode,
                onNavigateBack = { navController.popBackStack() },
                onCaptureComplete = { docId, startInCrop ->
                    navController.navigate(AroScreen.Editor.createRoute(docId, startInCrop = startInCrop))
                },
                onOpenIdCardPicker = {
                    navController.navigate(AroScreen.IdCardLanding.route) { launchSingleTop = true }
                }
            )
        }

        composable(AroScreen.IdCardLanding.route) {
            IdCardLandingScreen(
                onClose = { navController.popBackStack() },
                onStartScan = { docType ->
                    navController.navigate(AroScreen.IdCardScanner.route)
                },
                onSelectCameraMode = { mode ->
                    navController.popBackStack()
                    navController.navigate(AroScreen.Scanner.createRoute(mode.name))
                }
            )
        }

        composable(AroScreen.IdCardScanner.route) {
            IdCardScannerScreen(
                onNavigateBack = { navController.popBackStack() },
                onCompleteIdScan = { docId ->
                    navController.popBackStack(AroScreen.IdCardLanding.route, true)
                    navController.navigate(AroScreen.IdCardPreview.createRoute(docId))
                }
            )
        }

        composable(AroScreen.IdCardPreview.route) { backStackEntry ->
            val docId = backStackEntry.arguments?.getString("docId") ?: "new_id_doc"
            IdCardPreviewScreen(
                docId = docId,
                onNavigateBack = { navController.popBackStack() },
                onSaveComplete = { prefix, category, pageCount ->
                    homeViewModel.refreshDocuments()
                    navController.popBackStack(AroScreen.Home.route, false)
                }
            )
        }

        composable(
            route = AroScreen.Editor.route,
            arguments = listOf(navArgument("startInCrop") {
                type = NavType.BoolType
                defaultValue = false
            })
        ) { backStackEntry ->
            val docId = backStackEntry.arguments?.getString("docId") ?: "new_doc"
            val startInCrop = backStackEntry.arguments?.getBoolean("startInCrop") ?: false
            EditorScreen(
                docId = docId,
                startInCrop = startInCrop,
                onNavigateBack = { navController.popBackStack() },
                onContinueBatch = { navController.popBackStack() },
                onSaveComplete = { savedId ->
                    homeViewModel.onCategorySelected("All")
                    homeViewModel.onSearchQueryChanged("")
                    homeViewModel.refreshDocuments()
                    completedScanCount += 1
                    showInterstitialAfterDocument = completedScanCount % 2 == 0
                    navController.popBackStack(AroScreen.Home.route, false)
                    navController.navigate(AroScreen.PdfViewer.createRoute(savedId))
                }
            )
        }

        composable(AroScreen.PdfViewer.route) { backStackEntry ->
            val docId = backStackEntry.arguments?.getString("docId") ?: ""
            PdfViewerScreen(
                documentId = docId,
                onNavigateBack = {
                    val returnToHome: () -> Unit = { navController.popBackStack() }
                    if (showInterstitialAfterDocument && activity != null) {
                        showInterstitialAfterDocument = false
                        AroInterstitialAds.showAfterSavedDocument(activity, returnToHome)
                    } else {
                        returnToHome()
                    }
                },
                onEditPdfClick = { targetId -> navController.navigate(AroScreen.Editor.createRoute(targetId)) }
            )
        }

        composable(AroScreen.ExternalPdfViewer.route) { backStackEntry ->
            val rawUri = backStackEntry.arguments?.getString("uri")
            val uri = rawUri?.let(Uri::parse)
            PdfViewerScreen(
                documentId = null,
                externalUri = uri,
                onNavigateBack = {
                    if (!navController.popBackStack()) navController.navigate(AroScreen.Home.route) { launchSingleTop = true }
                },
                onEditPdfClick = { targetId ->
                    homeViewModel.refreshDocuments()
                    navController.navigate(AroScreen.Editor.createRoute(targetId))
                }
            )
        }

        composable(AroScreen.Settings.route) {
            SettingsScreen(
                themeViewModel = themeViewModel,
                onNavigateBack = { navController.popBackStack() },
                onLibraryUpdated = homeViewModel::refreshDocuments
            )
        }

    }

    LaunchedEffect(externalPdfRequestId) {
        if (externalPdfRequestId > 0 && externalPdfUri != null) {
            val currentExternalUri = navController.currentBackStackEntry?.arguments?.getString("uri")
            if (navController.currentDestination?.route != AroScreen.ExternalPdfViewer.route || currentExternalUri != externalPdfUri.toString()) {
                navController.navigate(AroScreen.ExternalPdfViewer.createRoute(externalPdfUri)) { launchSingleTop = true }
            }
        }
    }
}

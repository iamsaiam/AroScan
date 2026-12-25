package com.aroet.aroscan.navigation

import android.net.Uri

sealed class AroScreen(val route: String) {
    object Splash : AroScreen("splash")
    object Onboarding : AroScreen("onboarding")
    object Home : AroScreen("home")
    object Scanner : AroScreen("scanner?initialMode={initialMode}") {
        fun createRoute(initialMode: String = "SINGLE") = "scanner?initialMode=$initialMode"
    }
    object IdCardLanding : AroScreen("id_card_landing")
    object IdCardScanner : AroScreen("id_card_scanner")
    object IdCardPreview : AroScreen("id_card_preview/{docId}") {
        fun createRoute(docId: String) = "id_card_preview/$docId"
    }
    object Editor : AroScreen("editor/{docId}?startInCrop={startInCrop}") {
        fun createRoute(docId: String, startInCrop: Boolean = false) =
            "editor/${Uri.encode(docId)}?startInCrop=$startInCrop"
    }
    object PdfViewer : AroScreen("pdf_viewer/{docId}") {
        fun createRoute(docId: String) = "pdf_viewer/${Uri.encode(docId)}"
    }
    object ExternalPdfViewer : AroScreen("external_pdf_viewer/{uri}") {
        fun createRoute(uri: Uri) = "external_pdf_viewer/${Uri.encode(uri.toString())}"
    }
    object Settings : AroScreen("settings")
}

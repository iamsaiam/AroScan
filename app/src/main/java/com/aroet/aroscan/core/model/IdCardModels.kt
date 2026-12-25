package com.aroet.aroscan.core.model

enum class IdDocumentType(
    val title: String,
    val description: String,
    val aspectRatio: Float, // width / height
    val requiresTwoSides: Boolean
) {
    NATIONAL_ID("National ID", "Front & back onto 1 page", 1.58f, true),
    DRIVERS_LICENSE("Driver's License", "Front & back license scan", 1.58f, true),
    PASSPORT("Passport", "Identity page booklet scan", 1.42f, false),
    BANK_CARD("Bank Card", "Credit / Debit card scan", 1.58f, true),
    CERTIFICATE("Certificate", "Degree & official documents", 0.70f, false)
}

enum class IdPageLayout(val title: String, val description: String) {
    A4_TWO_SIDES("A4 - 2 in 1", "Front & Back on single A4 page"),
    A4_REAL_SIZE("A4 - 1:1 Scale", "Original real-world card dimensions"),
    SINGLE_PAGE_FULL("Full Page", "Fills entire document page")
}

data class WatermarkConfig(
    val isEnabled: Boolean = false,
    val text: String = "FOR OFFICIAL USE ONLY",
    val opacity: Float = 0.3f
)

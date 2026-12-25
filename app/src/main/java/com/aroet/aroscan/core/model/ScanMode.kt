package com.aroet.aroscan.core.model

enum class ScanMode(val title: String, val description: String) {
    SINGLE("Single", "Single page document"),
    BATCH("Batch", "Multi-page document"),
    ID_CARD("ID Card", "Front and back ID capture"),
    PASSPORT("Passport", "Passport booklet capture"),
    BOOK("Book", "Dual page curve correction")
}

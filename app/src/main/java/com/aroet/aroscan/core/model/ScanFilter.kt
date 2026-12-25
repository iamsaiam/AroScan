package com.aroet.aroscan.core.model

enum class ScanFilter(val title: String, val id: Int) {
    ORIGINAL("Original", 0),
    LIGHTEN("Lighten", 1),
    MAGIC_PRO("Magic Pro", 2),
    NO_SHADOW("No Shadow", 3),
    BLACK_WHITE("B&W", 4),
    ECO("Eco", 5),
    GRAYSCALE("Grayscale", 6),
    ENHANCE("Enhance", 7)
}

package com.milad.vpn.ui

/**
 * Simplified country outlines for the offline XNET home globe.
 * Derived from Natural Earth 1:110m Admin-0 country boundaries (public domain).
 * Coordinates are [longitude, latitude]; tiny countries may be omitted at this scale.
 * Data is split across source files to avoid JVM's 64 KiB method limit in <clinit>.
 */
internal val HomeCountryBordersDetailed: List<List<Pair<Float, Float>>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
    HomeCountryBordersPart1 + HomeCountryBordersPart2 + HomeCountryBordersPart3 + HomeCountryBordersPart4
}

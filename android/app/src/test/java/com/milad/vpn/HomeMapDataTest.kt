package com.milad.vpn

import com.milad.vpn.ui.HomeMapLandDetailed
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the detailed home-globe coastline data (4.3.9 home polish): every
 * polygon must be a closed-ish ring of in-range (longitude, latitude) points,
 * and the data must stay meaningfully more detailed than the legacy 6-polygon
 * [HomeMapLand] blobs it replaced.
 */
class HomeMapDataTest {

    @Test
    fun detailedMapHasManyPolygonsAndPoints() {
        assertTrue(HomeMapLandDetailed.size >= 12)
        assertTrue(HomeMapLandDetailed.sumOf { it.size } >= 200)
    }

    @Test
    fun detailedMapPointsAreInRange() {
        for (polygon in HomeMapLandDetailed) {
            assertTrue(polygon.size >= 3)
            for ((lon, lat) in polygon) {
                assertTrue("lon $lon out of range", lon in -180f..180f)
                assertTrue("lat $lat out of range", lat in -90f..90f)
            }
        }
    }
}

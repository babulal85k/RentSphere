package com.rentsphere.app

import com.rentsphere.app.data.model.RentalItem
import com.rentsphere.app.ui.taker.NearbyRentersEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyRentersDomainTest {

    private val mumbaiLat = 19.0760
    private val mumbaiLon = 72.8777

    private val sampleItems = listOf(
        RentalItem(
            id = "i1",
            ownerId = "owner_near",
            ownerName = "Bandra Cine Rentals",
            title = "Sony FX3",
            dailyRateInr = 2200,
            rating = 4.9,
            city = "Mumbai",
            state = "Maharashtra",
            pinCode = "400050",
            latitude = 19.0600,
            longitude = 72.8360,
            allowVendorDelivery = true,
            allowCustomerPickup = true
        ),
        RentalItem(
            id = "i2",
            ownerId = "owner_near",
            ownerName = "Bandra Cine Rentals",
            title = "DJI Gimbal",
            dailyRateInr = 800,
            rating = 4.7,
            city = "Mumbai",
            state = "Maharashtra",
            pinCode = "400050",
            latitude = 19.0600,
            longitude = 72.8360,
            allowVendorDelivery = true,
            allowCustomerPickup = true
        ),
        RentalItem(
            id = "i3",
            ownerId = "owner_far",
            ownerName = "Pune Gear Hub",
            title = "Canon R5",
            dailyRateInr = 1900,
            rating = 4.8,
            city = "Pune",
            state = "Maharashtra",
            pinCode = "411001",
            latitude = 18.5204,
            longitude = 73.8567,
            allowCustomerPickup = true
        ),
        RentalItem(
            id = "i4",
            ownerId = "owner_nocoords",
            ownerName = "Unpinned Studio",
            title = "Aputure Light",
            dailyRateInr = 1000,
            rating = 5.0,
            city = "Jaipur",
            state = "Rajasthan",
            pinCode = "302001",
            latitude = 0.0,
            longitude = 0.0
        )
    )

    @Test
    fun groupsByOwnerAndSortsNearestFirst() {
        val renters = NearbyRentersEngine.buildNearbyRenters(
            items = sampleItems,
            userLat = mumbaiLat,
            userLon = mumbaiLon,
            maxRadiusKm = null
        )

        assertEquals(3, renters.size)
        assertEquals("owner_near", renters[0].ownerId)
        assertEquals(2, renters[0].itemCount)
        assertEquals(800, renters[0].lowestDailyRateInr)
        assertNotNull(renters[0].distanceKm)
        assertTrue(renters[0].distanceKm!! < 10.0)

        assertEquals("owner_far", renters[1].ownerId)
        assertNotNull(renters[1].distanceKm)
        assertTrue(renters[1].distanceKm!! > 100.0)

        assertEquals("owner_nocoords", renters[2].ownerId)
        assertNull(renters[2].distanceKm)
    }

    @Test
    fun filtersStrictlyByRadiusWhenUserCoordinatesAvailable() {
        val within15Km = NearbyRentersEngine.buildNearbyRenters(
            items = sampleItems,
            userLat = mumbaiLat,
            userLon = mumbaiLon,
            maxRadiusKm = 15.0
        )
        assertEquals(1, within15Km.size)
        assertEquals("owner_near", within15Km.first().ownerId)
    }

    @Test
    fun doesNotFabricateDistancesWhenUserGpsIsMissing() {
        val renters = NearbyRentersEngine.buildNearbyRenters(
            items = sampleItems,
            userLat = 0.0,
            userLon = 0.0,
            maxRadiusKm = 15.0
        )
        assertEquals(3, renters.size)
        assertTrue(renters.all { it.distanceKm == null })
    }
}

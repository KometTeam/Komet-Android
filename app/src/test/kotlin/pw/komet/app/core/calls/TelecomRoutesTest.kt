package pw.komet.app.core.calls

import androidx.core.telecom.CallEndpointCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelecomRoutesTest {
    private val builtIn = listOf(AudioRoute.Earpiece, AudioRoute.Speaker)

    @Test
    fun onlySupportedEndpointTypesBecomeRoutes() {
        assertEquals(AudioRoute.Earpiece, telecomRoute(CallEndpointCompat.TYPE_EARPIECE))
        assertEquals(AudioRoute.Speaker, telecomRoute(CallEndpointCompat.TYPE_SPEAKER))
        assertEquals(AudioRoute.Bluetooth, telecomRoute(CallEndpointCompat.TYPE_BLUETOOTH))
        assertEquals(AudioRoute.Headset, telecomRoute(CallEndpointCompat.TYPE_WIRED_HEADSET))
        assertNull(telecomRoute(CallEndpointCompat.TYPE_STREAMING))
        assertNull(telecomRoute(CallEndpointCompat.TYPE_UNKNOWN))
        assertNull(telecomRoute(Int.MAX_VALUE))
    }

    @Test
    fun speakerDefaultWaitsForAnAvailableEndpointAndDoesNotFightLaterRouteChanges() {
        val requests = mutableListOf<AudioRoute>()
        val routes = TelecomRoutePreference(true) { requests += it }
        routes.endpoints(null, builtIn)
        routes.endpoints(AudioRoute.Earpiece, listOf(AudioRoute.Earpiece))
        assertTrue(requests.isEmpty())
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        routes.endpoints(AudioRoute.Speaker, builtIn)
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        assertEquals(listOf(AudioRoute.Speaker), requests)
    }

    @Test
    fun videoFollowsTheBuiltInRoutesUntilTheUserChoosesOne() {
        val requests = mutableListOf<AudioRoute>()
        val routes = TelecomRoutePreference(false) { requests += it }
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        routes.select(AudioRoute.Bluetooth, byUser = true)
        routes.videoChanged(true)
        routes.endpoints(AudioRoute.Speaker, builtIn)
        routes.videoChanged(false)
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        routes.select(AudioRoute.Speaker, byUser = true)
        routes.endpoints(AudioRoute.Speaker, builtIn)
        routes.videoChanged(true)
        routes.videoChanged(false)
        assertEquals(listOf(AudioRoute.Speaker, AudioRoute.Earpiece, AudioRoute.Speaker), requests)
    }

    @Test
    fun theGroupDefaultWaitsUntilTheHeadsetIsGoneFromBothFlows() {
        for (device in listOf(AudioRoute.Bluetooth, AudioRoute.Headset)) {
            val requests = mutableListOf<AudioRoute>()
            val routes = TelecomRoutePreference(true) { requests += it }
            routes.endpoints(AudioRoute.Earpiece, builtIn + device)
            routes.endpoints(device, builtIn + device)
            routes.videoChanged(false)
            routes.videoChanged(true)
            routes.endpoints(device, builtIn)
            assertTrue(requests.isEmpty())
            routes.endpoints(AudioRoute.Earpiece, builtIn)
            assertEquals(listOf(AudioRoute.Speaker), requests)
        }
    }

    @Test
    fun bluetoothArrivingBeforeDispatchSupersedesAPendingSpeakerDefault() {
        val requests = mutableListOf<AudioRoute>()
        val routes = TelecomRoutePreference(true) { requests += it }
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        assertTrue(routes.stillWanted(requests.single()))
        routes.endpoints(AudioRoute.Earpiece, builtIn + AudioRoute.Bluetooth)
        assertFalse(routes.stillWanted(requests.single()))
        routes.select(AudioRoute.Bluetooth, byUser = true)
        assertTrue(routes.stillWanted(AudioRoute.Bluetooth))
        routes.endpoints(AudioRoute.Bluetooth, builtIn + AudioRoute.Bluetooth)
        assertFalse(routes.stillWanted(AudioRoute.Bluetooth))
    }

    @Test
    fun onlyAnActiveCallCanChangeTheRoute() {
        val requests = mutableListOf<AudioRoute>()
        val routes = TelecomRoutePreference(true) { requests += it }
        routes.endpoints(AudioRoute.Earpiece, builtIn, enabled = false)
        routes.select(AudioRoute.Speaker, byUser = true)
        assertTrue(requests.isEmpty())
        routes.endpoints(AudioRoute.Earpiece, builtIn, enabled = true)
        assertEquals(AudioRoute.Speaker, requests.single())
        routes.endpoints(AudioRoute.Earpiece, builtIn, enabled = false)
        assertFalse(routes.stillWanted(AudioRoute.Speaker))
        routes.videoChanged(false)
        routes.videoChanged(true)
        assertEquals(1, requests.size)
    }

    @Test
    fun explicitEarpieceSelectionSurvivesVideoAndBluetoothChanges() {
        val requests = mutableListOf<AudioRoute>()
        val routes = TelecomRoutePreference(true) { requests += it }
        routes.endpoints(AudioRoute.Bluetooth, builtIn + AudioRoute.Bluetooth)
        routes.select(AudioRoute.Earpiece, byUser = true)
        routes.endpoints(AudioRoute.Earpiece, builtIn + AudioRoute.Bluetooth)
        routes.endpoints(AudioRoute.Earpiece, builtIn)
        routes.videoChanged(false)
        routes.videoChanged(true)
        assertEquals(listOf(AudioRoute.Earpiece), requests)
    }
}

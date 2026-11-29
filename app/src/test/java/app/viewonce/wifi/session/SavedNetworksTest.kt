package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.storage.MAX_SAVED_NETWORKS
import app.viewonce.wifi.storage.mergeSavedNetworks
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedNetworksTest {
    @Test fun newestFirstUniqueAndCapped() {
        var list = emptyList<HotspotConfig>()
        repeat(8) { list = mergeSavedNetworks(list, HotspotConfig("Net$it", "password$it", maxClients = 3)) }
        assertEquals(MAX_SAVED_NETWORKS, list.size)
        assertEquals("Net7", list.first().ssid)
        list = mergeSavedNetworks(list, HotspotConfig("Net4", "password4"))
        assertEquals(listOf("Net4", "Net7", "Net6", "Net5", "Net3"), list.map { it.ssid })
        assertEquals(0, list.first().maxClients) // session-specific limits aren't remembered
    }
}

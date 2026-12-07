package com.v2ray.ang.core.aether

import com.v2ray.ang.core.AetherScanResult
import com.v2ray.ang.core.aether.AetherProfileRepository.Mode
import com.v2ray.ang.core.aether.AetherProfileRepository.Result
import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN Aether Lab: profile persistence rules: add-only, explicit rename, confirmed delete, rescan as a new profile. */
class AetherProfileRepositoryTest {

    private class MemoryStore : AetherProfileStore {
        val profiles = linkedMapOf<String, ProfileItem>()
        var next = 0
        override fun get(guid: String) = profiles[guid]?.copy()
        override fun add(profile: ProfileItem): String = "g${++next}".also { profiles[it] = profile.copy() }
        override fun update(guid: String, profile: ProfileItem) { profiles[guid] = profile.copy() }
        override fun remove(guid: String) { profiles.remove(guid) }
        override fun allRemarks() = profiles.values.map { it.remarks }.toSet()
    }

    private fun profile(remarks: String = "WARP", ip: AetherIpVersion = AetherIpVersion.V4) = ProfileItem.create(EConfigType.AETHER).apply {
        this.remarks = remarks
        aetherProtocol = AetherProtocol.MASQUE.type
        aetherTransport = AetherTransport.HTTP2.type
        aetherIpVersion = ip.type
        server = "162.159.197.3"
        serverPort = "443"
    }

    private val v4 = AetherScanResult(AetherEndpoint("162.159.198.2", 8443))

    @Test
    fun saveAsNewAddsPinnedOrAutoAndNeverReplaces() {
        val store = MemoryStore()
        val repo = AetherProfileRepository(store) { 42L }
        val original = store.add(profile())
        val pinned = repo.saveAsNew(profile(), v4, Mode.PINNED, "WARP") as Result.Ok
        val auto = repo.saveAsNew(profile(), v4, Mode.AUTO, "WARP") as Result.Ok
        assertEquals(3, store.profiles.size)
        assertEquals("162.159.197.3", store.profiles[original]!!.server)
        assertEquals("WARP 2", store.profiles[pinned.guid]!!.remarks)
        assertEquals("8443", store.profiles[pinned.guid]!!.serverPort)
        assertEquals("WARP 3", store.profiles[auto.guid]!!.remarks)
        assertNull(store.profiles[auto.guid]!!.server)
        assertEquals(Mode.AUTO, AetherProfileRepository.modeOf(store.profiles[auto.guid]!!))
        assertEquals(42L, store.profiles[auto.guid]!!.addedTime)
    }

    @Test
    fun invalidProfilesAreNotSaved() {
        val store = MemoryStore()
        val repo = AetherProfileRepository(store)
        // An IPv6 endpoint for an IPv4-only profile.
        val v6 = AetherScanResult(AetherEndpoint("2606:4700::1", 443))
        assertTrue(repo.saveAsNew(profile(), v6, Mode.PINNED, "x") is Result.Invalid)
        // A two-hop result does not fit a single-hop profile.
        assertTrue(repo.saveAsNew(profile(), AetherScanResult(v4.endpoint, v4.endpoint), Mode.PINNED, "x") is Result.Invalid)
        assertTrue(store.profiles.isEmpty())
        assertTrue(AetherProfileRepository.problemOf(profile().apply { serverPort = null })!!.contains("both"))
        assertTrue(AetherProfileRepository.problemOf(profile().apply { aetherProtocol = AetherProtocol.MIM.type })!!.contains("single-hop"))
        assertTrue(AetherProfileRepository.problemOf(ProfileItem.create(EConfigType.VMESS).apply { remarks = "v" }) != null)
        assertNull(AetherProfileRepository.problemOf(profile(ip = AetherIpVersion.DUAL)))
    }

    @Test
    fun renameDuplicateAndConfirmedDelete() {
        val store = MemoryStore()
        val repo = AetherProfileRepository(store)
        val a = store.add(profile("A"))
        store.add(profile("B"))
        assertEquals(Result.NameTaken, repo.rename(a, "B"))
        assertTrue(repo.rename(a, "  ") is Result.Invalid)
        assertEquals(Result.Ok(a), repo.rename(a, "A2"))
        assertEquals("A2", store.profiles[a]!!.remarks)
        assertEquals("162.159.197.3", store.profiles[a]!!.server)
        val copy = repo.duplicate(a) as Result.Ok
        assertEquals("A2 copy", store.profiles[copy.guid]!!.remarks)
        assertEquals("A2 copy 2", store.profiles[(repo.duplicate(a) as Result.Ok).guid]!!.remarks)
        assertEquals(Result.NeedsConfirmation, repo.delete(a, confirmed = false))
        assertTrue(a in store.profiles)
        assertEquals(Result.Ok(a), repo.delete(a, confirmed = true))
        assertTrue(a !in store.profiles)
        assertEquals(Result.NotFound, repo.delete("nope", confirmed = true))
    }

    @Test
    fun rescanSavesANewProfileAndLeavesTheOriginal() = runTest {
        val store = MemoryStore()
        val repo = AetherProfileRepository(store)
        val a = store.add(profile("A"))
        var scannedWith: ProfileItem? = null
        val r = repo.rescan(a) { scannedWith = it; v4 } as Result.Ok
        assertNull(scannedWith!!.server)
        assertEquals("162.159.197.3", store.profiles[a]!!.server)
        assertEquals("A rescan", store.profiles[r.guid]!!.remarks)
        assertEquals("162.159.198.2", store.profiles[r.guid]!!.server)
        assertTrue(repo.rescan(a) { null } is Result.Invalid)
        assertEquals(2, store.profiles.size)
    }

    @Test
    fun reconnectFollowsTheProfilesMode() {
        val store = MemoryStore()
        val repo = AetherProfileRepository(store) { 10_000_000L }
        val pinned = store.add(profile("P"))
        val auto = store.add(profile("A").apply { server = null; serverPort = null })
        val last = AetherEndpointScanner.LastConnection("1.1.1.1:443", "", "masque-h2", emptyList())
        assertEquals(
            AetherEndpointScanner.ReconnectAction.DialPinned(AetherEndpoint("162.159.197.3", 443)),
            repo.reconnect(pinned, last, masqueOverHttp2 = true, failuresInRow = 0, lastRescanAt = null),
        )
        assertEquals(
            AetherEndpointScanner.ReconnectAction.QuickReconnect(listOf(AetherEndpoint("1.1.1.1", 443))),
            repo.reconnect(auto, last, masqueOverHttp2 = true, failuresInRow = 0, lastRescanAt = null),
        )
        assertNull(repo.reconnect("missing", last, true, 0, null))
    }
}

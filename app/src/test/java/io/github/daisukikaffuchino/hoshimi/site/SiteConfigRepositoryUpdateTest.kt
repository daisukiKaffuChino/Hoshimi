package io.github.daisukikaffuchino.hoshimi.site

import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.model.CookiePolicy
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class SiteConfigRepositoryUpdateTest {

    private class FakeSiteConfDao(
        private val readDelayMs: Long = 0L
    ) : SiteConfDao {
        private val table = ConcurrentHashMap<String, SiteConfEntity>()
        private val flow = MutableStateFlow<List<SiteConfEntity>>(emptyList())

        override suspend fun upsert(conf: SiteConfEntity) {
            table[conf.domain] = conf
            flow.value = table.values.sortedBy { it.domain }
        }

        override suspend fun getByDomain(domain: String): SiteConfEntity? {
            if (readDelayMs > 0L) delay(readDelayMs)
            return table[domain]
        }

        override fun observeAll(): Flow<List<SiteConfEntity>> = flow

        override suspend fun getAll(): List<SiteConfEntity> =
            table.values.sortedBy { it.domain }

        override suspend fun deleteByDomain(domain: String) {
            table.remove(domain)
            flow.value = table.values.sortedBy { it.domain }
        }
    }

    private fun newRepo(dao: SiteConfDao): SiteConfigRepository =
        SiteConfigRepository(
            siteConfDao = dao,
            isWifiConnectedProvider = { true },
            observeOnInit = false
        )

    @Test
    fun sequentialUpdates_preserveAllPreviouslyToggledFields() = runBlocking {
        val dao = FakeSiteConfDao()
        val repo = newRepo(dao)
        val domain = "Example.COM"

        repo.updateOverride(domain) { (it ?: SiteConfig(enabled = true)).copy(enabled = true, javascript = false) }
        repo.updateOverride(domain) { (it ?: SiteConfig(enabled = true)).copy(enabled = true, cookies = CookiePolicy.BLOCK) }
        repo.updateOverride(domain) { (it ?: SiteConfig(enabled = true)).copy(enabled = true, images = false) }
        repo.updateOverride(domain) { (it ?: SiteConfig(enabled = true)).copy(enabled = true, desktopMode = true) }

        val stored = repo.getOverrideSync("example.com")
        assertNotNull(stored)
        assertTrue(stored!!.enabled)
        assertEquals(false, stored.javascript)
        assertEquals(CookiePolicy.BLOCK, stored.cookies)
        assertEquals(false, stored.images)
        assertEquals(true, stored.desktopMode)

        val persisted = dao.getByDomain("example.com")?.let { SiteConfig.fromJson(it.data) }
        assertEquals(stored, persisted)
    }

    @Test
    fun concurrentUpdates_acrossDistinctFields_loseZeroUpdates() = runBlocking {
        val dao = FakeSiteConfDao(readDelayMs = 15L)
        val repo = newRepo(dao)
        val domain = "example.com"

        val jobs = listOf(
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, javascript = false) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, cookies = CookiePolicy.BLOCK_THIRD_PARTY) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, images = false) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, desktopMode = true) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, popups = true) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, pageRedirection = SitePermissionMode.BLOCK) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, openApp = SitePermissionMode.ASK) } },
            async { repo.updateOverride(domain) { (it ?: SiteConfig()).copy(enabled = true, textSize = 140) } }
        )
        jobs.awaitAll()

        val result = dao.getByDomain(domain)?.let { SiteConfig.fromJson(it.data) }
        assertNotNull(result)
        assertTrue(result!!.enabled)
        assertEquals(false, result.javascript)
        assertEquals(CookiePolicy.BLOCK_THIRD_PARTY, result.cookies)
        assertEquals(false, result.images)
        assertEquals(true, result.desktopMode)
        assertEquals(true, result.popups)
        assertEquals(SitePermissionMode.BLOCK, result.pageRedirection)
        assertEquals(SitePermissionMode.ASK, result.openApp)
        assertEquals(140, result.textSize)
    }

    @Test
    fun clearOverride_removesSyncCacheAndDb_andNextUpdateStartsFresh() = runBlocking {
        val dao = FakeSiteConfDao()
        val repo = newRepo(dao)

        repo.updateOverride("example.com") {
            (it ?: SiteConfig()).copy(enabled = true, javascript = false, textSize = 160)
        }
        assertNotNull(repo.getOverrideSync("example.com"))

        repo.clearOverride("example.com")
        assertNull(repo.getOverrideSync("example.com"))
        assertNull(dao.getByDomain("example.com"))

        repo.updateOverride("example.com") {
            (it ?: SiteConfig()).copy(enabled = true, cookies = CookiePolicy.BLOCK)
        }
        val fresh = repo.getOverrideSync("example.com")
        assertNotNull(fresh)
        assertEquals(CookiePolicy.BLOCK, fresh!!.cookies)
        assertNull(fresh.javascript)
        assertNull(fresh.textSize)
    }

    @Test
    fun getOverrideSync_reflectsWritesImmediatelyWithoutFlowCollector() = runBlocking {
        val dao = FakeSiteConfDao()
        val repo = newRepo(dao)

        assertNull(repo.getOverrideSync("example.com"))
        repo.saveOverride("EXAMPLE.COM", SiteConfig(enabled = true, adBlock = false))
        val immediate = repo.getOverrideSync("example.com")
        assertNotNull(immediate)
        assertEquals(false, immediate!!.adBlock)
    }
}

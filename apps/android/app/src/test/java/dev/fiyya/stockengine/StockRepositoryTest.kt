package dev.fiyya.stockengine

import dev.fiyya.stockengine.data.local.ApiCacheDao
import dev.fiyya.stockengine.data.local.ApiCacheEntity
import dev.fiyya.stockengine.data.remote.ApiClientFactory
import dev.fiyya.stockengine.data.remote.FinancialSnapshotDto
import dev.fiyya.stockengine.data.remote.HealthResponse
import dev.fiyya.stockengine.data.repository.StockRepository
import dev.fiyya.stockengine.data.repository.UiDataState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

private class FakeCacheDao : ApiCacheDao {
    private val store = mutableMapOf<String, ApiCacheEntity>()
    override suspend fun get(key: String): ApiCacheEntity? = store[key]
    override suspend fun put(entry: ApiCacheEntity) { store[entry.cacheKey] = entry }
    override suspend fun clearAll() { store.clear() }
}

class StockRepositoryTest {
    @Test
    fun offlineWithCacheReturnsStaleAndDisablesWrites() = runTest {
        val dao = FakeCacheDao()
        val repo = StockRepository(dao)

        val online = repo.fetchWithReadCache("health", HealthResponse.serializer()) {
            HealthResponse(status = "ok", syncMode = "LIVE")
        }
        assertTrue(online is UiDataState.Online)
        assertFalse(online.isOffline)

        val offline = repo.fetchWithReadCache("health", HealthResponse.serializer()) {
            throw IOException("Airplane mode")
        }
        assertTrue(offline is UiDataState.OfflineStale)
        assertTrue(offline.isOffline)
        assertEquals("LIVE", offline.dataOrNull()?.syncMode)
    }

    @Test
    fun nullFinancialFieldsStayNullNeverZero() {
        val raw = """{"period":"2026Q3","source":"idx_auto","npl":null,"car":null,"roe":22.27}"""
        val parsed = ApiClientFactory.json.decodeFromString(FinancialSnapshotDto.serializer(), raw)
        assertNull(parsed.npl)
        assertNull(parsed.car)
        assertEquals(22.27, parsed.roe ?: 0.0, 0.001)
    }
}

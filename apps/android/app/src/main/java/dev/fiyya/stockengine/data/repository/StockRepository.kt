package dev.fiyya.stockengine.data.repository

import dev.fiyya.stockengine.data.local.ApiCacheDao
import dev.fiyya.stockengine.data.local.ApiCacheEntity
import dev.fiyya.stockengine.data.remote.ApiClientFactory
import kotlinx.serialization.KSerializer
import retrofit2.HttpException
import java.io.IOException

sealed class UiDataState<out T> {
    data object Loading : UiDataState<Nothing>()
    data class Online<T>(val data: T) : UiDataState<T>()
    data class OfflineStale<T>(val data: T, val fetchedAtEpochMs: Long) : UiDataState<T>()
    data class OfflineEmpty(val message: String) : UiDataState<Nothing>()
    data object Unauthorized : UiDataState<Nothing>()
    data class Error(val message: String) : UiDataState<Nothing>()

    val isOffline: Boolean
        get() = this is OfflineStale || this is OfflineEmpty

    fun dataOrNull(): T? = when (this) {
        is Online -> data
        is OfflineStale -> data
        else -> null
    }
}

class StockRepository(private val cacheDao: ApiCacheDao) {
    private val json = ApiClientFactory.json

    suspend fun <T> fetchWithReadCache(
        cacheKey: String,
        serializer: KSerializer<T>,
        remoteCall: suspend () -> T
    ): UiDataState<T> {
        return try {
            val fresh = remoteCall()
            val encoded = json.encodeToString(serializer, fresh)
            cacheDao.put(ApiCacheEntity(cacheKey, encoded, System.currentTimeMillis()))
            UiDataState.Online(fresh)
        } catch (e: HttpException) {
            if (e.code() == 401) {
                UiDataState.Unauthorized
            } else {
                UiDataState.Error("Error server (${e.code()}): ${e.message()}")
            }
        } catch (e: IOException) {
            val cached = cacheDao.get(cacheKey)
            if (cached != null) {
                runCatching { json.decodeFromString(serializer, cached.payloadJson) }
                    .map { UiDataState.OfflineStale(it, cached.fetchedAtEpochMs) }
                    .getOrElse { UiDataState.OfflineEmpty("Tidak dapat terhubung ke server.") }
            } else {
                UiDataState.OfflineEmpty("Offline — belum ada cache lokal. Coba lagi saat terhubung.")
            }
        } catch (e: Exception) {
            UiDataState.Error(e.localizedMessage ?: "Terjadi kesalahan tidak terduga.")
        }
    }
}

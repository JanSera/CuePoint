package com.cuepoint

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SpotifyApiTest {

    // In memory. Like the real one, an update from a cancelled coroutine is not written.
    private class FakeDataStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            currentCoroutineContext().ensureActive()
            return transform(data.value).also { data.value = it }
        }
        operator fun get(key: String) = data.value[stringPreferencesKey(key)]
    }

    @Test
    fun `a refresh finishes and saves its tokens when the caller is cancelled`() = runBlocking {
        val refreshSent = CountDownLatch(1)
        val refreshMayAnswer = CountDownLatch(1)
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val isRefresh = chain.request().url.host == "accounts.spotify.com"
            if (isRefresh) {
                refreshSent.countDown()
                refreshMayAnswer.await(5, TimeUnit.SECONDS)
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (isRefresh) 200 else 401)
                .message("")
                .body((if (isRefresh) """{"access_token":"access2","refresh_token":"refresh2"}""" else "").toResponseBody())
                .build()
        }).build()
        val store = FakeDataStore()
        val api = SpotifyApi(store, http)
        api.saveToken("access1")
        api.saveRefreshToken("refresh1")

        val caller = launch(Dispatchers.Default) { api.getPlaybackState() }
        assertTrue(refreshSent.await(5, TimeUnit.SECONDS))
        caller.cancel()   // what a disarm does to the loop's GET
        refreshMayAnswer.countDown()
        caller.join()

        assertEquals("access2", store["access_token"])
        assertEquals("refresh2", store["refresh_token"])
    }
}

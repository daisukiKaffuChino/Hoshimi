package io.github.daisukikaffuchino.hoshimi.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.daisukikaffuchino.hoshimi.network.DynamicProxySelector
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadOkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(proxySelector: DynamicProxySelector): OkHttpClient =
        OkHttpClient.Builder()
            .proxySelector(proxySelector)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

    /**
     * Dedicated download OkHttpClient:
     * - Shares the same [DynamicProxySelector] synchronized with WebView `ProxyController`.
     * - Raises `maxRequestsPerHost` to 24 (default is 5) so multi-chunk downloads are not throttled.
     * - Uses longer read/connect timeouts suitable for large files.
     */
    @Provides
    @Singleton
    @DownloadOkHttpClient
    fun provideDownloadOkHttpClient(proxySelector: DynamicProxySelector): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 24
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .proxySelector(proxySelector)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

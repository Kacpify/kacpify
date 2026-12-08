package com.kacpify.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.kacpify.app.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

class KacpifyApplication : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        val locale = Locale.getDefault()
        NewPipe.init(
            container.newPipeDownloader,
            Localization(locale.language.ifBlank { "en" }, locale.country.ifBlank { "US" }),
            ContentCountry(locale.country.ifBlank { "US" })
        )

        // Repair any legacy cached tracks that had playlist covers stored as track art
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { container.musicRepository.repairBrokenArtworkCache() }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val lowMem = com.kacpify.app.ui.theme.DevicePerformanceClassifier.isLowMemoryDevice(this)
        val imageHttpClient = container.httpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .build()
                chain.proceed(req)
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(if (lowMem) 0.14 else 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "artwork_cache"))
                    .maxSizeBytes(if (lowMem) 80L * 1024L * 1024L else 140L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(if (lowMem) 0 else 160)
            .build()
    }
}

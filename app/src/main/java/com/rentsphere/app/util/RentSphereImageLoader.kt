package com.rentsphere.app.util

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Size
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Centralized Coil 3 ImageLoader configuration and tiered ImageRequest builders.
 *
 * Strategy:
 * - Bounded memory cache (18% of heap) + 50 MB LRU disk cache in app cacheDir.
 * - Shared OkHttp connection pool for low-latency image fetching and automatic
 *   cancellation when lazy grid items leave the viewport.
 * - 3 explicit decode tiers so small grid cards never decode multi-megapixel bitmaps:
 *     1. Grid thumbnails: 360x270, Precision.INEXACT, RGB_565 (~50% less RAM), no fade jitter.
 *     2. Detail hero images: 1200x900, Precision.INEXACT, subtle crossfade.
 *     3. Full-screen inspection gallery: Size.ORIGINAL, ARGB_8888 (preserves full quality).
 */
object RentSphereImageLoader {

    private const val MEMORY_CACHE_PERCENT = 0.18
    private const val DISK_CACHE_MAX_BYTES = 50L * 1024L * 1024L // 50 MB
    private const val DISK_CACHE_DIR_NAME = "rentsphere_image_cache"

    fun create(context: PlatformContext): ImageLoader {
        val appContext = context.applicationContext
        val okHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(appContext)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, MEMORY_CACHE_PERCENT)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve(DISK_CACHE_DIR_NAME))
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .allowHardware(true)
            .crossfade(false)
            .build()
    }
}

object RentSphereImageRequests {

    const val GRID_THUMB_WIDTH_PX = 360
    const val GRID_THUMB_HEIGHT_PX = 270
    const val AVATAR_THUMB_PX = 160
    const val DETAIL_HERO_WIDTH_PX = 1200
    const val DETAIL_HERO_HEIGHT_PX = 900

    /**
     * Lightweight downsampled request for 2-column product grid cards and horizontal shelves.
     * Uses RGB_565 (2 bytes/px vs 4 bytes/px ARGB_8888) and Precision.INEXACT so Coil
     * downsamples during decode without inflating full-resolution bitmaps on scroll.
     */
    fun gridThumbnail(
        context: Context,
        url: String,
        widthPx: Int = GRID_THUMB_WIDTH_PX,
        heightPx: Int = GRID_THUMB_HEIGHT_PX
    ): ImageRequest {
        return ImageRequest.Builder(context)
            .data(url)
            .size(widthPx, heightPx)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .memoryCacheKey("thumb_${widthPx}x${heightPx}_$url")
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    /**
     * Compact square thumbnail for avatars, banner previews, store icons, and gallery strip thumbnails.
     */
    fun squareThumbnail(
        context: Context,
        url: String,
        sizePx: Int = AVATAR_THUMB_PX
    ): ImageRequest {
        return ImageRequest.Builder(context)
            .data(url)
            .size(sizePx, sizePx)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .memoryCacheKey("sq_${sizePx}_$url")
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    /**
     * High-clarity medium-resolution request for Product Detail hero carousels.
     */
    fun detailHero(
        context: Context,
        url: String
    ): ImageRequest {
        return ImageRequest.Builder(context)
            .data(url)
            .size(DETAIL_HERO_WIDTH_PX, DETAIL_HERO_HEIGHT_PX)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .crossfade(120)
            .memoryCacheKey("detail_${DETAIL_HERO_WIDTH_PX}x${DETAIL_HERO_HEIGHT_PX}_$url")
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    /**
     * Full-resolution original request for ProductPhotoGalleryViewer zoom & condition inspection.
     * Never degrades original uploaded image quality.
     */
    fun fullScreenOriginal(
        context: Context,
        url: String,
        retryNonce: Int = 0
    ): ImageRequest {
        return ImageRequest.Builder(context)
            .data(url)
            .size(Size.ORIGINAL)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .crossfade(180)
            .memoryCacheKey("orig_${url}_v$retryNonce")
            .memoryCachePolicy(if (retryNonce > 0) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
    }
}

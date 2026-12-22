package com.faire.seo

import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Duration
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.SEO)

// Fastly includes this header on every image response with metadata about the
// input and output image.  See https://www.fastly.com/documentation/reference/http/http-headers/Fastly-IO-Info/
private const val FASTLY_IO_INFO_HEADER = "fastly-io-info"

private const val HEAD_REQUEST_TIMEOUT_SECONDS = 2L

// Matches the "odim=<width>x<height>" segment inside the fastly-io-info header value.
// Example header: "ifsz=1068987 idim=1200x630 ifmt=jpeg ofsz=117691 odim=1200x630 ofmt=jpeg"
//   - idim = input (original) dimensions
//   - odim = output (after transforms) dimensions  <-- this is what we want
private val ODIM_PATTERN = Regex("""odim=(\d+)x(\d+)""")

data class OgImageDimensions(
    val width: Int,
    val height: Int,
)

/**
 * Resolves the actual rendered dimensions of an image hosted on Fastly CDN so that we can
 * populate `og:image:width` and `og:image:height` meta tags in Open Graph metadata.
 *
 * ## Why this is needed
 *
 * Without explicit dimension meta tags, social link preview engines (notably iMessage) must
 * fetch and decode the image just to learn its size.  If that secondary fetch is slow or
 * fails, the preview falls back to a page screenshot instead of displaying the intended
 * og:image.  Providing dimensions upfront lets the previewer skip that fetch.
 *
 * ## How it works
 *
 * 1. A lightweight HTTP **HEAD** request is sent to the image URL (no body is downloaded).
 * 2. Fastly's response includes a `fastly-io-info` header containing, among other things,
 *    the **output dimensions** (`odim=WxH`) — i.e. the size of the image *after* any
 *    server-side transforms (resize, crop, `fit=bounds`, etc.) have been applied.
 * 3. The `odim` value is parsed and returned as [OgImageDimensions].
 *
 * Results are cached in Redis (via [RedisOnlyCacheProvider]) so that resolved dimensions are
 * shared across all pods.  Successful lookups are cached for 24 hours; failures are cached
 * for 5 minutes so transient errors (network blips, Fastly 5xx) are retried quickly rather
 * than suppressing dimensions for the full day.
 *
 * ## Failure behaviour
 *
 * If the HEAD request fails, times out, or the header is absent (e.g. non-Fastly image),
 * [resolve] returns `null`.  Callers then simply omit width/height from the OG tags,
 * matching the previous behaviour.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
class OgImageDimensionResolver @Inject internal constructor(
    okHttpClientBuilder: OkHttpClient.Builder,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val httpClient: OkHttpClient = okHttpClientBuilder
        .connectTimeout(HEAD_REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(HEAD_REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val positiveCache = redisOnlyCacheProvider.getRedisLoadingCache<String, OgImageDimensions>(
        cacheName = "OgImageDimensionResolver.positiveCache",
        expireAfter = Duration.ofHours(24),
        valueTypeLiteral = typeLiteral(),
        loader = ::batchFetchDimensions,
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val negativeCache = redisOnlyCacheProvider.getRedisCache<String, Boolean>(
        cacheName = "OgImageDimensionResolver.negativeCache",
        expireMillis = Duration.ofMinutes(5).toMillis(),
        valueTypeLiteral = typeLiteral(),
        productArea = ProductArea.SEO,
    )

    /**
     * Returns the rendered dimensions for [imageUrl], or `null` if unavailable.
     *
     * Resolved dimensions are shared across pods via Redis.  Failed lookups are cached
     * separately with a shorter TTL so transient errors are retried quickly.
     */
    fun resolve(imageUrl: String?): OgImageDimensions? {
        imageUrl ?: return null
        return try {
            positiveCache.get(imageUrl)
        } catch (_: NegativeCacheHitException) {
            null
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to resolve OG image dimensions from cache",
                mapOf("url" to imageUrl),
            )
            null
        }
    }

    private fun batchFetchDimensions(imageUrls: Set<String>): Map<String, OgImageDimensions> {
        return buildMap {
            for (imageUrl in imageUrls) {
                if (!negativeCache.get(imageUrl).isEmpty()) throw NegativeCacheHitException()

                val dimensions = fetchDimensions(imageUrl)
                if (dimensions != null) {
                    put(imageUrl, dimensions)
                } else {
                    negativeCache.set(imageUrl, true)
                }
            }
        }
    }

    /**
     * Sends an HTTP HEAD request to [imageUrl] and extracts the output dimensions from the
     * Fastly `fastly-io-info` response header.
     */
    private fun fetchDimensions(imageUrl: String): OgImageDimensions? {
        return try {
            val request = Request.Builder()
                .url(imageUrl)
                .head()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    logger.warn(
                        "HEAD request failed for OG image",
                        mapOf("url" to imageUrl, "statusCode" to response.code),
                    )
                    return null
                }

                val fastlyInfo = response.header(FASTLY_IO_INFO_HEADER) ?: return null
                parseFastlyDimensions(fastlyInfo)
            }
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to resolve OG image dimensions",
                mapOf("url" to imageUrl),
            )
            null
        }
    }

    /**
     * Parses the `odim=WxH` segment from a `fastly-io-info` header value.
     *
     * Example input: `"ifsz=1068987 idim=1200x630 ifmt=jpeg ofsz=117691 odim=1200x630 ofmt=jpeg"`
     * Returns:        `OgImageDimensions(width=1200, height=630)`
     */
    private fun parseFastlyDimensions(fastlyInfo: String): OgImageDimensions? {
        val match = ODIM_PATTERN.find(fastlyInfo) ?: return null
        val width = match.groupValues[1].toIntOrNull() ?: return null
        val height = match.groupValues[2].toIntOrNull() ?: return null
        return OgImageDimensions(width = width, height = height)
    }
}

private class NegativeCacheHitException : RuntimeException(null, null, false, false)

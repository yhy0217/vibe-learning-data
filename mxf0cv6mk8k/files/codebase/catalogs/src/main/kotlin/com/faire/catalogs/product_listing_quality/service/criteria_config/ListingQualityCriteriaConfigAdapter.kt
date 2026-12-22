package com.faire.catalogs.product_listing_quality.service.criteria_config

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.InMemoryCacheProvider
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Adapter that reads the Listing Quality criteria config from S3.
 *
 * Config location: s3://<bucket>/lq_criteria_config.json
 * The structure is a map keyed by taxonomy_type_token for constant-time lookup.
 *
 * Used by the Listing Quality hackweek project for criteria benchmark scoring.
 */
@Singleton
internal class ListingQualityCriteriaConfigAdapter @Inject constructor(
    private val s3Client: S3Client,
    @ForListingQualityCriteriaConfig private val gson: Gson,
    private val env: Env,
    inMemoryCacheProvider: InMemoryCacheProvider,
) {
    private data class ConfigResult(val config: ListingQualityCriteriaConfig?)

    private val cache = inMemoryCacheProvider.getCache<Unit, ConfigResult>(
        cacheLoader = { ConfigResult(fetchFromS3()) },
        cacheName = "ListingQualityCriteriaConfig",
        recordMetrics = false,
        expireAfterWrite = Duration.ofMinutes(15),
        maxCacheSize = 1,
    )

    /**
     * Fetches and parses the full criteria config from S3.
     * Returns null if the file does not exist or parsing fails.
     * Cached with 15-minute TTL to avoid repeated S3 reads.
     */
    fun getConfig(): ListingQualityCriteriaConfig? {
        return cache.get(Unit).config
    }

    private fun fetchFromS3(): ListingQualityCriteriaConfig? {
        val bucketName = getBucketName()
        if (!s3Client.exists(bucketName, CONFIG_FILE_NAME)) {
            logger.debug { "Listing Quality criteria config not found at $bucketName/$CONFIG_FILE_NAME" }
            return null
        }

        return s3Client.readFile(bucketName, CONFIG_FILE_NAME) { inputStream ->
            try {
                inputStream.bufferedReader().use { reader ->
                    gson.fromJson(reader.readText(), ListingQualityCriteriaConfig::class.java)
                }
            } catch (e: Exception) {
                logger.error(e, "Failed to parse Listing Quality criteria config from S3")
                null
            }
        }
    }

    @VisibleForTesting
    fun clearCache() {
        cache.invalidateAll()
    }

    /**
     * Fetches the taxonomy block for the given taxonomy type token.
     * Returns null if the config or taxonomy is not found.
     */
    fun getTaxonomy(taxonomyTypeToken: Token<TAXONOMY_TYPE>): TaxonomyCriteria? {
        return getConfig()?.taxonomy?.get(taxonomyTypeToken.id)
    }

    @VisibleForTesting
    fun getBucketName(): String = S3Buckets.getAnalyticsEtlBucket(env)

    companion object {
        internal const val CONFIG_FILE_NAME = "lq_criteria_config.json"
    }
}

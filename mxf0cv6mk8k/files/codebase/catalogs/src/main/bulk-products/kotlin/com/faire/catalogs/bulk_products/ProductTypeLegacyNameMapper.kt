package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NAME_COLUMN_INDEX = 0
private const val LOCALE_COLUMN_INDEX = 1
private const val TOKEN_COLUMN_INDEX = 2

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * This class was created as a one-off hack to maintain backwards compatibility when the names of a lot of taxonomy
 * types were changed. It maps from the old name of the value to the correct taxonomy type token.
 */
@Singleton
internal class ProductTypeLegacyNameMapper @Inject constructor(
    private val env: Env,
    s3BucketFactory: S3Bucket.Factory,
) : RedisBackedDataProvider<Pair<LocaleKey, String>, Token<TAXONOMY_TYPE>>(
    bucket = s3BucketFactory.forExactNameInUsEast1(S3Buckets.getAnalyticsEtlBucket(env)),
    fileName = "bulk_taxonomy_rename_230316.tsv.gz",
    partsCount = 3,
    delimiter = "\t",
    productArea = ProductArea.TAXONOMY,
) {

    fun getTaxonomyTokenOrNull(userLocale: LocaleKey, value: String): Token<TAXONOMY_TYPE>? {
        if (env.isStagingOrPrerelease) {
            // These taxonomy type tokens are only valid in production
            return null
        }
        val key = Pair(userLocale, value)
        return this.get(listOf(key))[key]
    }

    override fun getKeyFromLine(parts: List<String>): Pair<LocaleKey, String> {
        return Pair(
            LocaleKey.parse(parts[LOCALE_COLUMN_INDEX]),
            parts[NAME_COLUMN_INDEX],
        )
    }

    /**
     * Lines look like:
     * Expositores de venta minorista,es_ES,tt_08fe87c77042
     * Présentoir commerce,fr_FR,tt_08fe87c77042
     * Einzelhändler-Display – Haus & Garten,de_DE,tt_08fe87c77042
     */
    override fun getValueFromAggregatedLines(linesWithSameKey: List<List<String>>): Token<TAXONOMY_TYPE> {
        val taxonomyTokens = linesWithSameKey.map { it[TOKEN_COLUMN_INDEX] }
        if (taxonomyTokens.size != 1) {
            logger.error("Multiple lines with the same key")
        }

        return taxonomyTokens.first().toToken()
    }
}

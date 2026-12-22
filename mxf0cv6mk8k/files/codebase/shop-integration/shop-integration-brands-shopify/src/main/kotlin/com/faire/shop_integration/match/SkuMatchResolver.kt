package com.faire.shop_integration.match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries.FaireBrandProductOptionSkuMatchInfo
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionSkuMatchInfo

/**
 * Pairs eligible Faire product options with eligible POS product options that share an
 * unambiguous SKU, for [SkuProductMatcher.findAllMatchedSkus].
 *
 * # Conservative SKU semantics
 *
 * A SKU is matched only when it appears exactly once on each side. If a brand has two Faire
 * options with SKU `"ABC"`, or two POS options with `"ABC"`, then `"ABC"` is excluded from
 * the result on both sides — the merchant's catalog is ambiguous, and silently picking one
 * would route the wrong product. Null and empty SKUs are skipped for the same reason.
 *
 * Lifecycle and deletion filtering (DRAFT/SOFT_DELETED products or options, deleted POS
 * options) happens upstream, in the queries that produce [posProductOptionsSkuMatchInfo] and
 * [faireProductOptionsSkuMatchInfo]; this resolver only decides the pairing among whatever
 * eligible options it is given.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal object SkuMatchResolver {
    fun resolve(
        posProductOptionsSkuMatchInfo: List<PosProductOptionSkuMatchInfo>,
        faireProductOptionsSkuMatchInfo: List<FaireBrandProductOptionSkuMatchInfo>,
    ): List<MatchedPair> {
        val partitionedPosProductOptions = partitionBySku(posProductOptionsSkuMatchInfo) { it.sku }
        val partitionedFaireProductOptions = partitionBySku(faireProductOptionsSkuMatchInfo) { it.sku }

        return findMatchedPairsForUniqueSkus(
            faireProductOptions = partitionedFaireProductOptions.uniqueBySku,
            posProductOptions = partitionedPosProductOptions.uniqueBySku,
        )
    }

    private fun <T> partitionBySku(
        optionsToPartition: List<T>,
        toSku: (T) -> String?,
    ): PartitionedBySku<T> {
        val noSku = mutableListOf<T>()
        val unique = mutableMapOf<String, T>()
        val duplicates = mutableMapOf<String, List<T>>()

        for ((sku, options) in optionsToPartition.groupBy(toSku)) {
            when {
                sku.isNullOrEmpty() -> noSku.addAll(options)
                options.size == 1 -> unique[sku] = options.single()
                options.size > 1 -> duplicates[sku] = options
                else -> throw IllegalStateException("impossible")
            }
        }

        return PartitionedBySku(noSku, unique, duplicates)
    }

    private fun findMatchedPairsForUniqueSkus(
        faireProductOptions: Map<String, FaireBrandProductOptionSkuMatchInfo>,
        posProductOptions: Map<String, PosProductOptionSkuMatchInfo>,
    ): List<MatchedPair> {
        val matchedPairs = mutableListOf<MatchedPair>()

        val matchedFaireOptions = faireProductOptions.filter { posProductOptions.containsKey(it.key) }
        for ((sku, option) in matchedFaireOptions) {
            val dbPosProductOption = posProductOptions.getValue(sku)
            matchedPairs.add(
                MatchedPair(
                    sku,
                    option.token,
                    dbPosProductOption.id,
                ),
            )
        }
        return matchedPairs
    }

    private data class PartitionedBySku<T>(
        val noSku: List<T>,
        val uniqueBySku: Map<String, T>,
        val duplicatesBySku: Map<String, List<T>>,
    )
}

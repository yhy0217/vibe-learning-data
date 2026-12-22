package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope
import com.faire.catalogs.products.search.indexer.calculators.toUpdateScopes
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh.UpdateScope as ProtoUpdateScope

/**
 * Request to update a specific product in the brand product search index.
 *
 * @param productToken The token of the product to update
 * @param calculatorScopes The set of calculator scopes that determine which fields should be updated
 * @param eventTimestampMillis The timestamp (in milliseconds since epoch) when the change that triggered
 *     this index update request was first identified/detected. This must be the moment the triggering
 *     change was detected, not when the refresh was queued or processed.
 *     [CatalogsBrandProductSearchElasticsearchLatencyEventMetric] uses it to measure latency from event
 *     detection to Elasticsearch operation completion.
 */
data class IndexUpdateRequest(
    val productToken: Token<PRODUCT>,
    val calculatorScopes: Set<CalculatorScope>,
    val eventTimestampMillis: Long = 0,
) {
    /**
     * Logical grouping of zero or more CalculatorScope that should be updated in the product elasticsearch index.
     * CalculatorScope scopes dictate exactly which fields are updated, but UpdateScope gives a nice wrapper for
     * logical update requests. Elasticsearch will only index new products when all CalculatorScopes are requested
     * at the same time - the FULL UpdateScope is useful in that scenario
     */
    enum class UpdateScope(
        vararg val calculatorScopes: CalculatorScope,
    ) {
        /**
         * Special scope for a full product upsert.
         * Only FULL updates can create new products in the Elasticsearch index.
         */
        FULL(
            CalculatorScope.CORE_DATA,
            CalculatorScope.PRODUCT_TAGS,
            CalculatorScope.INVENTORY_UNITS,
            CalculatorScope.INVENTORY_SIGNALS,
            CalculatorScope.LISTING_QUALITY_ISSUES,
            CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS,
            CalculatorScope.WEB_BRIDGE,
            CalculatorScope.BESTSELLER,
            CalculatorScope.PRODUCT_COLLECTIONS,
            CalculatorScope.DORMANT_STATUS,
            CalculatorScope.RELATIVE_POSITION,
            CalculatorScope.PUBLISH_READINESS,
        ),

        /**
         * Special scope for a no-field product update, can be used to remove a non-searchable product from the index.
         */
        IS_SEARCHABLE,

        // Partial updates, each of the following scopes will update some subset of fields on the product.
        // Together, these scopes should make a FULL update.
        CORE_DATA(CalculatorScope.CORE_DATA),
        PRODUCT_TAGS(CalculatorScope.PRODUCT_TAGS),
        INVENTORY_UNITS(CalculatorScope.INVENTORY_UNITS),
        INVENTORY_SIGNALS(CalculatorScope.INVENTORY_SIGNALS),
        LISTING_QUALITY_ISSUES(CalculatorScope.LISTING_QUALITY_ISSUES),
        LISTING_QUALITY_RECOMMENDATIONS(CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS),
        WEB_BRIDGE(CalculatorScope.WEB_BRIDGE),
        BESTSELLER(CalculatorScope.BESTSELLER),
        PRODUCT_COLLECTIONS(CalculatorScope.PRODUCT_COLLECTIONS),
        DORMANT_STATUS(CalculatorScope.DORMANT_STATUS),
        RELATIVE_POSITION(CalculatorScope.RELATIVE_POSITION),
        PUBLISH_READINESS(CalculatorScope.PUBLISH_READINESS),
        ;

        /**
         * The wire form of this scope. Every [UpdateScope] shares its name with a
         * [BrandProductSearchIndexRefresh.UpdateScope] value.
         */
        fun toProto(): ProtoUpdateScope = ProtoUpdateScope.valueOf(name)

        companion object {
            /**
             * Check if a given collection of calculator scopes covers a full product update.
             * A full update can be indexed in elasticsearch.
             * Non-full updates cannot be indexed, only updated in elasticsearch.
             */
            fun isFullScope(calculatorScopes: Collection<CalculatorScope>): Boolean {
                return calculatorScopes.toSet().containsAll(FULL.calculatorScopes.toSet())
            }

            /**
             * Decodes a [BrandProductSearchIndexRefresh.UpdateScope] to its domain [UpdateScope] by name.
             *
             * The unknown sentinel maps to [FULL]: a mixed-version worker may see a scope a newer publisher
             * added that this binary does not know, and a full re-index is the safe idempotent superset that
             * never under-indexes. Known values map by name (kept in lockstep by `IndexUpdateRequestTest`).
             */
            fun fromProto(proto: ProtoUpdateScope): UpdateScope =
                if (proto == ProtoUpdateScope.UPDATE_SCOPE_UNKNOWN) {
                    FULL
                } else {
                    entries.first { it.name == proto.name }
                }
        }
    }

    /**
     * The wire form of this request for durable post-transaction work.
     *
     * A payload carries a single [UpdateScope], so the request must resolve to exactly one via
     * [toUpdateScopes]; a multi-scope request (which the durable path never publishes) is a programmer
     * error and fails here rather than silently dropping scopes.
     */
    fun toBrandProductSearchIndexRefresh(): BrandProductSearchIndexRefresh =
        BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = eventTimestampMillis,
            updateScope = calculatorScopes.toUpdateScopes().single().toProto(),
        )

    companion object {
        /**
         * Decodes a durable [BrandProductSearchIndexRefresh] into a request.
         *
         * A missing scope is treated like the unknown sentinel and maps to [UpdateScope.FULL] (see
         * [UpdateScope.fromProto]); a missing product token is a malformed payload and fails.
         */
        fun fromBrandProductSearchIndexRefresh(refresh: BrandProductSearchIndexRefresh): IndexUpdateRequest =
            of(
                requireNotNull(refresh.productToken) { "productToken is required" }.toToken(),
                refresh.eventTimestampMillis ?: 0,
                refresh.updateScope?.let { UpdateScope.fromProto(it) } ?: UpdateScope.FULL,
            )

        fun of(
            productToken: Token<PRODUCT>,
            eventTimestampMillis: Long,
            vararg updateScopes: UpdateScope,
        ): IndexUpdateRequest {
            return IndexUpdateRequest(
                productToken = productToken,
                calculatorScopes = updateScopes.asSequence().flatMap { it.calculatorScopes.asIterable() }.toSet(),
                eventTimestampMillis = eventTimestampMillis,
            )
        }

        fun getCalculatorScopesByProduct(
            requests: Collection<IndexUpdateRequest>,
        ): Map<Token<PRODUCT>, Set<CalculatorScope>> {
            val scopesByProduct = mutableMapOf<Token<PRODUCT>, MutableSet<CalculatorScope>>()
            for (request in requests) {
                scopesByProduct.getOrPut(request.productToken) { mutableSetOf() }.addAll(request.calculatorScopes)
            }
            return scopesByProduct
        }
    }
}

package com.faire.catalogs.products.search.indexer.service

import com.faire.badges.BadgeDataProviderV2
import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagRelationQueries
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.arrangement.queries.ProductRelativePositionQueries
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.product_based_collections.queries.ProductBasedCollectionItemQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityMetricsQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.persistence.queries.WebBridgeImportJobItemQueries
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.Product.LifecycleState.DRAFT
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A single enrichment applied to an [IndexedProduct] for a field that is neither on the `Product` wire
 * proto nor in [SearchIndexSupplementalData], and so cannot be produced by [IndexedProductBuilder].
 *
 * Each implementation owns its own data access and transaction stance: DB-backed ones open their own
 * short read session, non-DB ones (e.g. DynamoDB) read without a transaction. [IndexedProductAugmenterCollection]
 * runs every implementation without wrapping them in a shared transaction, so each must be callable
 * outside one. Keeping every augmenter in this file makes the full set of product augmentations
 * readable at a glance; keep each body short and push any non-trivial logic into a named helper.
 *
 * [augment] takes the whole batch of products for a refresh so each implementation issues a single
 * batched read (one DynamoDB `BatchGetItem`, one DB query) instead of one read per product.
 */
internal interface IndexedProductAugmenter {
    fun augment(products: List<IndexedProduct>): List<IndexedProduct>
}

/**
 * Overwrites each option's fulfillment strategy from the DB. Strategy rows are written only by the
 * update RPC / backfill, so an option without a row keeps the [ProductOptionFulfillmentStrategyQueries]
 * default of `FULFILLED_BY_BRAND`.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class FulfillmentStrategyAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        val optionTokens = products.flatMap { product -> product.options.map { it.token.toToken<PRODUCT_OPTION>() } }
        if (optionTokens.isEmpty()) return products

        val strategyByOptionToken = transactor.callPrimaryReadOnly { session ->
            ProductOptionFulfillmentStrategyQueries.findStrategyByOptionTokens(session = session, tokens = optionTokens)
        }
        return products.map { product ->
            product.copy(
                options = product.options.map { option ->
                    option.copy(
                        fulfillmentStrategy = strategyByOptionToken.getValue(option.token.toToken<PRODUCT_OPTION>()).name,
                    )
                },
            )
        }
    }
}

/**
 * Sets [IndexedProduct.isBrandBestseller] from the DS-driven badges in DynamoDB. Read without a
 * transaction, since DynamoDB requests are disallowed inside one.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BestsellerBadgeAugmenter @Inject constructor(
    private val badgeDataProvider: BadgeDataProviderV2,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val badgesByProductToken = badgeDataProvider.get(products.map { it.token.toToken<PRODUCT>() })
        return products.map { product ->
            val badges = badgesByProductToken.getOrElse(product.token.toToken<PRODUCT>()) { listOf() }
            product.copy(isBrandBestseller = badges.any { it == BadgeType.BRAND_BESTSELLER })
        }
    }
}

/**
 * Overwrites [IndexedProduct.brandProductTags] with the product's brand-product-tag tokens, leaving a
 * product with no tags at the empty default.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductTagsAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val tagTokensByProduct = transactor.callPrimaryReadOnly { session ->
            CatalogsBrandProductTagRelationQueries.findAllBrandProductTagTokensByProductTokens(
                session = session,
                productTokens = products.map { it.token.toToken<PRODUCT>() },
            )
        }
        return products.map { product ->
            product.copy(
                brandProductTags = tagTokensByProduct[product.token.toToken<PRODUCT>()].orEmpty().map { it.id },
            )
        }
    }
}

/**
 * Overwrites the per-product inventory signals [IndexedProduct.inventoryStatus] and
 * [IndexedProduct.isSellingFast]. A product with no signal row keeps the null / `false` defaults, and
 * an `UNKNOWN` status is treated as no status.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class InventorySignalsAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val signalByProduct = transactor.callPrimaryReadOnly { session ->
            ProductInventorySignalsQueries
                .findByTokens(session, products.map { it.token.toToken<PRODUCT>() })
                .associate { signal ->
                    signal.token to Pair(
                        signal.inventoryStatus.takeUnless { it == ProductInventoryStatus.UNKNOWN },
                        signal.isSellingFast,
                    )
                }
        }
        return products.map { product ->
            val signal = signalByProduct[product.token.toToken<PRODUCT>()]
            product.copy(
                inventoryStatus = signal?.first,
                isSellingFast = signal?.second ?: false,
            )
        }
    }
}

/**
 * Overwrites [IndexedProduct.listingQualityIssues] with the product's active listing-quality issue
 * types, leaving a product with no metrics row at the empty default.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class ListingQualityIssuesAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val issuesByProduct = transactor.callPrimaryReadOnly { session ->
            ProductListingQualityMetricsQueries
                .findAllByProductTokens(session, products.map { it.token.toToken<PRODUCT>() })
                .mapValues { (_, metrics) ->
                    metrics.allIssues.filter { it.active }.map { it.productListingQualityIssueType }
                }
        }
        return products.map { product ->
            product.copy(listingQualityIssues = issuesByProduct[product.token.toToken<PRODUCT>()].orEmpty())
        }
    }
}

/**
 * Overwrites [IndexedProduct.listingQualityRecommendations] with the product's applied listing-quality
 * recommendation types, leaving a product with none at the empty default.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class ListingQualityRecommendationsAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val recommendationTypesByProduct = transactor.callPrimaryReadOnly { session ->
            ProductListingQualityRecommendationQueries.findAllRecommendationTypesByProductTokens(
                session = session,
                productTokens = products.map { it.token.toToken<PRODUCT>() },
                recommendationState = ProductListingQualityRecommendationState.APPLIED,
            )
        }
        return products.map { product ->
            product.copy(
                listingQualityRecommendations =
                recommendationTypesByProduct[product.token.toToken<PRODUCT>()].orEmpty(),
            )
        }
    }
}

/**
 * Overwrites [IndexedProduct.webBridgeImportJobToken] with the latest web-bridge import-job token for
 * the product, leaving it null when the product came from no web-bridge import.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val importJobTokenByProduct = transactor.callPrimaryReadOnly { session ->
            WebBridgeImportJobItemQueries.findImportJobTokenByProductTokens(
                session = session,
                productTokens = products.map { it.token.toToken<PRODUCT>() },
            )
        }
        return products.map { product ->
            product.copy(
                webBridgeImportJobToken = importJobTokenByProduct[product.token.toToken<PRODUCT>()]?.id,
            )
        }
    }
}

/**
 * Overwrites [IndexedProduct.productBasedCollectionTokens] with the tokens of the product-based
 * collections the product belongs to, leaving a product in none at the empty default.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class ProductBasedCollectionsAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val collectionTokensByProduct = transactor.callPrimaryReadOnly { session ->
            ProductBasedCollectionItemQueries
                .findAllByProductTokens(session, products.map { it.token.toToken<PRODUCT>() })
                .mapValues { (_, items) -> items.map { it.productBasedCollectionToken.id } }
        }
        return products.map { product ->
            product.copy(
                productBasedCollectionTokens = collectionTokensByProduct[product.token.toToken<PRODUCT>()].orEmpty(),
            )
        }
    }
}

/**
 * Overwrites [IndexedProduct.isDormant] with the product's synced dormancy eligibility, leaving a
 * product with no dormant-status row at the `false` default.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DormantStatusAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val dormantEligibleProductTokens = transactor.callPrimaryReadOnly { session ->
            ProductDormantStatusQueries
                .findByTokens(session, products.map { it.token.toToken<PRODUCT>() })
                .filter { it.isDormantEligible }
                .mapToSet { it.token }
        }
        return products.map { product ->
            product.copy(isDormant = product.token.toToken<PRODUCT>() in dormantEligibleProductTokens)
        }
    }
}

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class RelativePositionAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        if (products.isEmpty()) return products

        val positionsByProductToken = transactor.callPrimaryReadOnly { session ->
            ProductRelativePositionQueries
                .findByProductTokens(session, products.map { it.token.toToken<PRODUCT>() })
                .associate { it.productToken to it.makerRelativePosition }
        }
        return products.map { product ->
            product.copy(makerRelativePosition = positionsByProductToken[product.token.toToken<PRODUCT>()])
        }
    }
}

/** Sets [IndexedProduct.isReadyToPublish] on drafts from their `product_publish_readiness` rows. */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class PublishReadinessAugmenter @Inject constructor(
    private val transactor: Transactor,
) : IndexedProductAugmenter {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        val draftTokens = products.filter { it.lifecycleState == DRAFT }.map { it.token.toToken<PRODUCT>() }
        val readinessByDraftToken = if (draftTokens.isEmpty()) {
            mapOf()
        } else {
            transactor.callPrimaryReadOnly { session ->
                ProductPublishReadinessQueries.findByTokens(session, draftTokens)
                    .associate { it.token to it.isReadyToPublish }
            }
        }
        return products.map { product ->
            product.copy(isReadyToPublish = readinessByDraftToken[product.token.toToken<PRODUCT>()])
        }
    }
}

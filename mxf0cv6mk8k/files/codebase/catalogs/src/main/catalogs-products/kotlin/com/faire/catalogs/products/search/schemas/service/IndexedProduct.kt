package com.faire.catalogs.products.search.schemas.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.indexer.calculators.service.BestsellerUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CollectionsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CoreIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.DormantStatusUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventoryQuantityUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityIssuesUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityRecommendationsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ProductTagsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.PublishReadinessUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.RelativePositionUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.search.elasticsearch.Indexable
import com.faire.search.elasticsearch.indexer.IndexingRequest
import com.faire.search.elasticsearch.indexer.IndexingRequestMetadata
import java.time.Instant
import kotlin.reflect.KCallable

/**
 * Represents a product that has been indexed for search.
 * It maps to a document in the Elasticsearch index.
 *
 * The product won't be indexed if:
 * - The product is deleted.
 * - The product is affected by delisted rules.
 * - The product is affected by any counterfeiting rules.
 *
 * @property token The token of the product.
 * @property lifecycleState The lifecycle state of the product.
 * @property state The state of the product.
 * @property brandToken The token of the brand that owns the product.
 * @property webBridgeImportJobToken The token of the web bridge import job that created this product, if any.
 * @property productCreatedAt The timestamp when the product was created.
 * @property productUpdatedAt The timestamp when the product was last updated.
 * @property expectedShipDate The expected ship date of the product.
 * @property name The name of the product.
 * @property taxonomyTypeToken The token of the taxonomy type of the product.
 * @property brandProductTags The brand product tags that are associated with the product.
 * @property totalOnHandQuantity Sum of on-hand units across all options
 *   (BEFORE subtracting committed units; `totalAvailableQuantity` is the
 *   net available figure). Calculated from option-level inventory.
 *   - If the product has inventory, this field is null or greater than 0
 *     (null represents fully untracked inventory).
 *   - If the product has no inventory, this field is 0.
 *   - If the product has oversold inventory, this field is less than 0.
 * @property inventoryStatus Per-product aggregate inventory state — `LOW_STOCK` when one or more
 *   options are running low, `OUT_OF_STOCK` when all options are out, `IN_STOCK` otherwise.
 *   `null` when no signal row exists yet for the product.
 * @property isSellingFast Whether any of this product's options is selling fast based on recent
 *   sales velocity. Defaults to `false` when no signal row exists for the product.
 * @property isDormant The product's precomputed dormancy *eligibility*, synced as-is from
 *   `DbCatalogProductDormantStatus.isDormantEligible`. This is NOT the composed user-facing dormant attribute:
 *   eligibility is only meaningful combined with out-of-stock-ness, and that composition happens at query time in
 *   `CatalogsElasticsearchBrandProductQueryBuilder`, never here. Never filter on this field alone. `false` when no
 *   dormant-status row exists, and absent on documents indexed before the field existed, so queries must exclude
 *   only `isDormant = true` rather than require `isDormant = false`.
 * @property isReadyToPublish For a draft, whether it would pass the publish validation in `ProductValidator` if it
 *   were published now. `null` for products that aren't drafts, for a draft whose readiness hasn't been computed,
 *   and on documents indexed before the field existed.
 * @property totalAvailableQuantity Sum of `availableUnits` across non-deleted options
 *   (on hand minus committed). `null` when all options have untracked inventory.
 * @property listingQualityIssues The listing quality issues that are associated with the product and are active.
 * @property backorderable Whether the product has a `backorderedUntilDate` set (sales paused, scheduled to resume).
 *   Distinct from the brand-controlled "continue selling when out of stock" toggle; see [allowSalesWhenOutOfStock].
 * @property preorderable Whether the product is preorderable, calculated from the options.
 * @property hasPreorderOption Whether any non-deleted option is a preorder option, whatever its lifecycle or sale
 *   state, unlike [preorderable], which only covers published, for-sale preorder options.
 * @property allowSalesWhenOutOfStock Whether the brand has enabled "continue selling when out of stock" for this
 *   product, i.e. orders may be accepted even at zero inventory. Independent of [backorderable] (which captures the
 *   `backorderedUntilDate` mechanism).
 * @property isBrandBestseller Whether the product is a brand bestseller.
 * @property perStyleMinOrderQuantityV2 The minimum order quantity per style (long-typed, replaces integer-typed field in ES).
 * @property hasActiveCustomizations Whether the product has active customizations.
 * @property productBasedCollectionTokens The tokens of product-based collections associated with this product.
 * @property options The options of the product.
 */
internal data class IndexedProduct(
    override val token: String,

    val lifecycleState: Product.LifecycleState,
    val state: Product.State,
    val brandToken: String,
    val webBridgeImportJobToken: String?,
    val productCreatedAt: Long,
    val productUpdatedAt: Long,
    val expectedShipDate: Long?,
    val name: String,
    val taxonomyTypeToken: String?,
    val brandProductTags: List<String>,
    val totalOnHandQuantity: Long?,
    val inventoryStatus: ProductInventoryStatus? = null,
    val isSellingFast: Boolean = false,
    val isDormant: Boolean = false,
    val isReadyToPublish: Boolean? = null,
    val totalAvailableQuantity: Long? = null,
    val listingQualityIssues: List<ProductListingQualityIssueType>,
    val listingQualityRecommendations: List<ProductListingQualityRecommendation.Type>,
    val backorderable: Boolean,
    val preorderable: Boolean,
    val hasPreorderOption: Boolean = false,
    val allowSalesWhenOutOfStock: Boolean = false,
    val isBrandBestseller: Boolean = false,
    val perStyleMinOrderQuantityV2: Long? = null,
    val hasActiveCustomizations: Boolean = false,
    val productBasedCollectionTokens: List<String>? = null,
    val makerRelativePosition: Long? = null,

    val options: List<IndexedProductOption>,
) : Indexable {
    /**
     * Creates an indexing request for this [IndexedProduct].
     */
    fun toIndexingRequest(
        indexingRequestedAt: Instant,
        pastFailures: List<String> = listOf(),
        targetClusterOverride: List<ElasticsearchClusterName> = listOf(),
    ): IndexingRequest {
        return IndexingRequest(
            indexable = this,
            metadata = IndexingRequestMetadata.create(
                indexingRequestedAt = indexingRequestedAt,
                pastFailures = pastFailures,
                targetClusterOverride = targetClusterOverride,
            ),
        )
    }

    companion object {
        private const val KEYWORD_SUFFIX = ".keyword"
        private const val WILDCARD_SUFFIX = ".wildcard"

        val PRODUCT_TOKEN = IndexedProduct::token.name
        val NAME = IndexedProduct::name.name
        val NAME_KEYWORD = IndexedProduct::name.keyworded()
        val NAME_WILDCARD = IndexedProduct::name.wildcarded()
        val PRODUCT_UPDATED_AT = IndexedProduct::productUpdatedAt.name
        val PRODUCT_CREATED_AT = IndexedProduct::productCreatedAt.name
        val LIFECYCLE_STATE = IndexedProduct::lifecycleState.name
        val STATE = IndexedProduct::state.name
        val EXPECTED_SHIP_DATE = IndexedProduct::expectedShipDate.name
        val INVENTORY_STATUS = IndexedProduct::inventoryStatus.name
        val IS_SELLING_FAST = IndexedProduct::isSellingFast.name
        val IS_DORMANT = IndexedProduct::isDormant.name
        val IS_READY_TO_PUBLISH = IndexedProduct::isReadyToPublish.name
        val TOTAL_AVAILABLE_QUANTITY = IndexedProduct::totalAvailableQuantity.name
        val BRAND_TOKEN = IndexedProduct::brandToken.name
        val WEB_BRIDGE_IMPORT_JOB_TOKEN = IndexedProduct::webBridgeImportJobToken.name
        val BRAND_PRODUCT_TAGS = IndexedProduct::brandProductTags.name
        val TAXONOMY_TYPE_TOKEN = IndexedProduct::taxonomyTypeToken.name
        val LISTING_QUALITY_ISSUES = IndexedProduct::listingQualityIssues.name
        val LISTING_QUALITY_RECOMMENDATIONS = IndexedProduct::listingQualityRecommendations.name
        val BACKORDERABLE = IndexedProduct::backorderable.name
        val PREORDERABLE = IndexedProduct::preorderable.name
        val HAS_PREORDER_OPTION = IndexedProduct::hasPreorderOption.name
        val ALLOW_SALES_WHEN_OUT_OF_STOCK = IndexedProduct::allowSalesWhenOutOfStock.name
        val IS_BRAND_BESTSELLER = IndexedProduct::isBrandBestseller.name
        val PER_STYLE_MIN_ORDER_QUANTITY = IndexedProduct::perStyleMinOrderQuantityV2.name
        val HAS_ACTIVE_CUSTOMIZATIONS = IndexedProduct::hasActiveCustomizations.name
        val PRODUCT_BASED_COLLECTION_TOKENS = IndexedProduct::productBasedCollectionTokens.name
        val MAKER_RELATIVE_POSITION = IndexedProduct::makerRelativePosition.name
        val OPTIONS = IndexedProduct::options.name

        // Product Option fields
        val OPTION_NAME = IndexedProductOption::name.name.optioned()
        val OPTION_NAME_KEYWORD = IndexedProductOption::name.keyworded().optioned()
        val OPTION_NAME_WILDCARD = IndexedProductOption::name.wildcarded().optioned()
        val OPTION_TOKEN = IndexedProductOption::token.name.optioned()
        val OPTION_SKU = IndexedProductOption::sku.name.optioned()
        val OPTION_SKU_KEYWORD = IndexedProductOption::sku.keyworded().optioned()
        val OPTION_SKU_WILDCARD = IndexedProductOption::sku.wildcarded().optioned()
        val OPTION_EXPECTED_SHIP_DATE = IndexedProductOption::expectedShipDate.name.optioned()
        val OPTION_EXPECTED_SHIP_WINDOW_DAYS = IndexedProductOption::expectedShipWindowDays.name.optioned()
        val OPTION_FULFILLMENT_STRATEGY = IndexedProductOption::fulfillmentStrategy.name.optioned()

        fun of(
            coreUpdate: CoreIndexableUpdateProduct,
            productTagsUpdate: ProductTagsUpdateProduct,
            inventoryQuantityUpdate: InventoryQuantityUpdateProduct,
            inventorySignalsUpdate: InventorySignalsUpdateProduct,
            listingQualityIssuesUpdate: ListingQualityIssuesUpdateProduct,
            listingQualityRecommendationsUpdate: ListingQualityRecommendationsUpdateProduct,
            webBridgeUpdate: WebBridgeIndexableUpdateProduct,
            bestsellerUpdate: BestsellerUpdateProduct,
            collectionsUpdate: CollectionsUpdateProduct,
            dormantStatusUpdate: DormantStatusUpdateProduct,
            relativePositionUpdate: RelativePositionUpdateProduct,
            publishReadinessUpdate: PublishReadinessUpdateProduct,
        ): IndexedProduct {
            check(
                setOf(coreUpdate.token, productTagsUpdate.token, inventoryQuantityUpdate.token).size == 1,
            ) { "All updates must be for one product" }
            return IndexedProduct(
                token = coreUpdate.token,
                lifecycleState = coreUpdate.lifecycleState,
                state = coreUpdate.state,
                brandToken = coreUpdate.brandToken,
                productCreatedAt = coreUpdate.productCreatedAt,
                productUpdatedAt = coreUpdate.productUpdatedAt,
                expectedShipDate = coreUpdate.expectedShipDate,
                name = coreUpdate.name,
                taxonomyTypeToken = coreUpdate.taxonomyTypeToken,
                brandProductTags = productTagsUpdate.brandProductTags,
                totalOnHandQuantity = inventoryQuantityUpdate.totalOnHandQuantity,
                totalAvailableQuantity = inventoryQuantityUpdate.totalAvailableQuantity,
                inventoryStatus = inventorySignalsUpdate.inventoryStatus,
                isSellingFast = inventorySignalsUpdate.isSellingFast,
                isDormant = dormantStatusUpdate.isDormant,
                isReadyToPublish = publishReadinessUpdate.isReadyToPublish,
                listingQualityIssues = listingQualityIssuesUpdate.listingQualityIssues,
                listingQualityRecommendations = listingQualityRecommendationsUpdate.listingQualityRecommendations,
                backorderable = coreUpdate.backorderable,
                preorderable = coreUpdate.preorderable,
                hasPreorderOption = coreUpdate.hasPreorderOption,
                allowSalesWhenOutOfStock = coreUpdate.allowSalesWhenOutOfStock,
                isBrandBestseller = bestsellerUpdate.isBrandBestseller,
                perStyleMinOrderQuantityV2 = coreUpdate.perStyleMinOrderQuantity,
                options = coreUpdate.options,
                webBridgeImportJobToken = webBridgeUpdate.webBridgeImportJobToken,
                hasActiveCustomizations = coreUpdate.hasActiveCustomizations,
                productBasedCollectionTokens = collectionsUpdate.productBasedCollectionTokens,
                makerRelativePosition = relativePositionUpdate.makerRelativePosition,
            )
        }

        private fun String.optioned(): String {
            return "$OPTIONS.$this"
        }

        private fun KCallable<*>.keyworded(): String {
            return "${this.name}$KEYWORD_SUFFIX"
        }

        private fun KCallable<*>.wildcarded(): String {
            return "${this.name}$WILDCARD_SUFFIX"
        }
    }
}

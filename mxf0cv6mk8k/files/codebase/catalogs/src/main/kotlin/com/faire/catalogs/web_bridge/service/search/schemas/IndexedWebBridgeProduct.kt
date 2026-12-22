package com.faire.catalogs.web_bridge.service.search.schemas

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.api.WebBridgeProductData
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.search.elasticsearch.Indexable
import com.faire.search.elasticsearch.indexer.IndexingRequest
import com.faire.search.elasticsearch.indexer.IndexingRequestMetadata
import java.time.Instant
import kotlin.reflect.KCallable

/**
 * Represents a web bridge pre-import product indexed for search.
 * It maps to a document in the Elasticsearch index and combines data from:
 * - Parser output (scraped product data from DynamoDB)
 * - Entity resolution output (match results against existing Faire products)
 *
 * @property token The page option token (unique identifier for this product option)
 * @property brandToken The token of the brand that owns this product
 * @property title The product title from the scraped data
 * @property description The product description from the scraped data
 * @property categories The product categories from the scraped data
 * @property imageUrls The product image URLs from the scraped data
 * @property priceAmountCents The price in cents
 * @property priceCurrency The currency code (e.g., "USD")
 * @property sku The SKU from the scraped data
 * @property inStock Whether the product is in stock
 * @property options The product option variants (name-value pairs)
 * @property url The original product URL
 * @property pageToken The page token (MD5 hash of the page URL)
 * @property canonicalCrawlToken The crawl token identifying the crawl run
 * @property bestSellerOrNewProduct Whether this is a best seller or new product
 * @property heroImageUrl The hero image URL
 * @property productOptionOrder The order of this option within the product
 * @property hasSameProduct Whether entity resolution found a same product
 * @property faireProductToken The matched Faire product token, if any
 * @property faireProductOptionToken The matched Faire product option token, if any
 * @property confidenceScore The confidence score from entity resolution
 * @property similarityScore The similarity score from entity resolution
 * @property edgeCaseTag Edge case tags from entity resolution
 * @property imageError Whether there was an image error during entity resolution
 * @property entityResolutionCreatedAt When the entity resolution was created (epoch millis)
 * @property indexedAt When this document was indexed (epoch millis)
 */
internal data class IndexedWebBridgeProduct(
    override val token: String,

    val brandToken: String,
    val title: String,
    val description: String?,
    val categories: List<String>,
    val imageUrls: List<String>,
    val priceAmountCents: Long?,
    val priceCurrency: String?,
    val sku: String?,
    val inStock: Boolean?,
    val options: List<IndexedWebBridgeProductOption>,
    val url: String,
    val pageToken: String,
    val canonicalCrawlToken: String?,
    val bestSellerOrNewProduct: Boolean?,
    val heroImageUrl: String?,
    val productOptionOrder: Int?,

    val rtlShouldBeVisible: Boolean?,
    val rtlRanking: Int?,
    val rtlIsInitialRtl: Boolean?,
    val rtlCrawlSequenceNumber: Int?,
    val rtlIsFinalized: Boolean?,
    val rtlFreezeAt: Long?,

    val isSkipped: Boolean,

    val hasSameProduct: Boolean?,
    val faireProductToken: String?,
    val faireProductOptionToken: String?,
    val confidenceScore: Double?,
    val similarityScore: Double?,
    val edgeCaseTag: List<String>?,
    val imageError: Boolean?,
    val entityResolutionCreatedAt: Long?,

    val relevancePriority: WebBridgeRelevancePriority? = null,
    val relevanceCluster: String? = null,
    val runToken: String? = null,
    val firstScrapedAt: Long? = null,

    val indexedAt: Long,
) : Indexable {

    /**
     * Creates an indexing request for this [IndexedWebBridgeProduct].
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

        val TOKEN = IndexedWebBridgeProduct::token.name
        val BRAND_TOKEN = IndexedWebBridgeProduct::brandToken.name
        val TITLE = IndexedWebBridgeProduct::title.name
        val TITLE_KEYWORD = IndexedWebBridgeProduct::title.keyworded()
        val TITLE_WILDCARD = IndexedWebBridgeProduct::title.wildcarded()
        val DESCRIPTION = IndexedWebBridgeProduct::description.name
        val CATEGORIES = IndexedWebBridgeProduct::categories.name
        val IMAGE_URLS = IndexedWebBridgeProduct::imageUrls.name
        val PRICE_AMOUNT_CENTS = IndexedWebBridgeProduct::priceAmountCents.name
        val PRICE_CURRENCY = IndexedWebBridgeProduct::priceCurrency.name
        val SKU = IndexedWebBridgeProduct::sku.name
        val SKU_KEYWORD = IndexedWebBridgeProduct::sku.keyworded()
        val SKU_WILDCARD = IndexedWebBridgeProduct::sku.wildcarded()
        val IN_STOCK = IndexedWebBridgeProduct::inStock.name
        val OPTIONS = IndexedWebBridgeProduct::options.name
        val URL = IndexedWebBridgeProduct::url.name
        val PAGE_TOKEN = IndexedWebBridgeProduct::pageToken.name
        val CANONICAL_CRAWL_TOKEN = IndexedWebBridgeProduct::canonicalCrawlToken.name
        val BEST_SELLER_OR_NEW_PRODUCT = IndexedWebBridgeProduct::bestSellerOrNewProduct.name
        val HERO_IMAGE_URL = IndexedWebBridgeProduct::heroImageUrl.name
        val PRODUCT_OPTION_ORDER = IndexedWebBridgeProduct::productOptionOrder.name

        val RTL_SHOULD_BE_VISIBLE = IndexedWebBridgeProduct::rtlShouldBeVisible.name
        val RTL_RANKING = IndexedWebBridgeProduct::rtlRanking.name
        val RTL_IS_INITIAL_RTL = IndexedWebBridgeProduct::rtlIsInitialRtl.name
        val RTL_CRAWL_SEQUENCE_NUMBER = IndexedWebBridgeProduct::rtlCrawlSequenceNumber.name
        val RTL_IS_FINALIZED = IndexedWebBridgeProduct::rtlIsFinalized.name
        val RTL_FREEZE_AT = IndexedWebBridgeProduct::rtlFreezeAt.name

        val IS_SKIPPED = IndexedWebBridgeProduct::isSkipped.name

        val HAS_SAME_PRODUCT = IndexedWebBridgeProduct::hasSameProduct.name
        val FAIRE_PRODUCT_TOKEN = IndexedWebBridgeProduct::faireProductToken.name
        val FAIRE_PRODUCT_OPTION_TOKEN = IndexedWebBridgeProduct::faireProductOptionToken.name
        val CONFIDENCE_SCORE = IndexedWebBridgeProduct::confidenceScore.name
        val SIMILARITY_SCORE = IndexedWebBridgeProduct::similarityScore.name
        val EDGE_CASE_TAG = IndexedWebBridgeProduct::edgeCaseTag.name
        val IMAGE_ERROR = IndexedWebBridgeProduct::imageError.name
        val ENTITY_RESOLUTION_CREATED_AT = IndexedWebBridgeProduct::entityResolutionCreatedAt.name

        val RELEVANCE_PRIORITY = IndexedWebBridgeProduct::relevancePriority.name
        val RELEVANCE_CLUSTER = IndexedWebBridgeProduct::relevanceCluster.name
        val RUN_TOKEN = IndexedWebBridgeProduct::runToken.name
        val FIRST_SCRAPED_AT = IndexedWebBridgeProduct::firstScrapedAt.name

        val INDEXED_AT = IndexedWebBridgeProduct::indexedAt.name

        // Option fields
        val OPTION_NAME = IndexedWebBridgeProductOption::name.name.optioned()
        val OPTION_VALUE = IndexedWebBridgeProductOption::value.name.optioned()

        /**
         * Creates an [IndexedWebBridgeProduct] from unified product data.
         * This is the preferred factory method that works with the abstracted data layer.
         */
        fun from(
            productData: WebBridgeProductData,
            indexedAt: Long,
            isSkipped: Boolean = false,
        ): IndexedWebBridgeProduct {
            return IndexedWebBridgeProduct(
                token = productData.pageOptionToken,
                brandToken = productData.brandToken.id,
                title = productData.title,
                description = productData.description,
                categories = productData.categories,
                imageUrls = productData.imageUrls,
                priceAmountCents = productData.price?.amountCents,
                priceCurrency = productData.price?.currency,
                sku = productData.sku,
                inStock = productData.inStock,
                options = productData.options.map { option ->
                    IndexedWebBridgeProductOption(
                        name = option.name,
                        value = option.value,
                    )
                },
                url = productData.url,
                pageToken = productData.pageToken,
                canonicalCrawlToken = productData.canonicalCrawlToken,
                bestSellerOrNewProduct = productData.bestSellerOrNewProduct,
                heroImageUrl = productData.heroImageUrl,
                productOptionOrder = productData.productOptionOrder,
                rtlShouldBeVisible = productData.rtlShouldBeVisible,
                rtlRanking = productData.rtlRanking,
                rtlIsInitialRtl = productData.rtlIsInitialRtl,
                rtlCrawlSequenceNumber = productData.rtlCrawlSequenceNumber,
                rtlIsFinalized = productData.rtlIsFinalized,
                rtlFreezeAt = productData.rtlFreezeAt?.seconds?.times(1000),
                isSkipped = isSkipped,
                hasSameProduct = productData.hasSameProduct,
                faireProductToken = productData.faireProductToken,
                faireProductOptionToken = productData.faireProductOptionToken,
                confidenceScore = productData.confidenceScore,
                similarityScore = productData.similarityScore,
                edgeCaseTag = productData.edgeCaseTag,
                imageError = productData.imageError,
                entityResolutionCreatedAt = productData.entityResolutionCreatedAt?.seconds?.times(1000),
                relevancePriority = productData.relevancePriority,
                relevanceCluster = productData.relevanceCluster,
                runToken = productData.runToken,
                firstScrapedAt = productData.firstScrapedAt?.seconds?.times(1000),
                indexedAt = indexedAt,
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

/**
 * Represents a product option (variant) in the indexed web bridge product.
 */
internal data class IndexedWebBridgeProductOption(
    val name: String,
    val value: String,
)

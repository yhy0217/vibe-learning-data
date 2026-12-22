package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.RetrievalAndRankingDebugInfoAligner
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.Image
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.ranking.models.GaussianNoiseShuffling
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.full.instanceParameter
import kotlin.reflect.full.memberFunctions

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

private val withClassNameFnCache = ConcurrentHashMap<KClass<*>, (RecommenderData, String) -> RecommenderData>()

private val CLASS_NAME_PARAM_NAMES = setOf("recommenderClassName", "layoutElementRecommenderClassName")

internal fun RecommenderData.applyRecommenderClassName(name: String): RecommenderData =
    withClassNameFnCache.computeIfAbsent(this::class) { it.buildWithClassNameFn() }(this, name)

private fun KClass<*>.buildWithClassNameFn(): (RecommenderData, String) -> RecommenderData {
    val fn = memberFunctions.firstOrNull { it.name == "copy" }
    val instanceParam = fn?.instanceParameter
    val classNameParam = fn?.parameters?.firstOrNull { it.name in CLASS_NAME_PARAM_NAMES }
    return if (fn != null && instanceParam != null && classNameParam != null) {
        { data, name ->
            fn.callBy(mapOf<KParameter, Any?>(instanceParam to data, classNameParam to name)) as RecommenderData
        }
    } else {
        logger.error { "withRecommenderClassName: no copy() or recommenderClassName param found on ${this.simpleName}" }
        val noOp: (RecommenderData, String) -> RecommenderData = { data, _ -> data }
        noOp
    }
}

interface RecommenderData {
    val identifier: String?
    val recommenderClassName: String?
    val onClickEventName: String?
    val type: ComponentType?
    val placement: LayoutElement.Placement?
        get() = null

    fun withRecommenderClassName(name: String): RecommenderData = applyRecommenderClassName(name)
}

interface WithTileRecoveryKeys<K> {
    val recoveryKeys: List<K>

    fun shuffleRecoveryKeys(
        shufflerParams: ConfigurableHomepageImprovedRelevanceShufflingSetting.Params?,
        context: LayoutCompilerContext,
    ): List<K> {
        val currentKeys = context.getEffectiveRecoveryKeys(this)
        return GaussianNoiseShuffling.shuffle(
            items = currentKeys,
            decayRate = shufflerParams?.decayRate,
            standardDeviation = shufflerParams?.standardDeviation,
        )
    }
}

interface WithProducts : WithTileRecoveryKeys<ProductForEnrichment>
interface WithBrands : WithTileRecoveryKeys<BrandForEnrichment>
interface WithFlashSaleTokens : WithTileRecoveryKeys<Token<FLASH_SALE>>
interface WithInsightTokens : WithTileRecoveryKeys<Token<RETAILER_BRAND_INSIGHT>>
interface WithCategoryKeys : WithTileRecoveryKeys<String>
interface WithImageFanKeys : WithTileRecoveryKeys<String>

interface RecommenderDataWithProducts : RecommenderData {
    val showVerticalImagery: Boolean?

    fun effectiveProducts(context: LayoutCompilerContext): List<ProductForEnrichment>

    fun retainProducts(context: LayoutCompilerContext, tokens: Set<Token<PRODUCT>>)

    fun recoverOrderedProductTiles(context: LayoutCompilerContext, batch: BatchContext): List<EnrichedProductTile>
}

interface RecommenderDataWithProductTiles : RecommenderDataWithProducts, WithProducts {
    override fun effectiveProducts(context: LayoutCompilerContext): List<ProductForEnrichment> =
        context.getEffectiveRecoveryKeys(this)

    override fun recoverOrderedProductTiles(
        context: LayoutCompilerContext,
        batch: BatchContext,
    ): List<EnrichedProductTile> {
        val products = context.getEffectiveRecoveryKeys(this)
        val tilesByProduct = batch.recoverProductTiles(products)
        return products.mapNotNull { tilesByProduct[it] }
    }

    override fun retainProducts(context: LayoutCompilerContext, tokens: Set<Token<PRODUCT>>) {
        context.setModifiedRecoveryKeys(this, context.getEffectiveRecoveryKeys(this).filter { it.token in tokens })
    }
}

interface RecommenderDataWithRetrievalAndRankingDebugInfo : RecommenderDataWithProductTiles {
    val retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct>

    override fun recoverOrderedProductTiles(
        context: LayoutCompilerContext,
        batch: BatchContext,
    ): List<EnrichedProductTile> {
        val products = context.getEffectiveRecoveryKeys(this)
        val tilesByProduct = batch.recoverProductTiles(products)
        return products.mapNotNull { product ->
            val enrichedTile = tilesByProduct[product] ?: return@mapNotNull null
            val debugInfo = product.impressionId?.let { retrievalAndRankingDebugInfoByImpressionId[it] }
                ?: return@mapNotNull enrichedTile
            enrichedTile.copy(
                productTile = enrichedTile.productTile.copy(
                    retrievalAndRankingDebugInfo = debugInfo.toProductTileData(),
                ),
            )
        }
    }

    companion object {
        fun indexByImpressionId(
            recoveryKeys: List<ProductForEnrichment>,
            retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        ): Map<String, RetrievalAndRankingDebugInfoPerProduct> {
            if (retrievalAndRankingDebugInfo == null) return mapOf()
            val indexByKey = RetrievalAndRankingDebugInfoAligner.indexByKey(
                recoveryKeys.mapNotNull { RetrievalAndRankingDebugInfoAligner.productKey(it.impressionId, it.token.id) },
            )
            return recoveryKeys.mapNotNull { recoveryKey ->
                val impressionId = recoveryKey.impressionId ?: return@mapNotNull null
                RetrievalAndRankingDebugInfoAligner.perProduct(
                    debugInfo = retrievalAndRankingDebugInfo,
                    indexByKey = indexByKey,
                    impressionId = impressionId,
                    productToken = null,
                )?.let { impressionId to it }
            }.toMap()
        }
    }
}

interface RecommenderDataWithBrandTiles : RecommenderData, WithBrands {
    @Deprecated(
        "Temporary bridge for the Browse brand grid, which still receives brand product images from the catnav " +
            "brands search response. Drop it once brand product images are fetched in the brand tile enrichment graph.",
    )
    val productImagesByBrandToken: Map<Token<BRAND>, List<Image>>
        get() = mapOf()

    fun effectiveBrandTokens(context: LayoutCompilerContext): List<Token<BRAND>> =
        context.getEffectiveRecoveryKeys(this).map { it.token }

    fun recoverBrandTiles(batch: BatchContext): Map<Token<BRAND>, EnrichedBrandTile> =
        batch.recoverBrandTiles(recoveryKeys.map { it.token })

    fun retainBrands(context: LayoutCompilerContext, tokens: Set<Token<BRAND>>) {
        context.setModifiedRecoveryKeys(this, context.getEffectiveRecoveryKeys(this).filter { it.token in tokens })
    }
}

interface RecommenderDataWithFlashSaleTiles : RecommenderData, WithFlashSaleTokens {
    fun recoverFlashSaleTiles(batch: BatchContext): Map<Token<FLASH_SALE>, FlashSaleTile> =
        batch.recoverFlashSaleTiles(recoveryKeys)
}

interface RecommenderDataWithInsightTiles : RecommenderData, WithInsightTokens {
    fun recoverInsightTiles(batch: BatchContext): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile> =
        batch.recoverInsightTiles(recoveryKeys)
}

interface RecommenderDataWithCategoryTiles : RecommenderData, WithCategoryKeys {
    val textColor: String?

    fun recoverCategoryTiles(batch: BatchContext): Map<String, CategoryTile> =
        batch.recoverCategoryTiles(recoveryKeys)
}

interface RecommenderDataWithImageFanTiles : RecommenderData, WithImageFanKeys {
    val categoryPageIdentifier: String?
    fun recoverImageFanTiles(batch: BatchContext): Map<String, LayoutElementImageFanTile> =
        batch.recoverImageFanTiles(recoveryKeys)
}

interface RecommenderDataWithPlatform : RecommenderData {
    val platform: ComponentPlatform?
}

interface RecommenderDataWithPriority : RecommenderData {
    val priority: Long?
}

interface RecommenderDataWithSecondaryIdentifier : RecommenderData {
    val secondaryIdentifier: String?
}

interface RecommenderDataWithCTALink : RecommenderData {
    val ctaLink: String?
}

/**
 * Fixed `DATA` type parameter for [ComponentProducerRecommender], which seals [generate] to
 * `null` and never actually uses this seed — it declares its own `@Produces` method and calls
 * [ComponentProducerRecommender.produced] instead of going through
 * [ComponentRecommender.generate]/[ComponentRecommender.update]. Only [recommenderClassName] is
 * meaningful — the other [RecommenderData] fields are unused but exist to satisfy the interface.
 */
data class RecommenderSeed(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    override val placement: LayoutElement.Placement? = null,
) : RecommenderData

fun <T : RecommenderData> T.getRecommenderByContext(
    context: LayoutCompilerContext,
): ComponentRecommender<T, T>? {
    // TODO(alirezatag): remove unsafe cast
    @Suppress("UNCHECKED_CAST")
    return context.recommenderByClassName[this.recommenderClassName] as? ComponentRecommender<T, T>
}

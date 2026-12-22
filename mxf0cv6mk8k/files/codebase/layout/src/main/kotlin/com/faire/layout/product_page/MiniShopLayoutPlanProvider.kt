package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.ActionScopedCacheProvider
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MIN_PRODUCTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.floor

private const val FRACTION_DUPLICATION_PERMITTED = 0.25

internal interface MiniShopRecommenderData : RecommenderData {
    val buyModeTreatment: BuyModePdpTreatment
}

internal interface MiniShopJourneyData : MiniShopRecommenderData, RecommenderDataWithProductTiles

internal data class MiniShopLayoutPlan(
    private val products: Map<MiniShopSlot, List<Token<PRODUCT>>>,
    val hasGrid: Boolean,
    val showBrandHeader: Boolean,
) {
    fun productsFor(slot: MiniShopSlot): List<Token<PRODUCT>>? = products[slot]

    fun retainedRecoveryKeys(
        slot: MiniShopSlot,
        context: LayoutCompilerContext,
        ownData: RecommenderDataWithProductTiles,
    ): List<ProductForEnrichment>? {
        val tokens = productsFor(slot)?.toSet() ?: return null
        return context.getEffectiveRecoveryKeys(ownData).filter { it.token in tokens }
    }
}

/**
 * Coordinates PDP mini-shop slots once per action so all six mini-shop recommenders
 * observe the same decisions for product allocation, grid presence, and brand header visibility.
 *
 * Routes known Buy Mode treatments to [MiniShopProductAllocator] and falls back to the control
 * strategy otherwise. In control, products already shown in Continue Your Search are allowed back
 * into the carousel or grid only up to 25% of their non-overlapping products, a same-brand
 * carousel left below its minimum is dropped, and when
 * `PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629` is enabled the same-brand carousel is
 * dropped if deduplication would leave the grid below its target.
 */
@Singleton
internal class MiniShopLayoutPlanProvider @Inject constructor(
    private val settings: Settings,
    private val gridTarget: MiniShopGridTarget,
    actionScopedCacheProvider: ActionScopedCacheProvider,
) {
    private data class Key(val context: LayoutCompilerContext, val data: List<RecommenderData>)

    private data class ExtractedSlots(
        val sections: Map<MiniShopSlot, List<Token<PRODUCT>>>,
        val sameBrandCarouselSlot: MiniShopSlot?,
        val isBestsellersCarousel: Boolean,
    )

    private val plans: LoadingCacheClient<Key, MiniShopLayoutPlan> =
        actionScopedCacheProvider.getLoadingCache("MiniShopLayoutPlanProvider.plans") { keys ->
            keys.associateWith { plan(it) }
        }

    fun get(context: LayoutCompilerContext, data: List<RecommenderData>): MiniShopLayoutPlan {
        return plans.get(Key(context, data))
    }

    private fun plan(key: Key): MiniShopLayoutPlan {
        val extracted = extractSlots(key.context, key.data)
        val isBuyModeTreatment = key.data
            .filterIsInstance<MiniShopRecommenderData>()
            .any { BuyModePdpExperimentPolicy.treatmentJourney(it.buyModeTreatment) != null }
        return if (isBuyModeTreatment) {
            planBuyMode(key.context, extracted.sections)
        } else {
            planControl(key.context, extracted)
        }
    }

    private fun planBuyMode(
        context: LayoutCompilerContext,
        sections: Map<MiniShopSlot, List<Token<PRODUCT>>>,
    ): MiniShopLayoutPlan {
        val result = MiniShopProductAllocator.allocate(
            sections = sections,
            gridTarget = gridTarget.size(context),
        )
        for ((slot, reason) in result.dropped) {
            MiniShopAllocatorDroppedMetric.increment(
                MiniShopAllocatorDroppedMetric.Labels.SLOT withValue slot,
                MiniShopAllocatorDroppedMetric.Labels.REASON withValue reason,
            )
        }
        val gridProducts = result.products[MiniShopSlot.GRID].orEmpty()
        val hasGrid = gridProducts.isNotEmpty()
        val showsCys = MiniShopSlot.CONTINUE_YOUR_SEARCH in sections
        val products = buildMap {
            putAll(result.products)
            if (!hasGrid) remove(MiniShopSlot.GRID)
        }
        return MiniShopLayoutPlan(
            products = products,
            hasGrid = hasGrid,
            showBrandHeader = hasGrid || !showsCys,
        )
    }

    private fun planControl(
        context: LayoutCompilerContext,
        extracted: ExtractedSlots,
    ): MiniShopLayoutPlan {
        val sections = extracted.sections
        val cysTokens = sections[MiniShopSlot.CONTINUE_YOUR_SEARCH]?.toSet().orEmpty()
        val showsCys = cysTokens.isNotEmpty()
        val gridTokens = deduplicateProductTokens(
            referenceSet = cysTokens,
            productTokens = sections[MiniShopSlot.GRID]?.toSet().orEmpty(),
        )
        val sameBrandCarouselSlot = extracted.sameBrandCarouselSlot
        val sameBrandCarouselTokens = sameBrandCarouselSlot?.let { sections[it]?.toSet() }.orEmpty()
        val carouselTokens = deduplicateProductTokens(
            referenceSet = cysTokens,
            productTokens = sameBrandCarouselTokens,
        )
        val sameBrandCarouselTokensToDrop = sameBrandCarouselTokens - carouselTokens
        val carouselBelowMinimum = sameBrandCarouselSlot != null &&
            sameBrandCarouselTokensToDrop.isNotEmpty() &&
            carouselTokens.size < sameBrandCarouselMinProducts(context, extracted.isBestsellersCarousel)

        val dropSameBrandCarousel: Boolean
        val finalGridTokens: List<Token<PRODUCT>>
        if (gridTokens.isEmpty()) {
            dropSameBrandCarousel = carouselBelowMinimum
            finalGridTokens = listOf()
        } else {
            val target = gridTarget.size(context)
            val deduplicatedTokens = deduplicateProductTokens(
                referenceSet = if (carouselBelowMinimum) setOf() else carouselTokens,
                productTokens = gridTokens,
            ).take(target)
            if (!prioritizeMoreFromBrandGrid(context)) {
                dropSameBrandCarousel = carouselBelowMinimum
                finalGridTokens = deduplicatedTokens
            } else {
                val fullTokens = gridTokens.take(target)
                dropSameBrandCarousel = carouselBelowMinimum ||
                    (deduplicatedTokens.size < target && fullTokens.size > deduplicatedTokens.size)
                finalGridTokens = if (dropSameBrandCarousel) fullTokens else deduplicatedTokens
            }
        }

        val products = buildMap<MiniShopSlot, List<Token<PRODUCT>>> {
            sections[MiniShopSlot.CONTINUE_YOUR_SEARCH]?.let { put(MiniShopSlot.CONTINUE_YOUR_SEARCH, it) }
            if (sameBrandCarouselSlot != null && !dropSameBrandCarousel) {
                put(sameBrandCarouselSlot, carouselTokens.toList())
            }
            if (finalGridTokens.isNotEmpty()) {
                put(MiniShopSlot.GRID, finalGridTokens)
            }
        }
        val hasGrid = finalGridTokens.isNotEmpty()
        return MiniShopLayoutPlan(
            products = products,
            hasGrid = hasGrid,
            showBrandHeader = hasGrid || !showsCys,
        )
    }

    private fun extractSlots(
        context: LayoutCompilerContext,
        dataList: List<RecommenderData>,
    ): ExtractedSlots {
        val sections = mutableMapOf<MiniShopSlot, List<Token<PRODUCT>>>()
        var sameBrandCarouselSlot: MiniShopSlot? = null
        var isBestsellersCarousel = false

        for (data in dataList) {
            val (slot, products) = slotProducts(data, context) ?: continue
            sections[slot] = products.map { it.token }
            if (sameBrandCarouselSlot == null &&
                (slot == MiniShopSlot.COLLECTION || data is BrandBestsellersUpdatedData)
            ) {
                sameBrandCarouselSlot = slot
                isBestsellersCarousel = data is BrandBestsellersUpdatedData
            }
        }

        return ExtractedSlots(
            sections = sections,
            sameBrandCarouselSlot = sameBrandCarouselSlot,
            isBestsellersCarousel = isBestsellersCarousel,
        )
    }

    private fun slotProducts(
        data: RecommenderData,
        context: LayoutCompilerContext,
    ): Pair<MiniShopSlot, List<ProductForEnrichment>>? {
        return when (data) {
            is ProductPageContinueYourBrandPageSearchSduiData -> {
                if (data.isHiddenForExperiment) return null

                val displayedProducts = data.displayedProducts(context)
                if (displayedProducts.isEmpty()) return null

                MiniShopSlot.CONTINUE_YOUR_SEARCH to displayedProducts
            }
            is MiniShopJourneyData -> MiniShopSlot.JOURNEY to data.effectiveProducts(context)
            is ProductPageMiniShopCollectionCarouselSduiData -> MiniShopSlot.COLLECTION to data.effectiveProducts(context)
            is ProductPageMiniShopMoreFromBrandSduiData -> MiniShopSlot.GRID to data.effectiveProducts(context)
            else -> null
        }
    }

    private fun sameBrandCarouselMinProducts(
        context: LayoutCompilerContext,
        isBestsellersCarousel: Boolean,
    ): Int {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        return if (isBestsellersCarousel && retailerSessionData != null) {
            MiniShopBestsellersMinProductsResolver.resolve(settings, retailerSessionData)
        } else {
            MINI_SHOP_CAROUSEL_MIN_PRODUCTS
        }
    }

    private fun prioritizeMoreFromBrandGrid(context: LayoutCompilerContext): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return false
        return settings.get(retailerSessionData, PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
    }

    private fun deduplicateProductTokens(
        referenceSet: Set<Token<PRODUCT>>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()

        val (repeatProductTokens, nonRepeatProductTokens) = productTokens.partition { it in referenceSet }
        val acceptableRepeats = floor(nonRepeatProductTokens.size.toDouble() * FRACTION_DUPLICATION_PERMITTED).toInt()

        return nonRepeatProductTokens.toSet() + repeatProductTokens.take(acceptableRepeats)
    }
}

package com.faire.brand.promos

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.associateFilterNotNullValues
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.softValidateOneCatalogPromotionPerProgram
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbBrandPromoCollectionTable
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.localization.LocaleAgnosticCacheKey
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import com.faire.yawn.query.YawnRestrictions.ge
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Layout's version of backend's RealBrandPromoCollectionService
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutBrandPromoCollectionService @Inject constructor(
    private val brandPromoCollectionFilter: BrandPromoCollectionFilter,
    private val brandRestrictionRulesDataLoader: BrandRestrictionRules.DataLoader,
    private val brandRestrictions: BrandRestrictions,
    private val clock: Clock,
    private val filteringServiceDataLoader: BrandPromoCollectionFilteringService.DataLoader,
    private val layoutBrandPromoCollectionFilter: LayoutBrandPromoCollectionFilter,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val promotionalEventCatalogBrandPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val wireCache: WireCache,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    caffeineProvider: CaffeineProvider,
) {
    private data class CacheKey(
        val brandToken: Token<BRAND>,
    ) : LocaleAgnosticCacheKey

    private val catalogPromoCollectionsCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(15),
        cacheName = "SearchCatalogPromoCollectionsCache",
        keyTypeLiteral = typeLiteral<CacheKey>(),
        valueTypeLiteral = typeLiteral<List<BrandPromoCollection>>(),
        batchLoadFunction = {
            batchLoadBrandPromoCollections(it)
        },
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_PROMOS,
    )

    private fun batchLoadBrandPromoCollections(
        cacheKeys: Set<CacheKey>,
    ): Map<CacheKey, List<BrandPromoCollection>> {
        val promoPrograms = brandPromoCollectionFilter.getEnabledCatalogPromotionPrograms()
        val brandPromoCollections = transactor.callReplicaReadOnly { session ->
            val dbBrandPromoCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollection ->
                addIn(brandPromoCollection.brandToken, cacheKeys.map { it.brandToken })
                addEq(brandPromoCollection.state, ACTIVE)
                addEq(brandPromoCollection.type, TIERED)
                addIn(brandPromoCollection.program, promoPrograms)
                addOr(
                    isNull(brandPromoCollection.endAt),
                    ge(brandPromoCollection.endAt, clock.currentDateTime()),
                )
            }.list()
            wireAdapter.toWire(dbBrandPromoCollections)
                .groupBy { it.brandToken }
        }
        return cacheKeys.associateFilterNotNullValues { it to brandPromoCollections[it.brandToken.id] }
    }

    private fun getCatalogPromoCollections(
        retailerToken: Token<RETAILER>?,
        promoCollections: List<BrandPromoCollection>,
    ): Map<Token<BRAND>, List<BrandPromoCollection>> {
        val retailer = retailerToken?.let { wireCache.getRetailer(it) }
        val filteredPromoCollections = if (retailer != null) {
            val promoRetailer = LayoutBrandPromoCollectionFilter.PromoRetailer.fromLayoutRetailer(retailer)
            layoutBrandPromoCollectionFilter.filter(promoRetailer, promoCollections)
        } else {
            promoCollections
        }

        return filteredPromoCollections.groupBy { it.brandToken!!.toToken<BRAND>() }
            .softValidateOneCatalogPromotionPerProgram()
    }

    fun getCatalogPromoCollectionsFromCache(retailerToken: Token<RETAILER>?, brandTokens: Collection<Token<BRAND>>):
        Map<Token<BRAND>, List<BrandPromoCollection>> {
        val brandPromoCollections = catalogPromoCollectionsCache
            .getAll(brandTokens.map { CacheKey(it) })
            .values
            .flatten()
        return getCatalogPromoCollections(
            retailerToken,
            brandPromoCollections,
        )
    }

    /**
     * Keyed on [retailerToken] rather than the monolith's `Retailer` proto. The eligibility filtering needs more
     * than the token — brand restrictions read the retailer's addresses, channel flags and last order date — but
     * every one of those fields is available from the replicated `LayoutRetailer`, which
     * [BrandRestrictionRules.DataLoader.getRetailer] already assembles. Taking the proto instead would make this
     * unsatisfiable from Layout's producer graph, whose `RetailerProducer` emits `LayoutRetailer`.
     *
     * Deliberately does not filter on insider pre-show day or European early access: this feeds the
     * before-the-event surface that highlights upcoming promotions, matching the monolith's behavior.
     */
    fun getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(
        retailerToken: Token<RETAILER>?,
    ): Map<Token<BRAND>, BrandPromoCollection> {
        val promotionalEventType = nextOrActivePromotionalEventFetcher.getNextOrActive(
            identifier = retailerToken?.let { RetailerOrBrandOrSessionIdentifier.FromRetailer(it) },
        ).promotionalEvent?.type ?: return mapOf()

        val brandsWithPromoCollections =
            promotionalEventCatalogBrandPromoCollectionCache.getAll(promotionalEventType) ?: mapOf()

        if (retailerToken == null || brandsWithPromoCollections.isEmpty()) return brandsWithPromoCollections

        return getEligiblePromoCollectionsFromPermittedBrands(brandsWithPromoCollections, retailerToken)
    }

    private fun getEligiblePromoCollectionsFromPermittedBrands(
        brandPromoCollectionsPerBrand: Map<Token<BRAND>, BrandPromoCollection>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, BrandPromoCollection> {
        val brandRestrictionsRetailer = brandRestrictionRulesDataLoader.getRetailer(retailerToken)
        val brandsByToken = brandRestrictionRulesDataLoader.getBrands(brandPromoCollectionsPerBrand.keys)

        val permittedBrandPromoCollections = brandPromoCollectionsPerBrand.filterNot { (brandToken, _) ->
            // The monolith reads this map with getValue, which is safe there because its brands cache covers every
            // brand. Layout's is scoped to active brands, so an absent entry is a real outcome and means the brand
            // is not currently servable; treat it as forbidden rather than throwing.
            val brand = brandsByToken[brandToken] ?: return@filterNot true
            brandRestrictions.isBrandForbidden(brand, brandRestrictionsRetailer)
        }
        if (permittedBrandPromoCollections.isEmpty()) return mapOf()

        // Order history comes from [RetailerOrderedBrandsCache], not from
        // [BrandPromoCollectionFilteringService.DataLoader.getBrandsWithUncanceledOrders], because the two do not
        // agree and this is what decides NEW_RETAILERS vs EXISTING_RETAILERS. The cache requires the parent order
        // to be PROCESSING and excludes sample orders; the data loader only excludes canceled brand orders. Using
        // the looser set would let a retailer whose only history is a sample order read as an existing customer
        // and lose a new-retailer promotion.
        val eligibleBrandPromoCollections = brandPromoCollectionFilter
            .filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                promoCollections = permittedBrandPromoCollections.values,
                brandsWithUncancelledOrders = retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
                    retailerToken = retailerToken,
                    lastOrderAt = wireCache.getRetailer(retailerToken)?.lastOrderedAtMillis,
                ),
                bestGeoConstraint = brandRestrictions.bestRestrictionGeoConstraint(brandRestrictionsRetailer),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = true,
                ),
                filterIneligibleBrandPromosFromResult = true,
                eligibleTargetedCollectionTokens = filteringServiceDataLoader
                    .getEligibleTargetedCollectionTokens(retailerToken),
            )

        return permittedBrandPromoCollections.filter { (brandToken, _) ->
            brandToken in eligibleBrandPromoCollections
        }
    }
}

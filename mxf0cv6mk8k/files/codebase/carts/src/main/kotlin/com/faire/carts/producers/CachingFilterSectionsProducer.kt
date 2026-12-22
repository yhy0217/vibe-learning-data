package com.faire.carts.producers

import com.faire.carts.CartSetting.CART_FILTER_SECTION_DISPLAY_ORDER
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.cache.CartFilterSectionsCache
import com.faire.carts.filter_sections.cache.FilterCacheHitCountMetric
import com.faire.carts.filter_sections.cache.FilterCacheHitCountMetric.Labels.CACHE_HIT
import com.faire.carts.filter_sections.producers.CachedFilterSectionsProducer.CachedFilterSectionsResult
import com.faire.carts.filter_sections.renderers.FilterSectionRenderer
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.FilterAggregations
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterSection.FieldName.CART_ON_SALE
import com.faire.scope.ActionLoggingMetadata
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val NEW_FILTER_NAMES = setOf(CART_ON_SALE)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CachingFilterSectionsProducer @Inject constructor(
    private val cartFilterSectionsCache: CartFilterSectionsCache,
    private val actionScopedLoggingMetadata: ActionScoped<ActionLoggingMetadata>,
    private val filterSectionRenderers: Set<@JvmSuppressWildcards FilterSectionRenderer>,
    private val settings: Settings,
) : Producer {

    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        cachedResult: CachedFilterSectionsResult,
        @FilterAggregations aggregationResults: Map<String, Long>,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        sessionData: SessionData,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
    ): List<FilterSection> {
        val retrievalParams = validatedGetCartRequest.retrievalParams as? PaginatedFilteredBrandCartRetrievalParams
            ?: return listOf()

        val isCacheHit = !cachedResult.shouldComputeAggregations
        actionScopedLoggingMetadata.getIfInScope()?.putIfAbsent("carts.filter_section_cache_hit", isCacheHit)
        FilterCacheHitCountMetric.increment(CACHE_HIT withValue isCacheHit)

        if (isCacheHit) return cachedResult.filterSections

        val displayOrder = settings.get(CART_FILTER_SECTION_DISPLAY_ORDER)
        val allFilterSections = filterSectionRenderers.mapNotNull { filterSectionRenderer ->
            filterSectionRenderer.buildFilterSection(
                filterKeys = retrievalParams.filterBrandCartsByKeys,
                aggregationResults = aggregationResults,
            )
        }.sortedBy { filterSection ->
            displayOrder.indexOf(filterSection.fieldName?.name).takeIf { it >= 0 } ?: Int.MAX_VALUE
        }

        val areNewFiltersEnabled by lazy {
            RetailerSessionData.fromSessionData(sessionData)
                ?.let { settings.getAndRecordAssignment(it, ENABLE_CART_FILTER_IMPROVEMENTS_260202) }
                ?: false
        }

        val filterSections = allFilterSections.filter { section ->
            section.fieldName !in NEW_FILTER_NAMES ||
                (section.fieldName == CART_ON_SALE && isOnSaleCartPrioritizationEnabled) ||
                areNewFiltersEnabled
        }

        val nextCursor = paginatedBrandCartsData.nextCursor
        if (retrievalParams.cursor == null && nextCursor != null) {
            cartFilterSectionsCache.set(
                cartToken = validatedGetCartRequest.cartToken,
                cursor = nextCursor,
                filterSections = filterSections,
                isOnSaleCartPrioritizationEnabled = isOnSaleCartPrioritizationEnabled,
            )
        }

        return filterSections
    }
}

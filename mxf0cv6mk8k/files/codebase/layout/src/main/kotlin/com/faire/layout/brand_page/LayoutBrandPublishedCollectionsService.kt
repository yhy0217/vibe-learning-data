package com.faire.layout.brand_page

import com.faire.address.Country
import com.faire.brand.restrictions.BrandCategoryRestrictionsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.session.SessionDataProvider
import com.faire.layout.brand_page.BrandPublishedCollectionCountResolver.ProductFilterData
import com.faire.layout.brand_page.BrandPublishedCollectionsService.PublishedCollectionsSummary
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.ProductBasedCollectionQueries
import com.faire.layout.persistence.ProductGeoRestrictionQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.Transactor
import com.faire.product.RestrictedAlcoholTaxonomyTypeFetcher
import com.faire.proto.data.StateOrProvince
import com.faire.restricted_products.TaxonomyRestrictionKeyV3
import com.faire.restricted_products.TaxonomyRestrictionV3DataProvider
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import com.faire.search.retailers.SearchRetailerFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Computes the brand-page "Collections" count to match the retailer-facing
 * `/api/v3/brands/{brand}/published-product-collection-metadata` endpoint. Filtering is done from data replicated to
 * layout, so no monolith call is needed.
 */
@Singleton
internal class LayoutBrandPublishedCollectionsService @Inject internal constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val searchRetailerFetcher: SearchRetailerFetcher,
    private val preorderableProductUtils: PreorderableProductUtils,
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
    private val restrictedAlcoholTaxonomyTypeFetcher: RestrictedAlcoholTaxonomyTypeFetcher,
    private val brandCategoryRestrictionsValidator: BrandCategoryRestrictionsValidator,
    private val taxonomyRestrictionV3DataProvider: TaxonomyRestrictionV3DataProvider,
) : BrandPublishedCollectionsService {
    private data class LoadedProductData(
        val productFilterData: Map<Token<PRODUCT>, ProductFilterData>,
        val geoRestrictedProductTokens: Set<Token<PRODUCT>>,
        val brandShipsFromCountry: Country?,
    )

    override fun getPublishedCollectionsSummary(brandToken: Token<BRAND>): PublishedCollectionsSummary {
        // Existence check first: most brands have no published collections, so skip the rest of the work for them.
        val items = transactor.callReplicaReadOnly { session ->
            ProductBasedCollectionQueries.getPublishedCollectionItemsForBrand(session, brandToken)
        }
        if (items.isEmpty()) return PublishedCollectionsSummary(count = 0L)

        val searchRetailer = sessionDataProvider.get()?.retailerToken?.let { searchRetailerFetcher.getSearchRetailer(it) }
        val retailerCountry = searchRetailer?.bestAddress?.country ?: searchRetailer?.country
        val retailerState = searchRetailer?.bestAddress?.stateOrProvince

        val canViewPreorderProducts = preorderableProductUtils.currentSessionCanViewPreorderableProducts(
            preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
            brandToken = brandToken.id,
        )

        val productTokens = items.mapTo(mutableSetOf()) { it.productToken }
        val loaded = loadProductData(brandToken, productTokens, retailerCountry, retailerState, canViewPreorderProducts)

        val brandTaxonomyTypeTokens = loaded.productFilterData.values.mapNotNullTo(mutableSetOf()) { it.taxonomyTypeToken }
        val excludeTaxonomyTypeTokens = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForSession(brandToken) +
            categoryRestrictedTaxonomyTypeTokens(brandToken, retailerCountry, brandTaxonomyTypeTokens, loaded.brandShipsFromCountry)

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = items,
            productFilterData = loaded.productFilterData,
            geoRestrictedProductTokens = loaded.geoRestrictedProductTokens,
            excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
            canViewPreorderProducts = canViewPreorderProducts,
        )
        val collectionImage = transactor.callReplicaReadOnly { session ->
            ProductBasedCollectionQueries.getFirstImageForCollections(session, result.visibleCollectionTokens)
        }
        return PublishedCollectionsSummary(count = result.count, collectionImage = collectionImage)
    }

    private fun loadProductData(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        retailerCountry: Country?,
        retailerState: StateOrProvince?,
        canViewPreorderProducts: Boolean,
    ): LoadedProductData {
        return transactor.callReplicaReadOnly { session ->
            val orderabilityCounts = if (canViewPreorderProducts) {
                mapOf()
            } else {
                ProductsQueries.getImmediatelyOrderableOptionCountsByTokens(session, productTokens)
            }
            val productFilterData = ProductsQueries
                .getCollectionItemFilterDataByTokens(session, productTokens)
                .associate { row ->
                    row.productToken to ProductFilterData(
                        lifecycleState = row.lifecycleState,
                        taxonomyTypeToken = row.taxonomyTypeToken,
                        immediatelyOrderableOptionsCount = orderabilityCounts[row.productToken] ?: 0L,
                    )
                }
            val geoRestrictedProductTokens = if (retailerCountry == null) {
                setOf()
            } else {
                ProductGeoRestrictionQueries
                    .getActiveRestrictionsByProductTokens(session, productTokens, retailerCountry, retailerState)
                    .mapTo(mutableSetOf()) { it.productToken }
            }
            // Loaded here (not in a separate transaction) and only when a category restriction could apply: a
            // retailer country is known and some product carries a taxonomy type to restrict.
            val brandShipsFromCountry = if (retailerCountry != null && productFilterData.values.any { it.taxonomyTypeToken != null }) {
                BrandQueries.singleOrNullByTokenOrAlias(session, brandToken.id)?.shipsFromCountry
            } else {
                null
            }

            LoadedProductData(productFilterData, geoRestrictedProductTokens, brandShipsFromCountry)
        }
    }

    // Port of monolith ProductBasedCollectionRestrictedCategoryFetcher.getCategoryRestrictedTaxonomyTypeTokens
    // (brandShipsFromCountry is loaded in loadProductData).
    private fun categoryRestrictedTaxonomyTypeTokens(
        brandToken: Token<BRAND>,
        retailerCountry: Country?,
        brandTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        brandShipsFromCountry: Country?,
    ): Set<Token<TAXONOMY_TYPE>> {
        if (retailerCountry == null || brandTaxonomyTypeTokens.isEmpty()) return setOf()
        if (brandCategoryRestrictionsValidator.isExemptFromCategoryRestrictions(brandToken)) return setOf()

        if (brandShipsFromCountry == null) return setOf()
        if (brandShipsFromCountry == retailerCountry) return setOf()

        val restrictionKeys = brandTaxonomyTypeTokens.mapTo(mutableSetOf()) {
            TaxonomyRestrictionKeyV3(taxonomyToken = it, country = retailerCountry)
        }
        return taxonomyRestrictionV3DataProvider.getByKeys(restrictionKeys).asSequence()
            .filter { (_, value) ->
                value.isBlocked &&
                    brandShipsFromCountry !in value.exemptedCountries &&
                    (value.restrictedCountries.isEmpty() || brandShipsFromCountry in value.restrictedCountries)
            }
            .mapTo(mutableSetOf()) { it.key.taxonomyToken }
    }
}

package com.faire.brand.cache

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.RetailerRegions.CHE_RETAILER_REGION
import com.faire.address.RetailerRegions.NOR_RETAILER_REGION
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.brand.BrandCurrency
import com.faire.brand.cache.BrandsCache.DataLoader.BrandActiveAndAvailableData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.money.moneyOf
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.DbBrandTable
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.DbProductTableDef
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.PricingSetting
import com.faire.settings.Settings
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

private const val NON_LOCALIZED_BRANDS_QUERY_CHUNK_SIZE = 250

@Singleton
internal class LayoutBrandsCacheDataLoader @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val settings: Settings,
    private val transactor: Transactor,
) : BrandsCache.DataLoader {
    override fun loadNonLocalizedBrands(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandsCache.NonLocalizedBrand> {
        return brandTokens.asSequence()
            .chunked(NON_LOCALIZED_BRANDS_QUERY_CHUNK_SIZE)
            .flatMap { chunkedBrandTokens ->
                layoutEntitiesProvider.getLayoutBrandsByToken(chunkedBrandTokens)
                    .map { (brandToken, layoutBrand) ->
                        val usaFirstOrderMinimum = layoutBrand.minimums.singleOrNull { minimum ->
                            minimum.firstOrderMinimum?.currency == USD.code &&
                                minimum.retailerRegion == USA_RETAILER_REGION
                        }?.firstOrderMinimum
                        val firstOrderMinimumAmount =
                            if (settings.get(PricingSetting.BRAND_MINIMUM_REFACTOR_230929)) {
                                layoutBrand.minimums.firstOrNull { minimum ->
                                    minimum.firstOrderMinimum?.currency == layoutBrand.shopCurrency?.name &&
                                        minimum.retailerRegion != NOR_RETAILER_REGION &&
                                        minimum.retailerRegion != CHE_RETAILER_REGION
                                }?.firstOrderMinimum ?: usaFirstOrderMinimum
                            } else {
                                usaFirstOrderMinimum
                            }
                        brandToken to BrandsCache.NonLocalizedBrand(
                            token = brandToken,
                            name = layoutBrand.name!!,
                            numberOfStockists = layoutBrand.numberOfStockists,
                            firstActiveAt = layoutBrand.firstActiveAt?.toDateTime(),
                            vacationStartAt = layoutBrand.vacationStartDate?.toDateTime(),
                            vacationEndAt = layoutBrand.vacationEndDate?.toDateTime(),
                            firstOrderMinimumAmount = firstOrderMinimumAmount ?: moneyOf(
                                0,
                                BrandCurrency.DEFAULT,
                            ),
                            basedInCountry = layoutBrand.basedInCountry?.let { Country.fromIsoCode(it) },
                            shipsFromCountry = layoutBrand.shipsFromCountry?.let { Country.fromIsoCode(it) },
                            forbidsSocialMediaOnlyRetailers = layoutBrand.forbidsSocialMediaOnlyRetailers == true,
                            forbidsOnlineOnlyRetailers = layoutBrand.forbidsOnlineOnlyRetailers == true,
                            forbidsBusinessUseBuyers = layoutBrand.forbidsBusinessUseBuyers == true,
                            restrictedGeos = layoutBrand.restrictedGeoConstraints.toSet(),
                            forbiddenStates = layoutBrand.forbiddenStates.mapNotNull { LegacyStateOrProvince.from(it) },
                            primaryCategory = layoutBrand.primaryCategory,
                            isInternal = layoutBrand.isInternal == true,
                            score = layoutBrand.score,
                            active = layoutBrand.active == true,
                        )
                    }
            }
            .toMap()
    }

    override fun getBrandActiveAndAvailableDataByTokens(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandActiveAndAvailableData> {
        if (brandTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            val activeBrands = getActiveBrands(session, brandTokens)

            val availableBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                addIn(brands.token, brandTokens)
                addEq(brands.active, true)

                addExists(DbProductTable.forSubQuery()) { products ->
                    addEq(products.brandToken, brands.token)
                    addProductIsPublishedForSaleAndNonPreorder(products)
                }

                project(brands.token)
            }.set()

            brandTokens.associateWith { token ->
                BrandActiveAndAvailableData(
                    isActive = token in activeBrands,
                    isAvailable = token in availableBrands,
                )
            }
        }
    }

    private fun getActiveBrands(session: ReadSession, brandTokens: Set<Token<BRAND>>? = null): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandTable) { brand ->
            addEq(brand.active, true)
            addGe(brand.activeProductsCount, 1L)
            if (brandTokens != null) {
                addIn(brand.token, brandTokens)
            }
            project(brand.token)
        }.set()
    }
}

private fun <SOURCE : Any> YawnQueryScopeWithWhere<SOURCE, DbProduct>.addProductIsPublishedForSaleAndNonPreorder(
    products: DbProductTableDef<SOURCE>,
) {
    addEq(products.lifecycleState, LifecycleState.PUBLISHED)
    addEq(products.state, Product.State.FOR_SALE)
    addEq(products.preorderable, false)
}

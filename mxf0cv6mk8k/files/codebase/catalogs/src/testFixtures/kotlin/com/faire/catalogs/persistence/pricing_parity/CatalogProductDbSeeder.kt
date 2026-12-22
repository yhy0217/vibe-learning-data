package com.faire.catalogs.persistence.pricing_parity

import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Seeds a bare catalogs product, owned by a freshly replicated brand, for component tests that only need
 * products rows to exist in a given sale or lifecycle state.
 */
@Singleton
class CatalogProductDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
    private val replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer,
    private val clock: Clock,
    private val variationMapFactory: DbCatalogProductVariationMap.Factory,
) {
    fun seed(
        forSale: Boolean = false,
        deleted: Boolean = false,
        brandToken: Token<BRAND> = Token.generate(),
        productToken: Token<PRODUCT> = Token.generate(),
        name: String = "Test Product",
    ): Token<PRODUCT> {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-339712") {
            transactor.callPrimary { session ->
                val dbBrand = seedBrand(session, brandToken)
                val dbVariationMap = variationMapFactory.create(
                    session = session,
                    productToken = productToken,
                    brandToken = dbBrand.token,
                    variationMap = ValidatedProductVariationMap(entries = listOf()),
                    localeKey = LocaleKey.ENGLISH,
                )
                val dbProduct = DbCatalogProduct(
                    token = productToken,
                    brand = dbBrand,
                    name = name,
                    idempotenceToken = null,
                    dbProductVariationMap = dbVariationMap,
                )
                if (forSale) {
                    dbProduct.setPublishedAndForSale(clock.currentDateTime())
                }
                if (deleted) {
                    dbProduct.delete()
                }
                session.save(dbProduct)
                productToken
            }
        }
    }

    private fun seedBrand(session: WriteSession, brandToken: Token<BRAND>): DbCatalogBrand {
        val event = brandEvent(brandToken, clock.currentDateTime())
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }

    private fun brandEvent(brandToken: Token<BRAND>, now: DateTime): BrandEvent = BrandEvent(
        id = now.millis,
        token = brandToken,
        version = 1L,
        name = "Test Brand",
        active = true,
        state = Brand.State.NEW,
        accessToken = null,
        score = null,
        profileImage = null,
        hideChat = false,
        vacationStartDate = null,
        vacationEndDate = null,
        vacationBannerText = null,
        vacation = null,
        createdAt = now,
        updatedAt = now,
        firstActiveAt = now,
        numberOfStockists = null,
        selectedForInternationalBestSellers = null,
        isInternal = false,
        leadTimeDays = null,
        lowerBoundLeadTimeDays = null,
        upperBoundLeadTimeDays = null,
        shipsFromState = null,
        shipsFromCountry = null,
        inferredShipsFromCountry = null,
        basedInState = null,
        madeInState = null,
        basedInCountry = null,
        madeInCountry = null,
        defaultShippingCountry = null,
        defaultShippingState = null,
        brandValues = BrandEvent.BrandValues(
            notSoldOnAmazon = null,
            handMade = null,
            ecoFriendly = null,
            charitable = null,
            womenOwned = null,
            smallBatch = null,
            organic = null,
            givesBack = null,
        ),
        madeInEurope = null,
        commissionBps = null,
        minimums = null,
        forbidsOnlineOnlyRetailers = null,
        forbidsSocialMediaOnlyRetailers = null,
        forbidsBusinessUseBuyers = null,
        forbiddenStates = listOf(),
        restrictedGeoConstraints = listOf(),
        activeProductsCount = null,
        squaredImage = null,
        images = setOf(),
        isZipCodeProtectionEnabled = null,
        shopCurrency = "USD",
        primaryCategory = Brand.PrimaryCategory.OTHER_CATEGORY,
        isCurrentlyTopShop = false,
        allowsScheduledOrders = false,
        businessIdentifiers = listOf(),
        shipsFromAddress = null,
        catalogBuildLocaleKey = null,
        ownerUserToken = null,
    )
}

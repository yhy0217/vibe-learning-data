package com.faire.layout

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutBrand
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandWireCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = "Coffee Brand",
            firstOrderMinimumAmountCents = 200_00,
            reorderMinimumAmountCents = 100_00,
            shipsFromCountry = Country.USA,
            inferredShipsFromCountry = Country.CAN,
            forbidsOnlineOnlyRetailers = true,
            initialProductCount = 0,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when brand get updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        verifyWireCacheBrand(retailerUser, brand)
        val updatedBrand = testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(name = "New Name Brand")
        }
        verifyWireCacheBrand(retailerUser, updatedBrand)
    }

    private fun verifyWireCacheBrand(retailerUser: RetailerUserTester, brand: BrandEvent) {
        val brandToken: Token<BRAND> = brand.token
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbBrand = BrandQueries.findByToken(session, brandToken)
                val wireCacheLayoutBrand = wireCache.getBrandsByTokens(listOf(brandToken))[brandToken]
                assertThat(wireCacheLayoutBrand).isNotNull()
                assertBrandEventEqualToBrand(session, dbBrand, wireCacheLayoutBrand!!)
            }
        }
    }

    private fun assertBrandEventEqualToBrand(session: ReadSession, dbBrand: DbBrand, brand: LayoutBrand) {
        with(brand) {
            assertThat(token).isEqualTo(dbBrand.token.id)
            assertThat(active).isEqualTo(dbBrand.active)
            assertThat(name).isEqualTo(dbBrand.name)
            assertThat(score).isEqualTo(dbBrand.score)
            assertThat(firstActiveAt).isEqualTo(dbBrand.firstActiveAt?.millis)
            assertThat(numberOfStockists).isEqualTo(dbBrand.numberOfStockists)
            assertThat(selectedForInternationalBestSellers).isEqualTo(dbBrand.selectedForInternationalBestSellers)
            assertThat(isInternal).isEqualTo(dbBrand.isInternal)
            assertThat(leadTimeDays).isEqualTo(dbBrand.leadTimeDays)
            assertThat(upperBoundLeadTimeDays).isEqualTo(dbBrand.upperBoundLeadTimeDays)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(dbBrand.lowerBoundLeadTimeDays)
            assertThat(shipsFromCountry).isEqualTo(dbBrand.shipsFromCountry?.iso3166alpha3?.name)
            assertThat(shipsFrom).isEqualTo(dbBrand.providedShipsFromCountry?.iso3166alpha3?.name)
            assertThat(hideChat).isEqualTo(dbBrand.hideChat)
            assertThat(basedInCountry).isEqualTo(dbBrand.basedInCountry?.iso3166alpha3?.name)
            assertThat(madeInCountry).isEqualTo(dbBrand.madeInCountry?.iso3166alpha3?.name)
            assertThat(forbidsSocialMediaOnlyRetailers).isEqualTo(dbBrand.forbidsSocialMediaOnlyRetailers)
            assertThat(forbidsOnlineOnlyRetailers).isEqualTo(dbBrand.forbidsOnlineOnlyRetailers)
            assertThat(isExclusivityEnabled).isEqualTo(dbBrand.isExclusivityEnabled)
            assertThat(isZipCodeProtectionEnabled).isEqualTo(dbBrand.isZipCodeProtectionEnabled)
            assertThat(primaryCategory).isEqualTo(dbBrand.primaryCategory)
            assertThat(shopCurrency).isEqualTo(dbBrand.shopCurrency.toFaireCurrencyUnit())
            assertThat(activeProductsCount).isEqualTo(dbBrand.activeProductsCount)
            assertThat(profileImage).isEqualTo(dbBrand.profileImage?.toWire())
            assertThat(squaredImage).isEqualTo(dbBrand.squaredImage?.toWire())
            assertThat(images).containsExactlyInAnyOrderElementsOf(
                dbBrand.images.map { it.toWire() },
            )
            assertThat(firstOrderMinimumAmount?.amountCents).isEqualTo(dbBrand.firstOrderMinimumAmountCents)
            assertThat(reorderMinimumAmount?.amountCents).isEqualTo(dbBrand.reorderMinimumAmountCents)
            assertThat(minimums).containsExactlyInAnyOrderElementsOf(
                dbBrand.minimums.map { it.toWire() },
            )
            assertThat(sourceCreatedAt).isEqualTo(dbBrand.sourceCreatedAt?.millis)
        }
    }
}

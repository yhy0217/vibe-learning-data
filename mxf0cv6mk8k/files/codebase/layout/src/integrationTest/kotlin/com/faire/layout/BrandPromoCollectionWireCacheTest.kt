package com.faire.layout

import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CRM_SEGMENT
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.persistence.BrandPromoCollectionQueries
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT as BRAND_CRM_SEGMENT_AUDIENCE

private const val RETAILER_ELIGIBILITY_WINDOW_DAYS = 14
private const val RETAILER_REENTRY_COOLDOWN_DAYS = 30

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandPromoCollectionWireCacheTest {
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

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brandPromoCollection: BrandPromoCollectionEvent

    @BeforeEach
    fun beforeEach() {
        val brand = testSetupHelper.createBrand(name = "Coffee Brand")
        brandPromoCollection = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREESTUFF",
            type = TIERED,
            retailerAudience = BRAND_CRM_SEGMENT_AUDIENCE,
            brandCrmSegmentToken = Token.generate<BRAND_CRM_SEGMENT>(),
            oneTimeUsePerRetailer = true,
            productBasedCollectionToken = Token.generate<PRODUCT_BASED_COLLECTION>(),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = null,
                    freeShipping = true,
                    discountAmounts = listOf(
                        moneyOf(11_00L, GBP),
                        moneyOf(42_00L, USD),
                    ),
                ),
            ),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when brand promo collection get updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        verifyWireCacheBrandPromoCollection(retailerUser, brandPromoCollection.token)
        testSetupHelper.updateBrandPromoCollection(brandPromoCollection.token) { event ->
            event.copy(
                code = "NEWCODE",
                retailerEligibilityWindowDays = RETAILER_ELIGIBILITY_WINDOW_DAYS,
                retailerReentryCooldownDays = RETAILER_REENTRY_COOLDOWN_DAYS,
            )
        }
        verifyWireCacheBrandPromoCollection(
            retailerUser,
            brandPromoCollection.token,
            expectedWindowDays = RETAILER_ELIGIBILITY_WINDOW_DAYS,
            expectedCooldownDays = RETAILER_REENTRY_COOLDOWN_DAYS,
        )
    }

    private fun verifyWireCacheBrandPromoCollection(
        retailerUser: RetailerUserTester,
        brandPromoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
        expectedWindowDays: Int? = null,
        expectedCooldownDays: Int? = null,
    ) {
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbBrandPromoCollection = BrandPromoCollectionQueries.findByToken(session, brandPromoCollectionToken)
                val wireCacheBrandPromoCollection = wireCache.getBrandPromoCollectionByTokens(
                    brandPromoCollectionTokens = listOf(brandPromoCollectionToken),
                )[brandPromoCollectionToken]
                assertThat(wireCacheBrandPromoCollection).isNotNull()
                assertEventEqualToBrandPromoCollection(session, dbBrandPromoCollection, wireCacheBrandPromoCollection!!)
                assertThat(wireCacheBrandPromoCollection.retailerEligibilityWindowDays).isEqualTo(expectedWindowDays)
                assertThat(wireCacheBrandPromoCollection.retailerReentryCooldownDays).isEqualTo(expectedCooldownDays)
            }
        }
    }

    private fun assertEventEqualToBrandPromoCollection(
        session: ReadSession,
        dbBrandPromoCollection: DbBrandPromoCollection,
        brandPromoCollection: BrandPromoCollection,
    ) {
        with(brandPromoCollection) {
            assertThat(token).isEqualTo(dbBrandPromoCollection.token.id)
            assertThat(brandToken).isEqualTo(dbBrandPromoCollection.brandToken.id)
            assertThat(type).isEqualTo(dbBrandPromoCollection.type)
            assertThat(program).isEqualTo(dbBrandPromoCollection.program)
            assertThat(state).isEqualTo(dbBrandPromoCollection.state)
            assertThat(code).isEqualTo(dbBrandPromoCollection.code)
            assertThat(startAt).isEqualTo(dbBrandPromoCollection.startAt.millis)
            assertThat(endAt).isEqualTo(dbBrandPromoCollection.endAt?.millis)
            assertThat(promos).isEqualTo(dbBrandPromoCollection.getBrandPromos().map { wireAdapter.toWire(it) })
            assertThat(isOneTimeUse).isEqualTo(dbBrandPromoCollection.oneTimeUsePerRetailer)
            assertThat(productBasedCollectionToken).isEqualTo(dbBrandPromoCollection.productBasedCollectionToken?.id)
            assertThat(targetBrandCrmSegmentToken).isEqualTo(dbBrandPromoCollection.brandCrmSegmentToken?.id)
        }
    }
}

package com.faire.carts.brand_cart_details

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.carts.BrandCartDetails
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.brand_cart_details.BackfillTieredPromoBrandCartDetails.Parameters
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BackfillTieredPromoBrandCartDetailsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var computeBrandCartDetailsJobHandler: ComputeBrandCartDetailsJobHandler

    @Test
    fun `backfills promo columns across paginated active carts for brands with active tiered promos`() {
        val now = clock.currentDateTime()
        val promoStartAt = now.minusDays(2)
        val promoEndAt = now.plusDays(4)

        val tieredBrand = testSetupHelper.createBrand()
        val tieredProduct = testSetupHelper.publishProduct(brandToken = tieredBrand.token)
        val tieredOption = testSetupHelper.createProductOption(productToken = tieredProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = tieredBrand.token,
            code = "TIERED_ACTIVE",
            type = BrandPromoCollection.Type.TIERED,
            startAt = promoStartAt,
            endAt = promoEndAt,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val nonTieredBrand = testSetupHelper.createBrand()
        val nonTieredProduct = testSetupHelper.publishProduct(brandToken = nonTieredBrand.token)
        val nonTieredOption = testSetupHelper.createProductOption(productToken = nonTieredProduct.token)

        val inactiveTieredBrand = testSetupHelper.createBrand()
        val inactiveTieredProduct = testSetupHelper.publishProduct(brandToken = inactiveTieredBrand.token)
        val inactiveTieredOption = testSetupHelper.createProductOption(productToken = inactiveTieredProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = inactiveTieredBrand.token,
            code = "TIERED_EXPIRED",
            type = BrandPromoCollection.Type.TIERED,
            startAt = now.minusDays(10),
            endAt = now.minusDays(1),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val retailer1 = retailerUserTesterFactory.create()
        val retailer2 = retailerUserTesterFactory.create()
        val retailer3 = retailerUserTesterFactory.create()
        val savedForLaterRetailer = retailerUserTesterFactory.create()

        val tieredCart1 = retailer1.addToCart(tieredProduct, tieredOption, 1L).getSingleBrandCartToken()
        val tieredCart2 = retailer2.addToCart(tieredProduct, tieredOption, 1L).getSingleBrandCartToken()
        val tieredCart3 = retailer3.addToCart(tieredProduct, tieredOption, 1L).getSingleBrandCartToken()
        val savedForLaterCart = savedForLaterRetailer.addToCart(tieredProduct, tieredOption, 1L).getSingleBrandCartToken()
        savedForLaterRetailer.updateBrandCartSavedForLater(tieredBrand.token, savedForLater = true)

        val nonTieredCart = retailer1.addToCart(nonTieredProduct, nonTieredOption, 1L).getSingleBrandCartToken()
        val inactiveTieredCart = retailer1.addToCart(inactiveTieredProduct, inactiveTieredOption, 1L).getSingleBrandCartToken()

        seedPreMigrationDetails(tieredCart1, retailer1.cartToken, tieredBrand.token)
        seedPreMigrationDetails(tieredCart2, retailer2.cartToken, tieredBrand.token)
        seedPreMigrationDetails(tieredCart3, retailer3.cartToken, tieredBrand.token)
        seedPreMigrationDetails(savedForLaterCart, savedForLaterRetailer.cartToken, tieredBrand.token)

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        backfila.createWetRun<BackfillTieredPromoBrandCartDetails>(Parameters(cartPageSize = 1)).execute()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs).containsExactlyInAnyOrder(
            SystemComputeBrandCartDetailsJob(
                retailerToken = retailer1.retailerToken,
                brandTokens = setOf(tieredBrand.token),
                recordDiscrepancies = false,
            ),
            SystemComputeBrandCartDetailsJob(
                retailerToken = retailer2.retailerToken,
                brandTokens = setOf(tieredBrand.token),
                recordDiscrepancies = false,
            ),
            SystemComputeBrandCartDetailsJob(
                retailerToken = retailer3.retailerToken,
                brandTokens = setOf(tieredBrand.token),
                recordDiscrepancies = false,
            ),
        )

        for (job in publishedJobs) {
            computeBrandCartDetailsJobHandler.handle(job)
        }

        for (brandCartToken in listOf(tieredCart1, tieredCart2, tieredCart3)) {
            val details = loadDetails(brandCartToken)
            assertThat(details).isNotNull()
            assertThat(details!!.containsSale).isTrue()
            assertThat(details.hasActiveTieredPromo).isTrue()
            assertThat(details.hasOpenEndedPromo).isFalse()
            assertThat(details.earliestPromoEndAt).isEqualTo(promoEndAt)
            assertThat(details.latestPromoEndAt).isEqualTo(promoEndAt)
            assertThat(details.latestPromoStartAt).isEqualTo(promoStartAt)
        }

        val savedForLaterDetails = loadDetails(savedForLaterCart)
        assertThat(savedForLaterDetails!!.hasActiveTieredPromo).isFalse()
        assertThat(savedForLaterDetails.earliestPromoEndAt).isNull()

        assertThat(loadDetails(nonTieredCart)).isNull()
        assertThat(loadDetails(inactiveTieredCart)).isNull()
    }

    @Test
    fun `dry run does not publish compute jobs`() {
        val now = clock.currentDateTime()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val option = testSetupHelper.createProductOption(productToken = product.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "TIERED_DRY_RUN",
            type = BrandPromoCollection.Type.TIERED,
            startAt = now.minusDays(1),
            endAt = now.plusDays(3),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val retailer = retailerUserTesterFactory.create()
        val brandCartToken = retailer.addToCart(product, option, 1L).getSingleBrandCartToken()
        seedPreMigrationDetails(brandCartToken, retailer.cartToken, brand.token)

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        backfila.createDryRun<BackfillTieredPromoBrandCartDetails>(Parameters(cartPageSize = 10)).execute()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
        val details = loadDetails(brandCartToken)!!
        assertThat(details.hasActiveTieredPromo).isFalse()
        assertThat(details.earliestPromoEndAt).isNull()
    }

    @Test
    fun `targets only brands specified in brandTokensString`() {
        val now = clock.currentDateTime()
        val promoStartAt = now.minusDays(1)
        val promoEndAt = now.plusDays(3)

        val targetedBrand = testSetupHelper.createBrand()
        val targetedProduct = testSetupHelper.publishProduct(brandToken = targetedBrand.token)
        val targetedOption = testSetupHelper.createProductOption(productToken = targetedProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = targetedBrand.token,
            code = "TIERED_TARGETED",
            type = BrandPromoCollection.Type.TIERED,
            startAt = promoStartAt,
            endAt = promoEndAt,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val otherBrand = testSetupHelper.createBrand()
        val otherProduct = testSetupHelper.publishProduct(brandToken = otherBrand.token)
        val otherOption = testSetupHelper.createProductOption(productToken = otherProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = otherBrand.token,
            code = "TIERED_OTHER",
            type = BrandPromoCollection.Type.TIERED,
            startAt = promoStartAt,
            endAt = promoEndAt,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val retailer = retailerUserTesterFactory.create()
        retailer.addToCart(targetedProduct, targetedOption, 1L)
        retailer.addToCart(otherProduct, otherOption, 1L)

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        backfila.createWetRun<BackfillTieredPromoBrandCartDetails>(
            Parameters(brandTokensString = targetedBrand.token.id),
        ).execute()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).containsExactly(
            SystemComputeBrandCartDetailsJob(
                retailerToken = retailer.retailerToken,
                brandTokens = setOf(targetedBrand.token),
                recordDiscrepancies = false,
            ),
        )
    }

    @Test
    fun `skips active tiered promos with promotional event type or non-exposed program`() {
        val now = clock.currentDateTime()
        val promoStartAt = now.minusDays(1)
        val promoEndAt = now.plusDays(3)

        val marketPromoBrand = testSetupHelper.createBrand()
        val marketPromoProduct = testSetupHelper.publishProduct(brandToken = marketPromoBrand.token)
        val marketPromoOption = testSetupHelper.createProductOption(productToken = marketPromoProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = marketPromoBrand.token,
            code = "TIERED_MARKET_EVENT",
            type = BrandPromoCollection.Type.TIERED,
            startAt = promoStartAt,
            endAt = promoEndAt,
            promotionalEventType = PromotionalEventType.entries.last(),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val nonExposedProgramBrand = testSetupHelper.createBrand()
        val nonExposedProgramProduct = testSetupHelper.publishProduct(brandToken = nonExposedProgramBrand.token)
        val nonExposedProgramOption = testSetupHelper.createProductOption(productToken = nonExposedProgramProduct.token)
        testSetupHelper.createBrandPromoCollection(
            brandToken = nonExposedProgramBrand.token,
            code = "TIERED_NON_EXPOSED",
            type = BrandPromoCollection.Type.TIERED,
            startAt = promoStartAt,
            endAt = promoEndAt,
            program = BrandPromoCollection.Program.PROGRAM_UNKNOWN,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
        )

        val retailer = retailerUserTesterFactory.create()
        retailer.addToCart(marketPromoProduct, marketPromoOption, 1L)
        retailer.addToCart(nonExposedProgramProduct, nonExposedProgramOption, 1L)

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        backfila.createWetRun<BackfillTieredPromoBrandCartDetails>(Parameters()).execute()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    fun `rejects invalid parameters`() {
        assertThatThrownBy { Parameters(cartPageSize = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { Parameters(cartPageSize = -1) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { Parameters(brandTokensString = " , ") }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun seedPreMigrationDetails(
        brandCartToken: Token<BRAND_CART>,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ) {
        transactor.callPrimary { session ->
            dbBrandCartDetailsFactory.create(
                session = session,
                brandCartDetails = BrandCartDetails(
                    brandCartToken = brandCartToken,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    containsSale = true,
                    hasActiveTieredPromo = false,
                    hasOpenEndedPromo = false,
                    earliestPromoEndAt = null,
                    latestPromoEndAt = null,
                    latestPromoStartAt = null,
                    lastComputedAt = clock.currentDateTime().minusDays(1),
                ),
            )
        }
    }

    private fun loadDetails(brandCartToken: Token<BRAND_CART>): BrandCartDetails? {
        return transactor.callPrimaryReadOnly { session ->
            BrandCartDetailsQueries.listByTokens(session, setOf(brandCartToken))
                .singleOrNull()
                ?.toBrandCartDetails()
        }
    }
}

package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbOfferTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Offer
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveChecker
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INCENTIVES)
internal class OfferEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dataLoader: OpeningOrderDiscountEligibilityProvider.DataLoader

    @Inject
    private lateinit var firstOrderIncentiveDataLoader: FirstOrderIncentiveChecker.DataLoader

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `can replicate offers`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "id",
            offerName = Offer.RetailerOfferName.CUSTOM_OFFER,
            discountBenefit = Offer.BrandDiscountBenefit(
                firstOrderForBrand = true,
                localCountry = false,
                discountLevel = Offer.DiscountBenefitLevel.BRAND_ORDER,
                freeShipping = null,
                brandCountryGroup = null,
                discountAmount = moneyOf(23, CurrencyUnit.GBP),
            ),
            membershipPrice = null,
            recurring = false,
            expireAt = null,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOffer = session.createYawnCriteria(DbOfferTable) { row ->
                addEq(row.retailerToken, retailerToken)
            }.uniqueResult()!!
            with(dbOffer) {
                assertThat(sourceVersion).isEqualTo(0L)
                assertThat(name).isEqualTo(Offer.RetailerOfferName.CUSTOM_OFFER)
                assertThat(currency).isEqualTo(CurrencyUnit.GBP)
                assertThat(discountLevel).isEqualTo(Offer.DiscountBenefitLevel.BRAND_ORDER)
            }
        }

        assertThat(dataLoader.getLastOpeningOrderDiscountOffer(retailerToken)).isNull()

        val firstOffer = testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "id1",
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBenefit = Offer.BrandDiscountBenefit(
                firstOrderForBrand = true,
                localCountry = false,
                discountLevel = Offer.DiscountBenefitLevel.BRAND_ORDER,
                freeShipping = null,
                brandCountryGroup = null,
                discountAmount = moneyOf(23, CurrencyUnit.GBP),
            ),
            membershipPrice = null,
            recurring = false,
            expireAt = clock.currentDateTime().plusDays(1),
        )

        assertThat(dataLoader.getLastOpeningOrderDiscountOffer(retailerToken)!!.expireAt)
            .isEqualTo(firstOffer.expireAt!!)

        testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "id2",
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBenefit = null,
            membershipPrice = null,
            recurring = false,
            expireAt = null,
        )

        assertThat(dataLoader.getLastOpeningOrderDiscountOffer(retailerToken)!!.expireAt)
            .isEqualTo(firstOffer.expireAt!!)

        val thirdOffer = testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "id3",
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBenefit = Offer.BrandDiscountBenefit(
                discountBps = 1000,
                discountBpsCapAmount = moneyOf(20000, CurrencyUnit.USD),
            ),
            membershipPrice = null,
            recurring = false,
            expireAt = clock.currentDateTime().plusDays(2),
        )

        with(dataLoader.getLastOpeningOrderDiscountOffer(retailerToken)!!) {
            assertThat(expireAt).isEqualTo(thirdOffer.expireAt!!)
            assertThat(discountBps).isEqualTo(thirdOffer.discountBps)
            assertThat(discountBpsCapAmount).isEqualToUSD(thirdOffer.maxOfferAmountMinor!!)
        }
    }

    @Test
    fun `first order incentive data loader reads the latest eligible offer`() {
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "not-first-order-incentive",
            offerName = Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT,
            discountBenefit = Offer.BrandDiscountBenefit(discountBps = 500),
            membershipPrice = null,
            recurring = false,
            expireAt = clock.currentDateTime().plusDays(1),
        )

        assertThat(firstOrderIncentiveDataLoader.getLatestEligibleFirstOrderIncentiveData(retailerToken)).isNull()

        testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "foi-1",
            offerName = Offer.RetailerOfferName.FIRST_ORDER_INCENTIVE,
            discountBenefit = Offer.BrandDiscountBenefit(
                discountBps = 1000,
                discountBpsCapAmount = moneyOf(10000, CurrencyUnit.USD),
            ),
            membershipPrice = null,
            recurring = false,
            expireAt = clock.currentDateTime().plusDays(1),
        )

        val excludedBrand = Token.generate<BRAND>()
        val latestOffer = testSetupHelper.createPersonalOffer(
            retailerToken = retailerToken,
            offerIdentifier = "foi-2",
            offerName = Offer.RetailerOfferName.FIRST_ORDER_INCENTIVE_V2_50_PERCENT_OFF,
            discountBenefit = Offer.BrandDiscountBenefit(
                discountBps = 5000,
                discountBpsCapAmount = moneyOf(20000, CurrencyUnit.USD),
            ),
            membershipPrice = null,
            recurring = false,
            expireAt = clock.currentDateTime().plusDays(2),
            excludedBrands = listOf(excludedBrand),
        )

        with(firstOrderIncentiveDataLoader.getLatestEligibleFirstOrderIncentiveData(retailerToken)!!) {
            assertThat(offerName).isEqualTo(Offer.RetailerOfferName.FIRST_ORDER_INCENTIVE_V2_50_PERCENT_OFF)
            assertThat(expiresAt).isEqualTo(latestOffer.expireAt!!.millis)
            assertThat(discountBps).isEqualTo(latestOffer.discountBps)
            assertThat(maxOfferAmount).isEqualToUSD(latestOffer.maxOfferAmountMinor!!)
            assertThat(excludedBrands).containsExactly(excludedBrand.id)
        }
    }
}

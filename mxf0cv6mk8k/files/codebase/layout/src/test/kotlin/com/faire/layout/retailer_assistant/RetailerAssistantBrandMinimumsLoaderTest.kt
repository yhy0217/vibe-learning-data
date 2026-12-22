package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.money.NoopMoneyChanger
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val FAIRE_SOURCE_BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantBrandMinimumsLoaderTest {
    private val brandMinimums = mockk<BrandMinimums>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()

    private val loader = RetailerAssistantBrandMinimumsLoader(
        brandMinimums = brandMinimums,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        moneyChanger = NoopMoneyChanger,
    )

    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "CAN")
    private val brand = LayoutBrand(
        token = BRAND_TOKEN.id,
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val faireSourceBrand = LayoutBrand(
        token = FAIRE_SOURCE_BRAND_TOKEN.id,
        fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
    )
    private val brands = listOf(brand, faireSourceBrand)
    private val brandMinimumsRetailer = BrandMinimums.BrandMinimumsRetailer(
        token = RETAILER_TOKEN,
        orderMinimumOverrides = listOf(),
        country = Country.CAN,
        state = null,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val effectiveMinimumsByBrandToken = mapOf(
        BRAND_TOKEN to moneyOf(200_00, CAD),
        FAIRE_SOURCE_BRAND_TOKEN to moneyOf(300_00, CAD),
    )
    private val faireSourceMinimum = moneyOf(100_00, CAD)

    @BeforeEach
    fun setUp() {
        every {
            layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(BRAND_TOKEN, FAIRE_SOURCE_BRAND_TOKEN))
        } returns brandMinimumsRetailer
        every { brandMinimums.getEffectiveBrandMinimums(brandMinimumsRetailer, any(), CAD) } returns
            effectiveMinimumsByBrandToken
        every { brandMinimums.getRetailerCountryMinimumsUsaDefault(brandMinimumsRetailer, any()) } returns
            Brand.Minimum(firstOrderMinimum = moneyOf(150_00, CAD), reorderMinimum = moneyOf(75_00, CAD))
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CAD) } returns faireSourceMinimum
    }

    @Test
    fun `loads the country and effective minimums for every brand`() {
        stubFaireSourceBrandTokens(setOf())
        stubDisplayMinimums(faireSourceBrandTokens = setOf())

        val minimumsByBrandToken = loader.load(brands, retailer, CAD)

        assertThat(minimumsByBrandToken.keys).containsExactlyInAnyOrder(BRAND_TOKEN, FAIRE_SOURCE_BRAND_TOKEN)
        with(minimumsByBrandToken.getValue(BRAND_TOKEN)) {
            assertThat(firstOrderMinimumAmount).isEqualTo(moneyOf(150_00, CAD))
            assertThat(reorderMinimumAmount).isEqualTo(moneyOf(75_00, CAD))
            assertThat(effectiveMinimumOrderAmount).isEqualTo(moneyOf(200_00, CAD))
            assertThat(faireSourceMinimumOrderAmount).isNull()
        }
        assertThat(minimumsByBrandToken.getValue(FAIRE_SOURCE_BRAND_TOKEN).faireSourceMinimumOrderAmount).isNull()
    }

    @Test
    fun `replaces the brand minimum with the Faire Source minimum for a Faire Source brand`() {
        stubFaireSourceBrandTokens(setOf(FAIRE_SOURCE_BRAND_TOKEN))
        stubDisplayMinimums(faireSourceBrandTokens = setOf(FAIRE_SOURCE_BRAND_TOKEN))

        val minimumsByBrandToken = loader.load(brands, retailer, CAD)

        with(minimumsByBrandToken.getValue(FAIRE_SOURCE_BRAND_TOKEN)) {
            assertThat(effectiveMinimumOrderAmount).isNull()
            assertThat(faireSourceMinimumOrderAmount).isEqualTo(faireSourceMinimum)
        }
        with(minimumsByBrandToken.getValue(BRAND_TOKEN)) {
            assertThat(effectiveMinimumOrderAmount).isEqualTo(moneyOf(200_00, CAD))
            assertThat(faireSourceMinimumOrderAmount).isNull()
        }
    }

    private fun stubFaireSourceBrandTokens(faireSourceBrandTokens: Set<Token<BRAND>>) {
        every {
            faireFulfillmentEligibilityChecker.findFaireSourceBrandTokens(
                fulfilledByFaireStatusByBrandToken = mapOf(
                    BRAND_TOKEN to FulfilledByFaireStatusType.NOT_ENROLLED,
                    FAIRE_SOURCE_BRAND_TOKEN to FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
                ),
                retailer = retailer,
            )
        } returns faireSourceBrandTokens
    }

    private fun stubDisplayMinimums(faireSourceBrandTokens: Set<Token<BRAND>>) {
        every {
            brandMinimums.getEffectiveBrandMinimumsForDisplay(effectiveMinimumsByBrandToken, faireSourceBrandTokens)
        } returns effectiveMinimumsByBrandToken.mapValues { entry ->
            entry.value.takeIf { entry.key !in faireSourceBrandTokens }
        }
    }
}

package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.brands.proto.BrandPenaltyType
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClient
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClientModule
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidatePrice
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceBrandEligibilityChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val BRANDS_UNAVAILABLE_MESSAGE = "brands service unavailable"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceBrandEligibilityCheckerDownrankTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsPricingParityPersistenceModule)
            install(FakeBrandPenaltyRPCServiceClientModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject
    private lateinit var msrpReviewPriceBrandEligibilityChecker: MsrpReviewPriceBrandEligibilityChecker

    @Inject
    private lateinit var brandPenaltyRPCServiceClient: FakeBrandPenaltyRPCServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val downrankedBrand = Token.generate<BRAND>()
    private val eligibleBrand = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `downranked brand is dropped while other brands stay eligible`() {
        brandPenaltyRPCServiceClient.addPenalty(brandToken = downrankedBrand)
        val downrankedPrice = candidate(downrankedBrand)
        val eligiblePrice = candidate(eligibleBrand)

        val result = msrpReviewPriceBrandEligibilityChecker.partitionPricesByBrandEligibility(
            listOf(downrankedPrice, eligiblePrice),
        )

        assertThat(result.downrankedPriceTokens).containsExactly(downrankedPrice.priceToken)
        assertThat(result.eligiblePrices).containsExactly(eligiblePrice)
        assertThat(brandPenaltyRPCServiceClient.takeGetActivePenaltiesRequests().single().brandTokens)
            .containsExactlyInAnyOrder(downrankedBrand.id, eligibleBrand.id)
    }

    @Test
    fun `ended or non-downrank penalties leave the brand eligible`() {
        brandPenaltyRPCServiceClient.addPenalty(
            brandToken = downrankedBrand,
            startsAt = clock.currentDateTime().minusDays(10),
            endsAt = clock.currentDateTime().minusDays(1),
        )
        brandPenaltyRPCServiceClient.addPenalty(
            brandToken = eligibleBrand,
            penaltyType = BrandPenaltyType.TOP_SHOP_DISQUALIFY,
        )
        val prices = listOf(candidate(downrankedBrand), candidate(eligibleBrand))

        val result = msrpReviewPriceBrandEligibilityChecker.partitionPricesByBrandEligibility(prices)

        assertThat(result.downrankedPriceTokens).isEmpty()
        assertThat(result.eligiblePrices).containsExactlyElementsOf(prices)
    }

    @Test
    fun `brands service failure throws instead of returning eligible prices`() {
        brandPenaltyRPCServiceClient.failAllCalls { IllegalStateException(BRANDS_UNAVAILABLE_MESSAGE) }

        assertThatThrownBy {
            msrpReviewPriceBrandEligibilityChecker.partitionPricesByBrandEligibility(
                listOf(candidate(downrankedBrand), candidate(eligibleBrand)),
            )
        }.hasMessage(BRANDS_UNAVAILABLE_MESSAGE)
    }

    private fun candidate(brandToken: Token<BRAND>): MsrpReviewCandidatePrice = MsrpReviewCandidatePrice(
        priceToken = Token.generate(),
        productOptionToken = Token.generate(),
        productToken = Token.generate(),
        brandToken = brandToken,
        referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
        capturedAt = clock.currentDateTime(),
    )
}

package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.brands.proto.RemoveBrandPenaltyRequest
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestoreResult
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestorer
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.MsrpOutstandingViolationChecker
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolation
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationChecker
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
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
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val DEADLINE_DAYS = 14L
private const val REASON = "Brand cleared its violations"
private val NOW = DateTime.parse("2026-12-01T12:00:00.000Z")
private val PAST_DEADLINE_READY_FOR_ACTIONS_AT = NOW.minusDays(20)
private val NOT_YET_DUE_READY_FOR_ACTIONS_AT = NOW.minusDays(5)

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandStandingRestorerTest {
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
            multibind<OutstandingViolationChecker>().to<MsrpOutstandingViolationChecker>()
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject
    private lateinit var restorer: BrandStandingRestorer

    @Inject
    private lateinit var brandPenaltyRPCServiceClient: FakeBrandPenaltyRPCServiceClient

    @Inject
    private lateinit var priceHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var downrankEligibilityFetcher: MsrpDownrankEligibilityFetcher

    private val brandToken = Token.generate<BRAND>()
    private val adminToken = Token.generate<USER>()

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, DEADLINE_DAYS)
    }

    @Test
    fun `refuses while the brand has a downranked MSRP product and removes nothing`() {
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken, startsAt = NOW.minusDays(1))
        val downrankedProduct = createMsrpIssue(readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT)

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(
            BrandStandingRestoreResult.Refused(
                listOf(
                    OutstandingViolation(
                        type = OutstandingViolationType.MSRP_PRODUCT_DOWNRANK,
                        productToken = downrankedProduct,
                    ),
                ),
            ),
        )
        assertThat(history().single { it.token == penalty.token }.removedAt).isNull()
    }

    @Test
    fun `an MSRP issue that is not yet past its deadline does not block the restore`() {
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken, startsAt = NOW.minusDays(1))
        createMsrpIssue(readyForActionsAt = NOT_YET_DUE_READY_FOR_ACTIONS_AT)

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.Restored(listOf(penalty.token!!.toToken())))
    }

    @Test
    fun `reports nothing to restore when the brand has no in-effect penalty`() {
        val ended = brandPenaltyRPCServiceClient.addPenalty(
            brandToken = brandToken,
            startsAt = NOW.minusDays(10),
            endsAt = NOW.minusDays(2),
        )
        createMsrpIssue(readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT)

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.NothingToRestore)
        assertThat(history().single { it.token == ended.token }.removedAt).isNull()
    }

    @Test
    fun `removes only in-effect penalties, recording who removed them and why`() {
        val active = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken, startsAt = NOW.minusDays(1))
        val ended = brandPenaltyRPCServiceClient.addPenalty(
            brandToken = brandToken,
            startsAt = NOW.minusDays(10),
            endsAt = NOW.minusDays(2),
        )
        val alreadyRemoved = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken, startsAt = NOW.minusDays(5))
        brandPenaltyRPCServiceClient.RemovePenalty().executeBlocking(
            RemoveBrandPenaltyRequest(
                penaltyToken = alreadyRemoved.token,
                removedBy = "u_earlier",
                removalReason = "Earlier restore",
            ),
        )
        val otherBrandPenalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = Token.generate())

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.Restored(listOf(active.token!!.toToken())))
        val historyByToken = history().associateBy { it.token }
        with(historyByToken.getValue(active.token)) {
            assertThat(removedBy).isEqualTo(adminToken.id)
            assertThat(removalReason).isEqualTo(REASON)
            assertThat(removedAt).isEqualTo(NOW.millis)
        }
        assertThat(historyByToken.getValue(ended.token).removedAt).isNull()
        assertThat(historyByToken.getValue(alreadyRemoved.token).removedBy).isEqualTo("u_earlier")
        assertThat(history(otherBrandPenalty.brandToken!!.toToken()).single().removedAt).isNull()
    }

    @Test
    fun `reads MSRP outstanding violations from the primary`() {
        val downrankedProduct = createMsrpIssue(readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val checker = MsrpOutstandingViolationChecker(
            transactor = primaryOnlyTransactor,
            downrankEligibilityFetcher = downrankEligibilityFetcher,
            clock = clock,
        )

        val outstanding = checker.findOutstanding(brandToken)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
        assertThat(outstanding).containsExactly(
            OutstandingViolation(
                type = OutstandingViolationType.MSRP_PRODUCT_DOWNRANK,
                productToken = downrankedProduct,
            ),
        )
    }

    private fun createMsrpIssue(readyForActionsAt: DateTime): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        priceHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = readyForActionsAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productToken = productToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        return productToken
    }

    private fun history(brand: Token<BRAND> = brandToken): List<BrandPenalty> = brandPenaltyRPCServiceClient.GetPenaltyHistory()
        .executeBlocking(GetPenaltyHistoryRequest(brandToken = brand.id))
        .penalties
}

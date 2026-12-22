package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogProductDbSeeder
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestoreResult
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestorer
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolation
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationChecker
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationType
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.WspOutstandingViolationChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import javax.persistence.PersistenceException

private const val REASON = "Brand cleared its violations"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class WspOutstandingViolationCheckerTest {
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
            multibind<OutstandingViolationChecker>().to<WspOutstandingViolationChecker>()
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
    private lateinit var productDbSeeder: CatalogProductDbSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var clock: Clock

    private val brandToken = Token.generate<BRAND>()
    private val adminToken = Token.generate<USER>()

    @Test
    fun `refuses while the brand has a delisted product and removes nothing`() {
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)
        val delistedProduct = Token.generate<PRODUCT>()
        saveViolation(saveAudit(), delistedProduct, ViolationState.DELISTED)

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.Refused(listOf(wspDelisting(delistedProduct))))
        assertThat(history().single { it.token == penalty.token }.removedAt).isNull()
    }

    @Test
    fun `refuses while an in-review product is still not for sale`() {
        brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)
        val notForSaleProduct = productDbSeeder.seed()
        saveViolation(saveAudit(), notForSaleProduct, ViolationState.IN_REVIEW)

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.Refused(listOf(wspDelisting(notForSaleProduct))))
    }

    @Test
    fun `restores a brand whose violations are resolved, appealed, in review while for sale, deleted, or not direct`() {
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)
        val directAudit = saveAudit()
        saveViolation(directAudit, Token.generate(), ViolationState.RESOLVED)
        saveViolation(
            auditToken = directAudit,
            productToken = Token.generate(),
            violationState = ViolationState.DELISTED,
            resolutionType = ResolutionType.APPEALED,
        )
        saveViolation(directAudit, productDbSeeder.seed(forSale = true), ViolationState.IN_REVIEW)
        saveViolation(directAudit, productDbSeeder.seed(deleted = true), ViolationState.DELISTED)
        saveViolation(
            auditToken = saveAudit(verificationType = VerificationType.CROSS_PLATFORM),
            productToken = Token.generate(),
            violationState = ViolationState.DELISTED,
        )
        saveViolation(
            auditToken = saveAudit(isSilent = true),
            productToken = Token.generate(),
            violationState = ViolationState.DELISTED,
        )
        saveViolation(
            auditToken = saveAudit(brand = Token.generate()),
            productToken = Token.generate(),
            violationState = ViolationState.DELISTED,
        )

        val result = restorer.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)

        assertThat(result).isEqualTo(BrandStandingRestoreResult.Restored(listOf(penalty.token!!.toToken())))
    }

    @Test
    fun `reads outstanding violations from the primary`() {
        val delistedProduct = Token.generate<PRODUCT>()
        saveViolation(saveAudit(), delistedProduct, ViolationState.DELISTED)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val checker = WspOutstandingViolationChecker(primaryOnlyTransactor)

        val outstanding = checker.findOutstanding(brandToken)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
        assertThat(outstanding).containsExactly(wspDelisting(delistedProduct))
    }

    @Test
    fun `a failed violation read refuses the restore`() {
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)
        val failure = PersistenceException("Connection reset")
        val failingTransactor = object : Transactor by transactor {
            override fun <T> callPrimaryReadOnly(
                retryStrategy: TransactionRetryStrategy,
                block: KReadOnlySessionCall<T>,
            ): T = throw failure
        }
        val restorerWithFailingRead = BrandStandingRestorer(
            outstandingViolationCheckers = setOf(WspOutstandingViolationChecker(failingTransactor)),
            brandPenaltyClient = brandPenaltyRPCServiceClient,
            transactor = transactor,
            clock = clock,
        )

        assertThatThrownBy {
            restorerWithFailingRead.restore(brandToken = brandToken, removedBy = adminToken, reason = REASON)
        }.isSameAs(failure)
        assertThat(history().single { it.token == penalty.token }.removedAt).isNull()
    }

    private fun wspDelisting(productToken: Token<PRODUCT>): OutstandingViolation = OutstandingViolation(
        type = OutstandingViolationType.WSP_PRODUCT_DELISTING,
        productToken = productToken,
    )

    private fun saveAudit(
        brand: Token<BRAND> = brandToken,
        verificationType: VerificationType = VerificationType.DIRECT,
        isSilent: Boolean = false,
    ): Token<PRICING_VIOLATION_AUDIT> {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val now = clock.currentDateTime()
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brand,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = null,
            dsPartition = now,
            impressionsRank = null,
            reviewState = PricingReviewState.BRAND_OUTREACH,
            brandOutreachSentAt = null,
            comment = "",
            thirdPartySource = null,
            verificationType = verificationType,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = false,
            reviewSecondBatch = false,
            pricingVerifiedAt = null,
            numPricingReviewProductsIndicatingViolation = 1L,
            isSilent = isSilent,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbAudit = DbCatalogPricingViolationAudit()
            dbAudit.initialize(session, event)
            dbAudit.sync(event)
            session.save(dbAudit)
        }
        return auditToken
    }

    private fun saveViolation(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        productToken: Token<PRODUCT>,
        violationState: ViolationState,
        resolutionType: ResolutionType? = null,
    ) {
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = null,
            firstDelistedAt = null,
            resolutionType = resolutionType,
            violationState = violationState,
            targetPrice = FaireMoney(amountCents = 20L, currency = "USD"),
            sourceProductLink = null,
            pricingViolationAuditToken = auditToken,
            pricingReviewProductToken = null,
            priceLastUpdated = null,
            createdAt = null,
            updatedAt = null,
        )
        saveReplicatedEntity { session ->
            val dbViolation = DbCatalogProductOptionPriceViolation()
            dbViolation.initialize(session, event)
            dbViolation.sync(event)
            session.save(dbViolation)
        }
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-908") {
            transactor.callPrimary { session -> save(session) }
        }
    }

    private fun history(): List<BrandPenalty> = brandPenaltyRPCServiceClient.GetPenaltyHistory()
        .executeBlocking(GetPenaltyHistoryRequest(brandToken = brandToken.id))
        .penalties
}

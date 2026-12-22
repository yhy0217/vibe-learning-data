package com.faire.catalogs.products.sale_state.listeners

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.PurchasabilityStatus
import com.faire.catalogs.persistence.queries.CatalogProductOptionPurchasabilityTrackingQueries
import com.faire.catalogs.products.sale_state.listeners.jobs.ProductOptionPurchasabilityTrackingJob
import com.faire.catalogs.products.sale_state.listeners.service.ProductOptionStateToPurchasabilityTransitionType
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private val BECAME_UNPURCHASABLE_AT = DateTime(2026, 1, 1, 0, 0)
private val BECAME_PURCHASABLE_AT = DateTime(2026, 1, 2, 0, 0)

private object ProductOptionPurchasabilityTrackingJobHandlerTestModule : KAbstractModule() {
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

        bind<WireAdapter>().to<UncachedWireAdapter>()
        bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
        bind<ImageUpdater>().toInstance(NoopImageUpdater)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionPurchasabilityTrackingJobHandlerTest {
    @MiskTestModule
    private val module = ProductOptionPurchasabilityTrackingJobHandlerTestModule

    @Inject
    private lateinit var dbPurchasabilityTrackingFactory: DbCatalogProductOptionPurchasabilityTracking.Factory

    @Inject
    private lateinit var handler: ProductOptionPurchasabilityTrackingJobHandler

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUp() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestInfoAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
        TestInfoAppender.reset()
    }

    @Test
    fun `handle creates purchasability tracking on the first BECAME_UNPURCHASABLE event`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val jobRun = handler.handle(
            ProductOptionPurchasabilityTrackingJob(
                productOptionToken = optionToken,
                stateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.BECAME_UNPURCHASABLE,
                eventDateTime = BECAME_UNPURCHASABLE_AT,
            ),
        )

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertTracking(
            optionToken,
            expectedBecameUnpurchasableAt = BECAME_UNPURCHASABLE_AT,
            expectedBecamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )
    }

    @Test
    fun `handle updates existing purchasability tracking on a later BECAME_UNPURCHASABLE event`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        createTracking(optionToken, becameUnpurchasableAt = BECAME_UNPURCHASABLE_AT)

        val laterBecameUnpurchasableAt = BECAME_UNPURCHASABLE_AT.plusHours(1)
        val jobRun = handler.handle(
            ProductOptionPurchasabilityTrackingJob(
                productOptionToken = optionToken,
                stateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.BECAME_UNPURCHASABLE,
                eventDateTime = laterBecameUnpurchasableAt,
            ),
        )

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertTracking(
            optionToken,
            expectedBecameUnpurchasableAt = laterBecameUnpurchasableAt,
            expectedBecamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )
    }

    @Test
    fun `handle updates existing purchasability tracking on a BECAME_PURCHASABLE event`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        createTracking(optionToken, becameUnpurchasableAt = BECAME_UNPURCHASABLE_AT)

        val jobRun = handler.handle(
            ProductOptionPurchasabilityTrackingJob(
                productOptionToken = optionToken,
                stateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE,
                eventDateTime = BECAME_PURCHASABLE_AT,
            ),
        )

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertTracking(
            optionToken,
            expectedBecameUnpurchasableAt = BECAME_UNPURCHASABLE_AT,
            expectedBecamePurchasableAt = BECAME_PURCHASABLE_AT,
            expectedStatus = PurchasabilityStatus.PURCHASABLE,
        )
    }

    @Test
    fun `handle logs and does not create tracking when BECAME_PURCHASABLE arrives with no existing tracking`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val jobRun = handler.handle(
            ProductOptionPurchasabilityTrackingJob(
                productOptionToken = optionToken,
                stateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE,
                eventDateTime = BECAME_PURCHASABLE_AT,
            ),
        )

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertNoTracking(optionToken)
        assertThat(
            TestInfoAppender.takeLastMessageContaining(
                "Received purchasable event for product option without existing purchasability tracking." +
                    " ProductOptionToken=$optionToken," +
                    " StateTransition=${ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE}",
            ),
        ).isNotNull()
    }

    @Test
    fun `handle is a no-op for UNMONITORED_TRANSITION`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val jobRun = handler.handle(
            ProductOptionPurchasabilityTrackingJob(
                productOptionToken = optionToken,
                stateToPurchasabilityTransitionType = ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION,
                eventDateTime = BECAME_UNPURCHASABLE_AT,
            ),
        )

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertNoTracking(optionToken)
    }

    private fun createTracking(optionToken: Token<PRODUCT_OPTION>, becameUnpurchasableAt: DateTime) {
        transactor.callPrimary { session ->
            dbPurchasabilityTrackingFactory.create(
                session = session,
                productOptionToken = optionToken,
                lastBecameUnpurchasableAt = becameUnpurchasableAt,
            )
        }
    }

    private fun assertTracking(
        optionToken: Token<PRODUCT_OPTION>,
        expectedBecameUnpurchasableAt: DateTime?,
        expectedBecamePurchasableAt: DateTime?,
        expectedStatus: PurchasabilityStatus,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val tracking = CatalogProductOptionPurchasabilityTrackingQueries.findByProductOptionToken(session, optionToken)
            assertThat(tracking).isNotNull()
            with(tracking!!) {
                assertThat(lastBecameUnpurchasableAt).isEqualTo(expectedBecameUnpurchasableAt)
                assertThat(lastBecamePurchasableAt).isEqualTo(expectedBecamePurchasableAt)
                assertThat(purchasabilityStatus).isEqualTo(expectedStatus)
            }
        }
    }

    private fun assertNoTracking(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogProductOptionPurchasabilityTrackingQueries.findByProductOptionToken(session, optionToken)).isNull()
        }
    }
}

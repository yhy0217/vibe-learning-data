package com.faire.shop_integration.faire.brand.sync.product

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.shop_integration.faire.brand.DbFaireBrandProductTable
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIterator
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIteratorTestHelper
import com.faire.shop_integration.sync.timestamp_iterator.lagged
import com.faire.shop_integration.util.toJavaInstant
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val PRODUCT_PULLER_PAGE_SIZE = 10L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class FaireBrandProductPullerJobHandlerTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("faireBrandProductPullerPageSize")
            fun faireBrandProductPullerPageSize(): Long = PRODUCT_PULLER_PAGE_SIZE
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var timestampIteratorTestHelper: TimestampIteratorTestHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var job: FaireBrandProductPullerJob

    @BeforeEach
    fun setup() {
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        job = FaireBrandProductPullerJob(brandsPosTester.brandToken)
    }

    @AfterEach
    fun tearDown() {
        eventBus.setEventConsumptionPaused<ProductEvent>(false)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
    }

    @Test
    fun `can sync products from the past with syncAll=true`() {
        val initialSyncTime = clock.currentDateTime()
        val product = productBuilderProvider.get().build(brandsPosTester.brandToken)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbProduct = session.createYawnCriteria(DbFaireBrandProductTable).uniqueResult()!!
            assertThat(dbProduct.token.id).isEqualTo(product.token)
            assertThat(dbProduct.faire_updated_at).isEqualTo(initialSyncTime.toJavaInstant())
        }

        // Create another product in the past and demonstrate it isn't pulled without syncAll.
        val aWeekAgo = initialSyncTime.minusDays(7)
        clock.setNow(aWeekAgo)
        productBuilderProvider.get().build(brandsPosTester.brandToken)
        clock.advance(7, TimeUnit.DAYS)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken, syncAll = false))
        assertDbFaireBrandProductCountIs(1)

        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken, syncAll = true))
        assertDbFaireBrandProductCountIs(2)
    }

    @Test
    fun `uses pagination for pulling products`() {
        assertDbFaireBrandProductCountIs(0)
        val numberOfPages = 3

        repeat(numberOfPages * PRODUCT_PULLER_PAGE_SIZE.toInt()) {
            productBuilderProvider.get().build(brandsPosTester.brandToken)
            clock.advance(1, TimeUnit.SECONDS)
        }

        clock.advance(1, TimeUnit.DAYS)
        faireBrandProductPullerJobHandler.handle(job)

        assertDbFaireBrandProductCountIs(PRODUCT_PULLER_PAGE_SIZE * numberOfPages)
    }

    @Test
    fun `syncs iterate by update time`() {
        val batchFaireCreationInstant = clock.currentDateTime()
        val batchProducts = (1..3).map { _ -> productBuilderProvider.get().build(brandsPosTester.brandToken) }

        clock.advance(1, TimeUnit.DAYS)
        val singleFaireCreationInstant = clock.currentDateTime()
        val product = productBuilderProvider.get().build(brandsPosTester.brandToken)

        clock.advance(1, TimeUnit.DAYS)
        faireBrandProductPullerJobHandler.handle(job)

        assertDbFaireBrandProductFaireTimestampsAre(
            token = product.token!!.toToken(),
            faireCreatedAt = singleFaireCreationInstant,
            faireUpdatedAt = singleFaireCreationInstant,
        )

        for (batchProduct in batchProducts) {
            assertDbFaireBrandProductFaireTimestampsAre(
                token = batchProduct.token!!.toToken(),
                faireCreatedAt = batchFaireCreationInstant,
                faireUpdatedAt = batchFaireCreationInstant,
            )
        }
    }

    @Test
    fun `timestamp iterator updates based on external updatedAt`() {
        val initialSyncTime = clock.currentDateTime()

        // Create Faire product 3 weeks ago
        val threeWeeksAgo = initialSyncTime.minusDays(3 * 7)
        clock.setNow(threeWeeksAgo)
        val product = productBuilderProvider.get().build(brandsPosTester.brandToken)

        // Sync "now" so we're synced up to 3 weeks ago
        clock.setNow(initialSyncTime)
        faireBrandProductPullerJobHandler.handle(job)
        assertDbFaireBrandProductCountIs(1)
        assertDbFaireBrandProductFaireTimestampsAre(product.token!!.toToken(), threeWeeksAgo, threeWeeksAgo)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(threeWeeksAgo.lagged().toJavaInstant())

        val twoWeeksAgo = initialSyncTime.minusDays(2 * 7)
        clock.setNow(twoWeeksAgo)
        val product2 = productBuilderProvider.get().build(brandsPosTester.brandToken)

        // Sync 1 day after original sync so we're synced up to 2 weeks ago
        clock.advance(1, TimeUnit.DAYS)
        faireBrandProductPullerJobHandler.handle(job)
        assertDbFaireBrandProductCountIs(2)
        assertDbFaireBrandProductFaireTimestampsAre(product2.token!!.toToken(), twoWeeksAgo, twoWeeksAgo)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(twoWeeksAgo.lagged().toJavaInstant())
    }

    private fun assertDbFaireBrandProductCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductTable).rowCount()
            },
        ).isEqualTo(count)
    }

    private fun assertDbFaireBrandProductFaireTimestampsAre(
        token: Token<PRODUCT>,
        faireCreatedAt: DateTime,
        faireUpdatedAt: DateTime,
    ) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(
                session.createYawnCriteria(DbFaireBrandProductTable) { faireBrandProducts ->
                    addEq(faireBrandProducts.token, token)
                }.uniqueResult()!!,
            ) {
                assertThat(faire_created_at).isEqualTo(faireCreatedAt.toJavaInstant())
                assertThat(faire_updated_at).isEqualTo(faireUpdatedAt.toJavaInstant())
            }
        }
    }

    private fun getTimestampIterator(): TimestampIterator? {
        return timestampIteratorTestHelper.getTimestampIterator(job, FaireBrandProductPullerConfig.uniqueIdentifierName)
    }
}

package com.faire.catalogs.pricing_parity.mispricing

import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.SHOW
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.jobs.ResolveProductUniverseProductOptionPricesJob
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.AlertBannerType.MSRP_EGREGIOUS_PRICING_ENFORCEMENT
import com.faire.proto.data.FaireMoney
import com.faire.test.DisableInjectorCache
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PAST_RESOLUTION_DEADLINE_DAYS = 20

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
@DisableInjectorCache
internal class ResolveProductUniverseProductOptionPricesJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productUniverseProductOptionPricefactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var jobHandler: ResolveProductUniverseProductOptionPricesJobHandler

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    private lateinit var brand: BrandEvent

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brand = serviceEventFixture.createBrand()
        brandToken = brand.token
    }

    @Test
    fun `resolves rejected row using current price`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        val productOptionPriceId = findProductOptionPriceId(productOptionToken)
        val productToken = Token.generate<PRODUCT>()
        val pricingIssueToken = transactor.callPrimary { session ->
            val dbProductUniverseProductOptionPrice = productUniverseProductOptionPricefactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )

            dbProductUniverseProductOptionPrice.transitionStatus(
                session = session,
                newStatus = ProductUniverseProductOptionPriceStatus.REJECTED,
                clock = clock,
            )

            dbProductUniverseProductOptionPrice.token
        }

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = productOptionPriceId,
            ),
        )

        transactor.callPrimary { session ->
            val dbPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            assertThat(dbPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
            assertThat(dbPricingIssue.statusChangedAt).isNotNull()
            assertThat(dbPricingIssue.firstResolvedAt).isNotNull()
        }
    }

    @Test
    fun `falls back to job price when product option price ID is not set`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        val pricingIssueToken = transactor.callPrimary { session ->
            val dbProductUniverseProductOptionPrice = productUniverseProductOptionPricefactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(40),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )

            dbProductUniverseProductOptionPrice.transitionStatus(
                session = session,
                newStatus = ProductUniverseProductOptionPriceStatus.STALE,
                clock = clock,
            )

            dbProductUniverseProductOptionPrice.token
        }

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                retailPriceCents = 1000L,
                currencyCode = "USD",
                brandToken = brandToken,
            ),
        )

        transactor.callPrimary { session ->
            val dbPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            assertThat(dbPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
            assertThat(dbPricingIssue.statusChangedAt).isNotNull()
            assertThat(dbPricingIssue.firstResolvedAt).isNotNull()
        }
    }

    @Test
    fun `leaves row unchanged when product option price ID and job price are not set`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.STALE,
        )

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
            ),
        )

        transactor.callPrimary { session ->
            val dbPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            assertThat(dbPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.STALE)
        }
    }

    @Test
    fun `resolves appealed rows when retail price now conforms`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        val productToken = Token.generate<PRODUCT>()
        val appealedPricingIssueToken = transactor.callPrimary { session ->
            val dbAppealedProductUniverseProductOptionPrice = productUniverseProductOptionPricefactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
            dbAppealedProductUniverseProductOptionPrice.transitionStatus(
                session = session,
                newStatus = ProductUniverseProductOptionPriceStatus.APPEALED,
                clock = clock,
            )

            dbAppealedProductUniverseProductOptionPrice.token
        }

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = findProductOptionPriceId(productOptionToken),
            ),
        )

        transactor.callPrimary { session ->
            val dbAppealedPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, appealedPricingIssueToken)
            assertThat(dbAppealedPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
            assertThat(dbAppealedPricingIssue.statusChangedAt).isNotNull()
            assertThat(dbAppealedPricingIssue.firstResolvedAt).isNotNull()
        }
    }

    @Test
    fun `publishes HIDE when last egregious pending issue is resolved via price correction`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        transactor.callPrimary { session ->
            productUniverseProductOptionPricefactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
            )
        }
        eventBus.clearAllEvents()

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = findProductOptionPriceId(productOptionToken),
            ),
        )

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.type).isEqualTo(MSRP_EGREGIOUS_PRICING_ENFORCEMENT)
        assertThat(event.brandToken).isEqualTo(brandToken)
        assertThat(event.operation).isEqualTo(HIDE)
    }

    @Test
    fun `reopens a resolved egregious row and publishes show banner event when the retail price no longer conforms`() {
        val productOptionToken = createProductOption(retailPriceCents = 2000L)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )
        val readyForActionsAtBefore = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).readyForActionsAt
        }
        eventBus.clearAllEvents()

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = findProductOptionPriceId(productOptionToken),
            ),
        )

        transactor.callPrimary { session ->
            val dbPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            assertThat(dbPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(dbPricingIssue.reopenedAt).isNotNull()
            assertThat(dbPricingIssue.readyForActionsAt).isEqualTo(readyForActionsAtBefore)
        }
        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.type).isEqualTo(MSRP_EGREGIOUS_PRICING_ENFORCEMENT)
        assertThat(event.brandToken).isEqualTo(brandToken)
        assertThat(event.operation).isEqualTo(SHOW)
    }

    @Test
    fun `leaves a resolved row alone once its enforcement deadline has passed`() {
        val productOptionToken = createProductOption(retailPriceCents = 2000L)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            readyForActionsAt = clock.currentDateTime().minusDays(PAST_RESOLUTION_DEADLINE_DAYS),
        )

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = findProductOptionPriceId(productOptionToken),
            ),
        )

        transactor.callPrimary { session ->
            with(ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
                assertThat(reopenedAt).isNull()
            }
        }
    }

    @Test
    fun `reopens a resolved row past its stamped deadline while the open cycle's stored deadline is ahead`() {
        val productOptionToken = createProductOption(retailPriceCents = 2000L)
        val readyForActionsAt = clock.currentDateTime().minusDays(PAST_RESOLUTION_DEADLINE_DAYS)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            readyForActionsAt = readyForActionsAt,
        )
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = readyForActionsAt,
                computedAt = readyForActionsAt,
                actionDeadlineAt = clock.currentDateTime().plusDays(3),
            )
        }

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = findProductOptionPriceId(productOptionToken),
            ),
        )

        transactor.callPrimary { session ->
            with(ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
                assertThat(reopenedAt).isNotNull()
            }
        }
    }

    @Test
    fun `leaves a resolved row alone when the current retail price conforms`() {
        val productOptionToken = createProductOption(retailPriceCents = 1000L)
        val productOptionPriceId = findProductOptionPriceId(productOptionToken)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = productOptionPriceId,
            ),
        )

        transactor.callPrimary { session ->
            with(ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
                assertThat(reopenedAt).isNull()
            }
        }
    }

    @Test
    fun `leaves a rejected row alone when the current retail price does not conform`() {
        val productOptionToken = createProductOption(retailPriceCents = 2000L)
        val productOptionPriceId = findProductOptionPriceId(productOptionToken)
        val pricingIssueToken = createEgregiousIssueInStatus(
            productOptionToken = productOptionToken,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        )

        jobHandler.handle(
            ResolveProductUniverseProductOptionPricesJob(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                productOptionPriceId = productOptionPriceId,
            ),
        )

        transactor.callPrimary { session ->
            val dbPricingIssue = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            assertThat(dbPricingIssue.status).isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
            assertThat(dbPricingIssue.reopenedAt).isNull()
        }
    }

    private fun createProductOption(retailPriceCents: Long): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get()
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = retailPriceCents / 2,
                retailPriceUsdCents = retailPriceCents,
            )
            .build(brand)
            .options
            .single()
            .token!!
            .toToken()
    }

    private fun findProductOptionPriceId(
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Id<DbCatalogProductOptionPrice> = transactor.callPrimaryReadOnly { session ->
        ProductOptionQueries.findByToken(session, productOptionToken).prices.single().id
    }

    private fun createEgregiousIssueInStatus(
        productOptionToken: Token<PRODUCT_OPTION>,
        status: ProductUniverseProductOptionPriceStatus,
        readyForActionsAt: DateTime = clock.currentDateTime(),
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> = transactor.callPrimary { session ->
        val dbProductUniverseProductOptionPrice = productUniverseProductOptionPricefactory.create(
            session = session,
            productOptionToken = productOptionToken,
            productToken = Token.generate<PRODUCT>(),
            brandToken = brandToken,
            referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            pageOptionToken = null,
            canonicalCrawlToken = null,
            capturedAt = readyForActionsAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        dbProductUniverseProductOptionPrice.transitionStatus(
            session = session,
            newStatus = status,
            clock = clock,
        )
        dbProductUniverseProductOptionPrice.token
    }
}

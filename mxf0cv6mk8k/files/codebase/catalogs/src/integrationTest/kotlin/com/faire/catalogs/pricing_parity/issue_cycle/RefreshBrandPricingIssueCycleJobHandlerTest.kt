package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.RefreshBrandPricingIssueCycleJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RefreshBrandPricingIssueCycleJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: RefreshBrandPricingIssueCycleJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
    }

    @Test
    fun `handle opens MSRP enforcement for an egregious pending mispricing issue`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        repeat(2) { productBuilderProvider.get().build(brandToken) }
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = BRAND_WEBSITE,
                issueType = OVERPRICED,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = readyForActionsAt.minusDays(1),
                status = PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }

        val jobRun = handler.handle(RefreshBrandPricingIssueCycleJob(brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!
            with(dbCycle) {
                assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
                assertThat(windowStart).isEqualTo(readyForActionsAt)
                assertThat(windowEnd).isNull()
                assertThat(countAsViolation).isTrue()
            }
        }
    }
}

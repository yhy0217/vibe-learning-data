package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private typealias BackfillParams = InvalidateProductUniverseProductOptionPricesBackfill.Params

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class InvalidateProductUniverseProductOptionPricesBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `marks a matching row as invalid`() {
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
    }

    @Test
    fun `leaves a row with a different source untouched`() {
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `leaves a row with a different issue type untouched`() {
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `leaves a row for a brand outside the list untouched`() {
        val otherBrand = brandBuilderProvider.get().build()
        val priceToken = createRow(
            brandToken = otherBrand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `matches rows across multiple brands in the list`() {
        val otherBrand = brandBuilderProvider.get().build()
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val otherPriceToken = createRow(
            brandToken = otherBrand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token, otherBrand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        assertThat(findStatus(otherPriceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
    }

    @Test
    fun `dry run leaves the row unchanged`() {
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
            dryRun = true,
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `rerun is idempotent and leaves an already invalid row untouched`() {
        val priceToken = createRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )
        runInvalidateBackfill(
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            brandTokens = listOf(brand.token),
        )

        assertThat(findStatus(priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
    }

    private fun createRow(
        brandToken: Token<BRAND>,
        source: ProductUniverseProductOptionPriceSource,
        issueType: ProductUniverseProductOptionPriceIssueType,
        status: ProductUniverseProductOptionPriceStatus,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = status,
            source = source,
            issueType = issueType,
        ).single()
    }

    private fun findStatus(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken).status
        }
    }

    private fun runInvalidateBackfill(
        issueType: ProductUniverseProductOptionPriceIssueType,
        source: ProductUniverseProductOptionPriceSource,
        brandTokens: List<Token<BRAND>>,
        dryRun: Boolean = false,
    ) {
        backfila.runBackfill<InvalidateProductUniverseProductOptionPricesBackfill, BackfillParams>(
            dryRun = dryRun,
            params = BackfillParams(
                issueType = issueType.name,
                source = source.name,
                brandTokens = brandTokens.joinToString(",") { it.id },
            ),
        )
    }
}

package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.CatalogsComponentTestModule
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.yawn.pagination.PaginationResult
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 20

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductUniverseProductOptionPriceQueriesCurrencyFilterTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CatalogsComponentTestModule)
            install(NoopStringTranslatorModule)
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsPricingParityPersistenceModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `paginated product tokens include every currency when no currency is given`() {
        val usdProduct = createIssue(CurrencyUnit.USD)
        val eurProduct = createIssue(CurrencyUnit.EUR)

        val page = listProductTokens(currency = null)

        assertThat(page.results).containsExactlyInAnyOrder(usdProduct, eurProduct)
        assertThat(page.totalResults).isEqualTo(2L)
    }

    @Test
    fun `paginated product tokens and total count only include the given currency`() {
        val usdProducts = List(2) { createIssue(CurrencyUnit.USD) }
        repeat(3) { createIssue(CurrencyUnit.EUR) }

        val firstPage = listProductTokens(currency = CurrencyUnit.USD, pageSize = 1)
        val allUsd = listProductTokens(currency = CurrencyUnit.USD)

        with(firstPage) {
            assertThat(totalResults).isEqualTo(2L)
            assertThat(results).hasSize(1)
        }
        assertThat(allUsd.results).containsExactlyInAnyOrderElementsOf(usdProducts)
    }

    @Test
    fun `product with issues in two currencies returns only the given currency's rows`() {
        val productToken = Token.generate<PRODUCT>()
        val usdOption = Token.generate<PRODUCT_OPTION>()
        val eurOption = Token.generate<PRODUCT_OPTION>()
        createIssue(CurrencyUnit.USD, productToken = productToken, productOptionToken = usdOption)
        createIssue(CurrencyUnit.EUR, productToken = productToken, productOptionToken = eurOption)

        assertThat(listProductTokens(currency = CurrencyUnit.USD).results).containsExactly(productToken)
        assertThat(listProductTokens(currency = CurrencyUnit.EUR).results).containsExactly(productToken)
        assertThat(findOptionTokens(productToken, currency = null)).containsExactlyInAnyOrder(usdOption, eurOption)
        assertThat(findOptionTokens(productToken, currency = CurrencyUnit.USD)).containsExactly(usdOption)
        assertThat(findOptionTokens(productToken, currency = CurrencyUnit.EUR)).containsExactly(eurOption)
    }

    @Test
    fun `currency with no issues returns an empty page`() {
        createIssue(CurrencyUnit.USD)

        val page = listProductTokens(currency = CurrencyUnit.GBP)

        assertThat(page.results).isEmpty()
        assertThat(page.totalResults).isEqualTo(0L)
    }

    private fun listProductTokens(currency: CurrencyUnit?, pageSize: Int = PAGE_SIZE): PaginationResult<Token<PRODUCT>> =
        transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.listDistinctProductTokensByBrandStatusesPaginated(
                session = session,
                brandToken = brandToken,
                capturedAtCutoff = clock.currentDateTime().minusDays(1),
                statuses = listOf(ProductUniverseProductOptionPriceStatus.PENDING),
                pageNumber = 1,
                pageSize = pageSize,
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
                currency = currency,
            )
        }

    private fun findOptionTokens(productToken: Token<PRODUCT>, currency: CurrencyUnit?): List<Token<PRODUCT_OPTION>> =
        transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByBrandTokenAndProductTokens(
                session = session,
                brandToken = brandToken,
                capturedAtCutoff = clock.currentDateTime().minusDays(1),
                statuses = listOf(ProductUniverseProductOptionPriceStatus.PENDING),
                productTokens = listOf(productToken),
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
                currency = currency,
            ).map { it.productOptionToken }
        }

    private fun createIssue(
        currency: CurrencyUnit,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
    ): Token<PRODUCT> {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = currency.code),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }
        return productToken
    }
}

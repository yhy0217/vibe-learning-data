package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.WebBridgeImportJobItemQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductWebBridgeCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductWebBridgeCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class IndexedProductWebBridgeCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductWebBridgeCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var webBridgeCalculator: IndexedProductWebBridgeCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get().setName("Test Product").build(brand).token!!.toToken()
    }

    @Test
    fun `product without web bridge import job has null token`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(webBridgeImportJobToken).isNull()
        }
    }

    @Test
    fun `product with web bridge import job has correct token`() {
        val importJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        createImportJobWithItem(importJobToken, sourceItemId = "test-item-123")

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(webBridgeImportJobToken).isEqualTo(importJobToken.id)
        }
    }

    @Test
    fun `product with multiple web bridge import job items returns first job token found`() {
        val firstImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val secondImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        createImportJobWithItem(firstImportJobToken, sourceItemId = "test-item-first")
        createImportJobWithItem(secondImportJobToken, sourceItemId = "test-item-second")

        val calculatedProduct = calculate()
        assertThat(calculatedProduct.token).isEqualTo(productToken.id)
        // The query returns the first job token found (when multiple exist)
        assertThat(calculatedProduct.webBridgeImportJobToken).isIn(firstImportJobToken.id, secondImportJobToken.id)
    }

    @Test
    fun `web bridge token is from the most recently created import job item`() {
        val olderImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        createImportJobWithItem(olderImportJobToken, sourceItemId = "older-item")

        clock.advance(1000L)

        val newerImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        createImportJobWithItem(newerImportJobToken, sourceItemId = "newer-item")

        assertThat(calculate().webBridgeImportJobToken).isEqualTo(newerImportJobToken.id)
    }

    @Test
    fun `findImportJobTokenByProductTokens returns the import job token per product`() {
        val secondProductToken = productBuilderProvider.get().setName("Second Product").build(brand)
            .token!!.toToken<PRODUCT>()
        val firstImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        createImportJobWithItem(firstImportJobToken, sourceItemId = "first-item")
        val secondImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        serviceEventFixture.createWebBridgeImportJob(
            token = secondImportJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
        )
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>(),
            importJobToken = secondImportJobToken,
            productToken = secondProductToken,
            sourceItemId = "second-item",
        )

        val importJobTokensByProduct = transactor.callPrimaryReadOnly { session ->
            WebBridgeImportJobItemQueries.findImportJobTokenByProductTokens(
                session = session,
                productTokens = listOf(productToken, secondProductToken),
            )
        }

        assertThat(importJobTokensByProduct.getValue(productToken)).isEqualTo(firstImportJobToken)
        assertThat(importJobTokensByProduct.getValue(secondProductToken)).isEqualTo(secondImportJobToken)
    }

    private fun createImportJobWithItem(importJobToken: Token<WEB_BRIDGE_IMPORT_JOB>, sourceItemId: String) {
        serviceEventFixture.createWebBridgeImportJob(
            token = importJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
        )
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>(),
            importJobToken = importJobToken,
            productToken = productToken,
            sourceItemId = sourceItemId,
        )
    }

    private fun calculate(): WebBridgeIndexableUpdateProduct = transactor.callPrimaryReadOnly { session ->
        webBridgeCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
    } as WebBridgeIndexableUpdateProduct
}

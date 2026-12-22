package com.faire.shop_integration.faire.brand.sync.product

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.product.ProductBuilder
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariation
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductTable
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.catalogs.FakeCatalogsServiceClient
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
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class FaireBrandProductPullerComponentTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("faireBrandProductPullerPageSize")
            fun faireBrandProductPullerPageSize(): Long = 10L
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogsServiceClient: FakeCatalogsServiceClient

    @Inject
    private lateinit var faireBrandProductPuller: FaireBrandProductPuller

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `pullProduct pulls a single product successfully`() {
        val product = createTestProduct()

        val pulled = brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProduct(
                brandToken = brandsPosTester.brandToken,
                productToken = product.token,
            )
        }

        assertThat(pulled).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, product.token)

            assertThat(dbProduct.token).isEqualTo(product.token)
            assertThat(dbProduct.brand_token).isEqualTo(brandsPosTester.brandToken)
            assertThat(dbProduct.name).isEqualTo(product.name)
        }
    }

    @Test
    fun `pullProduct returns false if product does not exist and is not pulled`() {
        val productToken = Token.generate<PRODUCT>()

        val pulled = brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProduct(
                brandToken = brandsPosTester.brandToken,
                productToken = productToken,
            )
        }

        assertThat(pulled).isFalse()

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.createYawnCriteria(DbFaireBrandProductTable).rowCount()).isEqualTo(0)
        }
    }

    @Test
    fun `pullProducts with productTokens pulls specific products by token`() {
        val product1 = createTestProduct()
        val product2 = createTestProduct()
        createTestProduct()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                productTokens = setOf(product1.token, product2.token),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProducts = session.createYawnCriteria(DbFaireBrandProductTable) { product ->
                addEq(product.brand_token, brandsPosTester.brandToken)
            }.list()

            assertThat(dbProducts).hasSize(2)
            assertThat(dbProducts.map { it.token }).containsExactlyInAnyOrder(
                product1.token,
                product2.token,
            )
        }
    }

    @Test
    fun `pullProducts stops after API failure`() {
        repeat(15) {
            createTestProduct()
        }

        catalogsServiceClient.failGetProductsOnPageQueue.add(2)

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(brandToken = brandsPosTester.brandToken)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProducts = session.createYawnCriteria(DbFaireBrandProductTable) { product ->
                addEq(product.brand_token, brandsPosTester.brandToken)
            }.rowCount()

            assertThat(dbProducts).isEqualTo(10)
        }
    }

    @Test
    fun `pullProduct write metric for pulled products count`() {
        repeat(5) { createTestProduct() }

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(brandToken = brandsPosTester.brandToken)
        }

        assertThatMetric(SynchronizationMetric)
            .withLabels(
                SynchronizationMetric.Labels.INTEGRATION_TYPE withValue SynchronizationMetric.PosType.FAIRE,
                SynchronizationMetric.Labels.DATA_STREAM withValue SynchronizationMetric.DataStream.PRODUCT,
                SynchronizationMetric.Labels.DIRECTION withValue SynchronizationMetric.Direction.PULL,
                SynchronizationMetric.Labels.ACTION withValue SynchronizationMetric.Action.CREATE_OR_UPDATE,
                SynchronizationMetric.Labels.INTEGRATION_SOURCE withValue PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
                SynchronizationMetric.Labels.API withValue SynchronizationMetric.APIType.REST,
            )
            .hasCountOf(5)
    }

    @Test
    fun `pullProduct creates product option matches for new product options`() {
        val product = createTestProductWithOptions()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(brandToken = brandsPosTester.brandToken)
        }

        val optionTokens = product.optionTokens

        transactor.callPrimaryReadOnly { session ->
            val dbMatchesByOptionToken = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionTokens = optionTokens,
            ).associateBy { it.faire_product_option.token }

            assertThat(dbMatchesByOptionToken.keys).containsExactlyInAnyOrderElementsOf(optionTokens)
            assertThat(dbMatchesByOptionToken.values).allSatisfy { dbBrandProductOptionMatch ->
                assertThat(dbBrandProductOptionMatch.pos_product_option).isNull()
                assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
                assertThat(dbBrandProductOptionMatch.match_source).isNull()
                assertThat(dbBrandProductOptionMatch.brand_link.id).isEqualTo(brandsPosTester.getBrandLinkId())
            }
        }
    }

    @Test
    fun `pullProduct marks product option matches as deleted for deleted product options`() {
        val product = createTestProductWithOptions()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(brandToken = brandsPosTester.brandToken)
        }

        updateProductOptionWithoutReplication(product.optionTokens.first()) { option ->
            option.copy(
                lifecycleState = SOFT_DELETED,
            )
        }

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(brandToken = brandsPosTester.brandToken)
        }

        val optionTokens = product.optionTokens
        val deletedOptionToken = optionTokens.first()
        val undeletedOptionToken = optionTokens.last()

        transactor.callPrimaryReadOnly { session ->
            val dbMatchesByOptionToken = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionTokens = optionTokens,
            ).associateBy { it.faire_product_option.token }

            assertThat(dbMatchesByOptionToken.keys).containsExactlyInAnyOrderElementsOf(optionTokens)

            val dbMatchForDeletedOption = dbMatchesByOptionToken.getValue(deletedOptionToken)
            assertThat(dbMatchForDeletedOption.match_status).isEqualTo(MatchStatus.DELETED)

            val dbMatchForUndeletedOption = dbMatchesByOptionToken.getValue(undeletedOptionToken)
            assertThat(dbMatchForUndeletedOption.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `pullProducts with updatedAtMin filters products correctly`() {
        repeat(3) { createTestProduct() }

        clock.advance(Duration.ofHours(1))
        val updatedAtMin = clock.currentInstant()

        val productsCreatedAfterUpdatedAtMin = (1..2).map {
            createTestProduct().token
        }

        val pulledTokens = mutableSetOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                updatedAtMin = updatedAtMin,
                onPersistedProducts = { persistedProducts ->
                    pulledTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(pulledTokens).containsExactlyInAnyOrderElementsOf(productsCreatedAfterUpdatedAtMin)
    }

    @Test
    fun `pullProducts with specific productTokens filters by token`() {
        val productTokens = (1..4).map {
            createTestProduct().token
        }
        val requestedTokens = productTokens.take(2).toSet()

        val pulledTokens = mutableSetOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                productTokens = requestedTokens,
                onPersistedProducts = { persistedProducts ->
                    pulledTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(pulledTokens).containsExactlyInAnyOrderElementsOf(requestedTokens)
    }

    @Test
    fun `pullProducts pulls deleted products and persist them`() {
        val activeProductToken = createTestProduct().token
        val deletedProductToken = createProductWithoutReplication(lifecycleState = SOFT_DELETED).token!!.toToken<PRODUCT>()

        val pulledTokens = mutableSetOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                onPersistedProducts = { persistedProducts ->
                    pulledTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(pulledTokens).containsExactly(
            activeProductToken,
            deletedProductToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbDeletedProduct = FaireBrandProductQueries.findByToken(session, deletedProductToken)
            assertThat(dbDeletedProduct.lifecycle_state2).isEqualTo(SOFT_DELETED)
        }
    }

    @Test
    fun `pullProducts pulls all products if filter params aren't passed`() {
        val productTokens = (1..5).map {
            createTestProduct().token
        }

        val pulledTokens = mutableSetOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                onPersistedProducts = { persistedProducts ->
                    pulledTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(pulledTokens).containsAll(productTokens)
    }

    @Test
    fun `pullProducts updates products previously pulled`() {
        val p = createProductWithoutReplication { setName("Original Name") }
        val product = TestProductInfo(
            token = p.token!!.toToken(),
            name = p.name!!,
            optionTokens = p.options.map { it.token!!.toToken() },
        )

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                productTokens = setOf(product.token),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.name).isEqualTo("Original Name")
        }

        updateProductWithoutReplication(product.token) { event ->
            event.copy(name = "Updated Name")
        }

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                productTokens = setOf(product.token),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.name).isEqualTo("Updated Name")
        }
    }

    @Test
    fun `pullProducts runAfterEachPage callback is called for each page`() {
        val createdProductTokens = (1..25).map {
            createTestProduct().token
        }
        var pageCount = 0

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                productTokens = createdProductTokens.toSet(),
                runAfterEachPage = { pageCount++ },
            )
        }

        assertThat(pageCount).isEqualTo(4)
    }

    @Test
    fun `pullProducts onPersistedProducts callback is called for all pulled products`() {
        val createdProductTokens = (1..15).map {
            createTestProduct().token
        }
        val persistedProductTokens = mutableListOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                onPersistedProducts = { persistedProducts ->
                    persistedProductTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(persistedProductTokens).containsExactlyInAnyOrderElementsOf(createdProductTokens)
    }

    @Test
    fun `pullProducts handles empty results gracefully`() {
        var pagesCalled = 0
        val persistedProductTokens = mutableListOf<Token<PRODUCT>>()

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            faireBrandProductPuller.pullProducts(
                brandToken = brandsPosTester.brandToken,
                runAfterEachPage = { pagesCalled++ },
                onPersistedProducts = { persistedProducts ->
                    persistedProductTokens.addAll(persistedProducts.map { it.token })
                },
            )
        }

        assertThat(pagesCalled).isEqualTo(1)
        assertThat(persistedProductTokens).isEmpty()
    }

    @Test
    fun `pullProducts doesn't persist products and stops if onPersistedProducts callback throw exceptions`() {
        val createdProductTokens = (1..15).map {
            createTestProduct().token
        }

        var onPersistedCallCount = 0

        brandLinkScoping.inFaireBrandScope(brandsPosTester.brandToken, useReplica = false) {
            assertThatCode {
                faireBrandProductPuller.pullProducts(
                    brandToken = brandsPosTester.brandToken,
                    productTokens = createdProductTokens.toSet(),
                    onPersistedProducts = {
                        if (onPersistedCallCount == 1) {
                            throw RuntimeException("Callback exception")
                        }

                        onPersistedCallCount++
                    },
                )
            }.hasMessageContaining("Callback exception")
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.createYawnCriteria(DbFaireBrandProductTable).rowCount()).isEqualTo(10)
        }
    }

    private data class TestProductInfo(
        val token: Token<PRODUCT>,
        val name: String,
        val optionTokens: List<Token<PRODUCT_OPTION>>,
    )

    private fun createTestProduct(): TestProductInfo {
        val product = createProductWithoutReplication()
        return TestProductInfo(
            token = product.token!!.toToken(),
            name = product.name!!,
            optionTokens = product.options.map { it.token!!.toToken() },
        )
    }

    private fun createTestProductWithOptions(): TestProductInfo {
        val product = createProductWithoutReplication {
            addProductOption(
                productVariants = listOf(ProductVariation(name = "Color", value_ = "Color 1")),
            )
            addProductOption(
                productVariants = listOf(ProductVariation(name = "Color", value_ = "Color 2")),
            )
        }
        return TestProductInfo(
            token = product.token!!.toToken(),
            name = product.name!!,
            optionTokens = product.options.map { it.token!!.toToken() },
        )
    }

    private fun updateProductWithoutReplication(
        productToken: Token<PRODUCT>,
        update: (ProductEvent) -> ProductEvent,
    ) {
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        unlinkBrand(brandLinkToken)
        serviceEventFixture.updateProduct(productToken, update)
        linkBrand(brandLinkToken)
    }

    private fun updateProductOptionWithoutReplication(
        optionToken: Token<PRODUCT_OPTION>,
        update: (ProductOptionEvent) -> ProductOptionEvent,
    ) {
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        unlinkBrand(brandLinkToken)
        serviceEventFixture.updateProductOption(optionToken, update)
        linkBrand(brandLinkToken)
    }

    private fun createProductWithoutReplication(
        lifecycleState: Product.LifecycleState = PUBLISHED,
        builderConfig: ProductBuilder.() -> Unit = {},
    ): Product {
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        unlinkBrand(brandLinkToken)

        val builder = productBuilderProvider.get()
        builder.builderConfig()
        val product = builder
            .setLifecycleState(lifecycleState)
            .build(brandsPosTester.brandToken)

        linkBrand(brandLinkToken)

        return product
    }

    private fun unlinkBrand(brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToUnlinkedState()
            val dbPosLink = dbBrandLink.pos_link
            dbPosLink.moveFromLinkedToLinkingState()
            session.update(dbBrandLink)
            session.update(dbPosLink)
        }
    }

    private fun linkBrand(brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            dbBrandLink.moveToLinkingState()
            val dbPosLink = dbBrandLink.pos_link
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            dbBrandLink.moveToLinkedState()
            session.update(dbBrandLink)
            session.update(dbPosLink)
        }
    }
}

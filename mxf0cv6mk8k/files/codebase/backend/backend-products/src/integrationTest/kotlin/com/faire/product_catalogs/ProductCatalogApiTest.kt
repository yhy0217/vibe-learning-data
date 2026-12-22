package com.faire.product_catalogs

import com.faire.api.isNotFound
import com.faire.catalogs.products.deleteProduct
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_catalogs.persistence.ProductCatalogQueries
import com.faire.product_catalogs.test_rule.ProductCatalogIntegrationTestModule
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.UpdateProductCatalogRequest
import com.faire.proto.video.BrandVideo
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.test_scenario.ProductCatalogApiTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.video.brand.BrandVideoDbSeeder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOG_NAME = "cat1"

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class ProductCatalogApiTest {
    @MiskTestModule
    private val testModule = ProductCatalogIntegrationTestModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioFactory: ProductCatalogApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandVideoDbSeeder: BrandVideoDbSeeder

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: Brand

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        retailerUserTester = testScenario.retailerUserTester
        brandUserTester = testScenario.brandUserTester
        brand = testScenario.brand
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            false,
        )
    }

    @Test
    fun `get catalog returns tiles and records impressions`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        val createdCatalog = createCatalog(
            products = listOf(product1, product2),
            published = true,
        )

        val catalogResponse = retailerUserTester.getProductCatalog(createdCatalog.token!!)

        assertThat(catalogResponse.requestId).isNotNull()

        with(catalogResponse.catalogs.single()) {
            assertThat(requestId).isNotNull()
            assertThat(renderableProductTiles).isEmpty()
            assertThat(productTokenToImpressionIdMap.keys)
                .containsExactlyInAnyOrder(product1.token!!, product2.token!!)
            assertThat(productTiles).extracting<String> { it.product!!.token!! }
                .containsExactlyInAnyOrder(product1.token!!, product2.token!!)
        }

        val legacyImpressions = impressionTester.getProductImpressions()
        assertThat(legacyImpressions)
            .extracting<String> { it.productToken }
            .containsExactlyInAnyOrder(product1.token!!, product2.token!!)
        assertThat(impressionTester.getImpressionRequests().single().path)
            .isEqualTo("/api/product-catalog/${createdCatalog.token!!}/")
    }

    @Test
    fun `get catalog with renderable flag returns renderable tiles and records impressions`() {
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            true,
        )
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)
        val createdCatalog = createCatalog(
            products = listOf(product1, product2),
            published = true,
        )

        val renderedResponse = retailerUserTester.getProductCatalog(createdCatalog.token!!)
        val rendered = renderedResponse.catalogs.single()
        with(rendered) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.metadata!!.productToken })
                .containsExactlyElementsOf(createdCatalog.products.map { it.token })
            assertThat(requestId).isNotBlank()
            assertThat(requestId).isEqualTo(renderedResponse.requestId)
            assertThat(renderableProductTiles.associate { it.metadata!!.productToken to it.metadata!!.loggingMetadata!!.impressionId })
                .containsExactlyInAnyOrderEntriesOf(productTokenToImpressionIdMap)
        }
        val renderedImpressions = impressionTester.getProductImpressions()
        assertThat(renderedImpressions).hasSize(createdCatalog.products.size)
        assertThat(renderedImpressions.associate { it.productToken to it.impressionId })
            .containsExactlyInAnyOrderEntriesOf(rendered.productTokenToImpressionIdMap)
        assertThat(renderedImpressions).allSatisfy { impression ->
            with(impression) {
                assertThat(requestId).isEqualTo(renderedResponse.requestId)
                assertThat(path).isEqualTo("/api/product-catalog/${createdCatalog.token!!}/")
                assertThat(productSurfaceContainer).isNull()
                assertThat(productContainerVariant).isNull()
                assertThat(containerName).isNull()
            }
        }
        val request = impressionTester.getImpressionRequests().single()
        with(request) {
            assertThat(requestId).isEqualTo(renderedResponse.requestId)
            assertThat(path).isEqualTo("/api/product-catalog/${createdCatalog.token!!}/")
        }
    }

    @Test
    fun `maker catalog returns renderable tiles while keeping products`() {
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            true,
        )
        val product = productBuilderProvider.get().build(brand)
        val createdCatalog = createCatalog(products = listOf(product))

        val response = brandUserTester.getProductCatalog(createdCatalog.token!!)

        with(response.catalogs.single()) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.metadata!!.productToken }).containsExactly(product.token)
            assertThat(products.map { it.token }).containsExactly(product.token)
        }
    }

    @Test
    fun `only owning brand can see unpublished catalogs`() {
        val product1 = productBuilderProvider.get().build(brand)
        val createdCatalog = createCatalog(products = listOf(product1))
        val catalogToken = createdCatalog.token!!

        with(createdCatalog) {
            assertThat(token).isNotNull()
            assertThat(name).isEqualTo(CATALOG_NAME)
            assertThat(published).isFalse()
        }

        val otherBrandUserTester = brandUserTesterFactory.signUp(brandBuilderProvider.get().build().token!!)
        assertThatThrownBy { otherBrandUserTester.getProductCatalog(catalogToken) }.isNotFound()
        assertThatThrownBy { retailerUserTester.getProductCatalog(catalogToken) }.isNotFound()
    }

    @Test
    fun `hides published catalog of private brand video from non-owners`() {
        val privateVideo = brandVideoDbSeeder.seed(
            brandToken = brand.token!!.toToken(),
            uploadingUserToken = brandUserTester.userToken.toToken(),
            state = BrandVideo.State.PUBLISHED,
            visibility = BrandVideo.Visibility.PRIVATE,
        )
        val catalogToken = privateVideo.productCatalogToken!!
        val otherBrandUserTester = brandUserTesterFactory.signUp(brandBuilderProvider.get().build().token!!)

        assertThat(brandUserTester.getProductCatalog(catalogToken).catalogs.single().token)
            .isEqualTo(catalogToken)
        assertThatThrownBy { retailerUserTester.getProductCatalog(catalogToken) }.isNotFound()
        assertThatThrownBy { otherBrandUserTester.getProductCatalog(catalogToken) }.isNotFound()
    }

    @Test
    @RunJobs
    fun `deleted products get removed from a catalog asynchronously`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)
        val createdCatalog = createCatalog(products = listOf(product1, product2))
        val catalogToken = createdCatalog.token!!

        assertThat(createdCatalog.products.map { it.token }).containsExactly(product1.token, product2.token)

        serviceEventFixture.deleteProduct(product2.brandToken!!.toToken(), product2.token!!.toToken())

        val catalogResponse = brandUserTester.getProductCatalog(catalogToken)
        assertThat(catalogResponse.requestId).isNotNull()

        val gotCatalog = catalogResponse.catalogs.single()
        with(gotCatalog) {
            assertThat(products.map { it.token }).containsExactly(product1.token)
            assertThat(requestId).isNotNull()
            assertThat(productTokenToImpressionIdMap).hasSize(1)
            assertThat(productTokenToImpressionIdMap.values).allMatch { it != null }
        }

        val productImpressions = impressionTester.getProductImpressions()
        with(productImpressions) {
            assertThat(this).allMatch { it.requestId == gotCatalog.requestId }
            assertThat(this).allMatch { it.path == "/api/product-catalog/$catalogToken/" }
            assertThat(this.map { it.productToken to it.impressionId }).isEqualTo(
                gotCatalog.products.map { it.token!! to gotCatalog.productTokenToImpressionIdMap[it.token] },
            )
        }

        transactor.callPrimary { session ->
            val catalog = ProductCatalogQueries.findByToken(session, catalogToken)
            assertThat(catalog.products.single().token.id).isEqualTo(product1.token)
        }
    }

    private fun createCatalog(
        products: List<Product>,
        published: Boolean? = null,
    ): ProductCatalog {
        return brandUserTester.createProductCatalog(
            UpdateProductCatalogRequest(
                catalog = ProductCatalog(
                    published = published,
                    name = CATALOG_NAME,
                    products = products,
                ),
            ),
        ).catalogs.single()
    }
}

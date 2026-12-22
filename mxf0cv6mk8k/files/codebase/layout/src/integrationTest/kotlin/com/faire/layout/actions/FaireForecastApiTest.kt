package com.faire.layout.actions

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.common.TokenType.TREND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.trends.FaireForecastApi
import com.faire.layout.persistence.DbFaireForecast
import com.faire.layout.persistence.DbTrend
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202
import com.faire.proto.data.TrendProduct
import com.faire.proto.languages.Language
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class FaireForecastApiTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var faireForecastApi: FaireForecastApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    @Inject
    private lateinit var dbFaireForecastFactory: DbFaireForecast.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202, false)
    }

    @Test
    fun `getForecast returns LeanProductTiles for products in trends`() {
        // Create brand and products
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product One",
        )
        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product Two",
        )

        // Create trends with products
        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend",
                description = "A test trend with products",
                isActive = true,
                products = listOf(
                    TrendProduct(productToken = product1.token.id),
                    TrendProduct(productToken = product2.token.id),
                ),
            )
        }

        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend))
        }

        // Call the API
        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        // Verify the response
        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.edition).isEqualTo(edition)
        assertThat(response.forecast!!.token).isEqualTo(forecastToken.id)
        assertThat(response.forecast!!.trends).hasSize(1)

        val trend = response.forecast!!.trends.first()
        assertThat(trend.products).hasSize(2)

        // Verify that LeanProductTiles are populated
        val productTiles = trend.products.mapNotNull { it.product }
        assertThat(productTiles).hasSize(2)

        // Verify product details
        val productNames = productTiles.map { it.product?.name }
        assertThat(productNames).containsExactlyInAnyOrder("Product One", "Product Two")

        // Verify brands are included
        val brandTokens = productTiles.map { it.product?.brandToken }
        assertThat(brandTokens).allMatch { it == brand.token.id }
        assertThat(trend.products).allMatch { it.renderableProduct == null }

        // Verify impression logging
        val impressionRequests = impressionTester.getImpressionRequests()
        assertThat(impressionRequests).hasSize(1)
        assertThat(impressionRequests.first().path).isEqualTo("/api/faire-forecasts/$edition")

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(2)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.productToken).isIn(product1.token.id, product2.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.impressionId).isNotNull()
            assertThat(impression.productSurfaceContainer).isEqualTo(ProductSurfaceContainer.FAIRE_FORECAST_PAGE_PRODUCTS)
        }
    }

    @Test
    fun `getForecast with multiple trends returns LeanProductTiles for all products`() {
        // Create brand and products
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product One",
        )
        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product Two",
        )
        val product3 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product Three",
        )

        // Create multiple trends with different products
        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trend1Id = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend 1",
                description = "First test trend",
                isActive = true,
                products = listOf(
                    TrendProduct(productToken = product1.token.id),
                ),
            )
        }

        val trend2Id = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend 2",
                description = "Second test trend",
                isActive = true,
                products = listOf(
                    TrendProduct(productToken = product2.token.id),
                    TrendProduct(productToken = product3.token.id),
                ),
            )
        }

        transactor.callPrimary { session ->
            val trend1 = session.get(DbTrend::class.java, trend1Id)!!
            val trend2 = session.get(DbTrend::class.java, trend2Id)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend1, trend2))
        }

        // Call the API
        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        // Verify the response
        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.trends).hasSize(2)

        // Verify first trend has 1 product with LeanProductTile
        val trend1 = response.forecast!!.trends[0]
        assertThat(trend1.products).hasSize(1)
        assertThat(trend1.products.first().product).isNotNull()
        assertThat(trend1.products.first().product!!.product?.name).isEqualTo("Product One")

        // Verify second trend has 2 products with LeanProductTiles
        val trend2 = response.forecast!!.trends[1]
        assertThat(trend2.products).hasSize(2)
        assertThat(trend2.products).allMatch { it.product != null }
        val trend2ProductNames = trend2.products.map { it.product!!.product?.name }
        assertThat(trend2ProductNames).containsExactlyInAnyOrder("Product Two", "Product Three")

        // Verify impression logging for all products
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(3)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.productToken).isIn(product1.token.id, product2.token.id, product3.token.id)
            assertThat(impression.productSurfaceContainer).isEqualTo(ProductSurfaceContainer.FAIRE_FORECAST_PAGE_PRODUCTS)
        }
    }

    @Test
    fun `getForecast returns renderable products alongside legacy products for retailers when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202, true)
        val products = createForecastWithProducts(edition = "2025", productCount = 2)

        val response = retailerUser.inSession {
            faireForecastApi.getForecast("2025")
        }

        val trendProducts = response.forecast!!.trends.single().products
        assertThat(trendProducts.map { it.renderableProduct?.metadata?.productToken })
            .containsExactlyElementsOf(products.map { it.token.id })
        assertThat(trendProducts.map { it.product?.product?.token })
            .containsExactlyElementsOf(products.map { it.token.id })
        assertThat(impressionTester.getProductImpressions()).hasSize(2)
    }

    @Test
    fun `getForecast returns renderable products alongside legacy products for logged-out visitors when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202, true)
        val products = createForecastWithProducts(edition = "2025", productCount = 2)

        val response = anonymousUserTesterFactory.create().inSession {
            faireForecastApi.getForecast("2025")
        }

        val trendProducts = response.forecast!!.trends.single().products
        assertThat(trendProducts.map { it.renderableProduct?.metadata?.productToken })
            .containsExactlyElementsOf(products.map { it.token.id })
        assertThat(trendProducts.map { it.product?.product?.token })
            .containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `getForecast returns renderable products alongside legacy products for brands even when the setting is off`() {
        val products = createForecastWithProducts(edition = "2025", productCount = 1)

        val response = brandUserTesterFactory.create(products.single().brandToken)
            .action<FaireForecastApi>()
            .getForecast("2025")

        val trendProduct = response.forecast!!.trends.single().products.single()
        assertThat(trendProduct.product?.product?.token).isEqualTo(products.single().token.id)
        assertThat(trendProduct.renderableProduct).isNotNull()
    }

    @Test
    fun `getForecast returns only legacy products when the renderable tile setting is off`() {
        val products = createForecastWithProducts(edition = "2025", productCount = 1)

        val response = retailerUser.inSession {
            faireForecastApi.getForecast("2025")
        }

        val trendProduct = response.forecast!!.trends.single().products.single()
        assertThat(trendProduct.product?.product?.token).isEqualTo(products.single().token.id)
        assertThat(trendProduct.renderableProduct).isNull()
    }

    @Test
    fun `getForecast with no products returns empty trend products`() {
        // Create a trend without products
        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend Without Products",
                description = "A test trend with no products",
                isActive = true,
                products = listOf(),
            )
        }

        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend))
        }

        // Call the API
        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        // Verify the response
        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.trends).hasSize(1)
        assertThat(response.forecast!!.trends.first().products).isEmpty()

        // Verify no product impressions are logged
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isEmpty()
    }

    @Test
    fun `getForecast maintains product order within trends`() {
        // Create brand and products
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "First Product",
        )
        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Second Product",
        )
        val product3 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Third Product",
        )

        // Create trend with products in specific order
        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend",
                description = "A test trend with ordered products",
                isActive = true,
                products = listOf(
                    TrendProduct(productToken = product1.token.id),
                    TrendProduct(productToken = product2.token.id),
                    TrendProduct(productToken = product3.token.id),
                ),
            )
        }

        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend))
        }

        // Call the API
        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        // Verify the product order is maintained
        val trend = response.forecast!!.trends.first()
        assertThat(trend.products).hasSize(3)

        val productNames = trend.products.map { it.product?.product?.name }
        assertThat(productNames).containsExactly("First Product", "Second Product", "Third Product")
    }

    @Test
    fun `getForecast returns french edition internally with french locale`() {
        val edition = "2025"
        val expectedEdition = "2025_fr"

        transactor.callPrimary { session ->
            createFaireForecastWithTrends(session, Token.generate<FAIRE_FORECAST>(), expectedEdition, listOf())
        }

        val retailer = retailerUserTesterFactory.create(language = Language.FRA)
        val response = retailer.inSession {
            faireForecastApi.getForecast(edition)
        }

        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.edition).isEqualTo(expectedEdition)
    }

    @Test
    fun `getForecast returns german edition internally with german locale`() {
        val edition = "2025"
        val expectedEdition = "2025_de"

        transactor.callPrimary { session ->
            createFaireForecastWithTrends(session, Token.generate<FAIRE_FORECAST>(), expectedEdition, listOf())
        }

        val retailer = retailerUserTesterFactory.create(language = Language.DEU)
        val response = retailer.inSession {
            faireForecastApi.getForecast(edition)
        }

        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.edition).isEqualTo(expectedEdition)
    }

    @Test
    fun `getForecast falls back to english edition as default when locale is neither french or german`() {
        val edition = "2025"
        val expectedEdition = "2025"

        transactor.callPrimary { session ->
            createFaireForecastWithTrends(session, Token.generate<FAIRE_FORECAST>(), expectedEdition, listOf())
        }

        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        assertThat(response.forecast).isNotNull()
        assertThat(response.forecast!!.edition).isEqualTo(expectedEdition)
    }

    @Test
    fun `getForecast returns requestId when products are present`() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Product One",
        )

        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend",
                description = "A test trend with a product",
                isActive = true,
                products = listOf(
                    TrendProduct(productToken = product.token.id),
                ),
            )
        }

        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend))
        }

        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        assertThat(response.requestId).isNotNull()
        assertThat(response.requestId).isNotEmpty()
    }

    @Test
    fun `getForecast returns null requestId when no products are present`() {
        val edition = "2025"
        val forecastToken = Token.generate<FAIRE_FORECAST>()

        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend Without Products",
                description = "A test trend with no products",
                isActive = true,
                products = listOf(),
            )
        }

        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, forecastToken, edition, listOf(trend))
        }

        val response = retailerUser.inSession {
            faireForecastApi.getForecast(edition)
        }

        assertThat(response.requestId).isNull()
    }

    private fun createForecastWithProducts(edition: String, productCount: Int): List<ProductEvent> {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val products = (1..productCount).map {
            testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Product $it")
        }
        val trendId = transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = Token.generate<TREND>(),
                title = "Test Trend",
                description = "A test trend with products",
                isActive = true,
                products = products.map { TrendProduct(productToken = it.token.id) },
            )
        }
        transactor.callPrimary { session ->
            val trend = session.get(DbTrend::class.java, trendId)!!
            createFaireForecastWithTrends(session, Token.generate<FAIRE_FORECAST>(), edition, listOf(trend))
        }
        return products
    }

    private fun createFaireForecastWithTrends(
        session: WriteSession,
        forecastToken: Token<FAIRE_FORECAST>,
        edition: String,
        trends: List<DbTrend>,
    ): Id<DbFaireForecast> {
        return dbFaireForecastFactory.create(
            session = session,
            token = forecastToken,
            title = "Test Forecast",
            edition = edition,
            forecastDescription = "The latest in Faire Trends",
            forecastBody = "Lorem Ipsum",
            trends = trends,
        )
    }
}

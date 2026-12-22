package com.faire.layout_compiler.product_tiles.adapters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.Clock
import com.faire.layout.LayoutConfigKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileData
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val FILTERED_OUT_MESSAGE = "Too many products were filtered out"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@ExtendWith(TestMetricsExtension::class)
internal class LayoutProductTileDataWithBrandsProducerTest {
    private val configVars = mockk<ConfigVars>()
    private val producer = LayoutProductTileDataWithBrandsProducer(ProductTilesFilteredOutMonitor(configVars))

    @BeforeEach
    fun setup() {
        val logWatchers = setOf(
            TestWarningAppender.getFactory(),
        )
        Logger.setInstances(FakeEnv(Env.TEST), Clock(), null, logWatchers, null)
        ProductTilesFilteredOutMonitor.clearThrottlers()
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
        ProductTilesFilteredOutMonitor.clearThrottlers()
    }

    @Test
    fun `records zero percent when no products are filtered out`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val productTiles = listOf(
            ProductTileData(product = ProductTileData.Product(token = productTokens[0].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[1].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[2].id)),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            brands,
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.HOMEPAGE)
            .hasSumValueOf(0.0)
    }

    @Test
    fun `records metric when products are filtered out`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val productTiles = listOf(
            ProductTileData(product = ProductTileData.Product(token = productTokens[0].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[1].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[2].id)),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            brands,
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(25.0)
    }

    @Test
    fun `does not double count a product that appears in multiple request scopes`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        // A product can be featured in more than one carousel/scope (e.g. both bestsellers and
        // new arrivals), so it can appear in multiple LegacyRenderingConfig buckets without anything having
        // been "un-filtered".
        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(
                mapOf(
                    LegacyRenderingConfig.DISCOVER_BESTSELLERS_FOCUS to listOf(ProductTileData(product = ProductTileData.Product(token = productTokens[0].id))),
                    LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS to listOf(ProductTileData(product = ProductTileData.Product(token = productTokens[0].id))),
                ),
            ),
            brands,
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(50.0)
    }

    @Test
    fun `records zero percent when a search product appears as both an ad and an organic result`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val adAndOrganicProductToken = Token.generate<PRODUCT>()
        val organicProductToken = Token.generate<PRODUCT>()
        val productTokens = listOf(adAndOrganicProductToken, organicProductToken, adAndOrganicProductToken)
        val productTiles = productTokens.map { ProductTileData(product = ProductTileData.Product(token = it.id)) }
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        val result = producer.produce(
            originalProductTokens = productTokens,
            visibleProductTileData = VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            leanProductTileBrands = brands,
            displayPage = ComponentDisplayPage.SEARCH_PAGE,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.SEARCH_PAGE)
            .hasSumValueOf(0.0)
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message == FILTERED_OUT_MESSAGE }).isNull()
        assertThat(result.products[LegacyRenderingConfig.DISCOVER]).containsExactlyElementsOf(productTiles)
    }

    @Test
    fun `records metric and log warning when more than default threshold percent of products are filtered out`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val productTiles = listOf(
            ProductTileData(product = ProductTileData.Product(token = productTokens[0].id)),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            brands,
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(75.0)

        val warningLog = TestWarningAppender.takeLastEntryContaining { it.message == FILTERED_OUT_MESSAGE }
        assertThat(warningLog).isNotNull()
        assertThat(warningLog!!.metadata[CustomLogDetails.key("threshold")]).isEqualTo(60.0)
        assertThat(warningLog.metadata[CustomLogDetails.key("originalCount")]).isEqualTo(4)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredCount")]).isEqualTo(1)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutCount")]).isEqualTo(3)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutPercentage")]).isEqualTo(75.0)
    }

    @Test
    fun `records metric and log warning when more than search threshold percent of products are filtered out`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val productTiles = listOf(
            ProductTileData(product = ProductTileData.Product(token = productTokens[0].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[1].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[2].id)),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            brands,
            displayPage = ComponentDisplayPage.SEARCH_PAGE,
        )

        val warningLog = TestWarningAppender.takeLastEntryContaining { it.message == FILTERED_OUT_MESSAGE }
        assertThat(warningLog).isNotNull()
        assertThat(warningLog!!.metadata[CustomLogDetails.key("threshold")]).isEqualTo(1.0)
        assertThat(warningLog.metadata[CustomLogDetails.key("displayPage")]).isEqualTo("SEARCH_PAGE")
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutPercentage")]).isEqualTo(25.0)
    }

    @Test
    fun `records metric and log warning when more than find similar threshold percent of products are filtered out`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0

        val productTokens = listOf(
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
            Token.generate<PRODUCT>(),
        )
        val productTiles = listOf(
            ProductTileData(product = ProductTileData.Product(token = productTokens[0].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[1].id)),
            ProductTileData(product = ProductTileData.Product(token = productTokens[2].id)),
        )
        val brands = mapOf<Token<BRAND>, LeanProductTile.Brand>()

        producer.produce(
            productTokens,
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            brands,
            displayPage = ComponentDisplayPage.FIND_SIMILAR_PAGE,
        )

        val warningLog = TestWarningAppender.takeLastEntryContaining { it.message == FILTERED_OUT_MESSAGE }
        assertThat(warningLog).isNotNull()
        assertThat(warningLog!!.metadata[CustomLogDetails.key("threshold")]).isEqualTo(1.0)
        assertThat(warningLog.metadata[CustomLogDetails.key("displayPage")]).isEqualTo("FIND_SIMILAR_PAGE")
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutPercentage")]).isEqualTo(25.0)
    }

    @Test
    fun `returns visible product tiles and brands keyed by brand token id`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0

        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val brand = LeanProductTile.Brand(token = brandToken.id, name = "Brand")
        val productTiles = listOf(ProductTileData(product = ProductTileData.Product(token = productToken.id)))

        val result = producer.produce(
            listOf(productToken),
            VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to productTiles)),
            mapOf(brandToken to brand),
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )

        assertThat(result).isEqualTo(
            ProductTileDataWithBrands(
                products = mapOf(LegacyRenderingConfig.DISCOVER to productTiles),
                brands = mapOf(brandToken.id to brand),
            ),
        )
    }
}

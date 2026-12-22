package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.FakeRetailerSessionData
import com.faire.enrichment.products.PreserveHeroOptionOnPdpResolver
import com.faire.enrichment.products.producers.metrics.PreserveHeroOptionMetric
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.product_tiles.ProductTileSetting
import com.faire.product_tiles.ProductTileSetting.PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.FakeSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val SURFACE_CONTAINER = ProductSurfaceContainer.HOME_FEED
private val HERO = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_hero")
private val OTHER = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_other")

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class HomeAndCategoryHeroOptionOnPdpApplierTest {
    private val settings = FakeSettings.create(definitions = setOf(ProductTileSetting))
    private val applier = HomeAndCategoryHeroOptionOnPdpApplier(
        settings = settings,
        preserveHeroOptionOnPdpResolver = PreserveHeroOptionOnPdpResolver(),
    )
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = "r_test".toToken())

    private val matchingOption = Token.generate<PRODUCT_OPTION>()
    private val otherOption = Token.generate<PRODUCT_OPTION>()
    private val matchingOptionImage = ProductTileData.OptionImage(matchingOption.id, HERO)
    private val otherOptionImage = ProductTileData.OptionImage(otherOption.id, OTHER)

    @Test
    fun `treatment passes the matched hero option on and assigns on click`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)

        val result = applyTo(tile(hero = HERO))

        assertThat(result.selectedProductOptionToken).isEqualTo(matchingOption.id)
        assertThat(result.settingsToAssignOnClick)
            .containsExactly(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217.name)
        assertRecordedOnce(applied = true)
    }

    @Test
    fun `control assigns on click but leaves the selected option unset`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, false)

        val result = applyTo(tile(hero = HERO))

        assertThat(result.selectedProductOptionToken).isNull()
        assertThat(result.settingsToAssignOnClick)
            .containsExactly(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217.name)
        assertRecordedOnce(applied = true)
    }

    @Test
    fun `existing click assignments are kept`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)

        val result = applyTo(tile(hero = HERO).copy(settingsToAssignOnClick = listOf("OTHER_SETTING")))

        assertThat(result.settingsToAssignOnClick)
            .containsExactly("OTHER_SETTING", PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217.name)
    }

    @Test
    fun `a hero that matches no option is left unchanged but the outcome is recorded`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)
        val tile = tile(hero = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_none"))

        assertThat(applyTo(tile)).isEqualTo(tile)
        assertRecordedOnce(applied = false)
    }

    @Test
    fun `a single-option product is left unchanged but the outcome is recorded`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)
        val tile = tile(hero = HERO, optionImages = listOf(matchingOptionImage))

        assertThat(applyTo(tile)).isEqualTo(tile)
        assertRecordedOnce(applied = false)
    }

    @Test
    fun `a tile that already has a default option is neither changed nor counted`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)
        val tile = tile(hero = HERO).copy(selectedProductOptionToken = otherOption.id)

        assertThat(applyTo(tile)).isEqualTo(tile)
        assertNothingRecorded()
    }

    @Test
    fun `a swatch option wins over another option that shares the hero image`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)
        val swatchOption = ProductTileData.OptionImage("po_swatch", HERO)

        val result = applyTo(tile(hero = HERO).copy(swatchOptionImages = listOf(swatchOption)))

        assertThat(result.selectedProductOptionToken).isEqualTo(swatchOption.optionToken)
    }

    @Test
    fun `the hero matches an option by image token when urls differ`() {
        settings.writeSingleValue(PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217, true)
        val hero = ProductTileData.Image(token = "i_shared", url = "https://cdn.faire.com/products/images/a")
        val option = ProductTileData.OptionImage(
            optionToken = matchingOption.id,
            image = ProductTileData.Image(token = "i_shared", url = "https://cdn.faire.com/products/images/b"),
        )

        val result = applyTo(tile(hero = hero, optionImages = listOf(otherOptionImage, option)))

        assertThat(result.selectedProductOptionToken).isEqualTo(matchingOption.id)
    }

    private fun tile(
        hero: ProductTileData.Image,
        optionImages: List<ProductTileData.OptionImage> = listOf(otherOptionImage, matchingOptionImage),
    ): ProductTileData = ProductTileData(
        product = ProductTileData.Product(token = Token.generate<PRODUCT>().id),
        bestImage = hero,
        optionImages = optionImages,
    )

    private fun applyTo(tile: ProductTileData): ProductTileData =
        applier.apply(
            tiles = listOf(tile),
            retailerSessionData = retailerSessionData,
            container = SURFACE_CONTAINER,
        ).single()

    private fun assertRecordedOnce(applied: Boolean) {
        assertThatMetric(PreserveHeroOptionMetric)
            .withLabels(
                PreserveHeroOptionMetric.Labels.CONTAINER withValue SURFACE_CONTAINER,
                PreserveHeroOptionMetric.Labels.APPLIED withValue applied,
            )
            .hasCountOf(1)
    }

    private fun assertNothingRecorded() {
        assertThatMetric(PreserveHeroOptionMetric)
            .withLabels(
                PreserveHeroOptionMetric.Labels.CONTAINER.withAnyValue,
                PreserveHeroOptionMetric.Labels.APPLIED.withAnyValue,
            )
            .recordedNoMetrics()
    }
}

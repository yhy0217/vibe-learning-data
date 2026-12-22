package com.faire.layout.browse.utils

import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.browse.algotorial.structures.configurations.PlatformColorConfiguration
import com.faire.browse.algotorial.util.HexColor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.browse.utils.BrowseComponentTextResolver.defaultOnClickEventName
import com.faire.layout.browse.utils.BrowseComponentTextResolver.resolve
import com.faire.layout.browse.utils.BrowseComponentTextResolver.resolveOnClickEventName
import com.faire.proto.data.LayoutElement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseComponentTextResolverTest {
    private val translate: (String) -> String = { key -> "translated:$key" }

    @Test
    fun `falls back to the provided defaults when there is no component configuration`() {
        val resolved = resolve(
            componentConfiguration = null,
            platform = LayoutElement.Platform.APP,
            fallbackMainText = "fallback main text",
            fallbackMainTextColor = "#333333",
            fallbackDescriptionText = "fallback description",
            fallbackDescriptionTextColor = "#111111",
            translate = translate,
        )

        assertThat(resolved).isEqualTo(
            BrowseComponentTextResolver.ResolvedText(
                mainText = "fallback main text",
                mainTextColor = "#333333",
                descriptionText = "fallback description",
                descriptionTextColor = "#111111",
            ),
        )
    }

    @Test
    fun `resolves translated main and description text when configured`() {
        val componentConfiguration = ComponentConfiguration(
            mainTextTranslationString = "categories.sale",
            descriptionTextTranslationString = "sale_category.subheader.flash_sales_power_user",
        )

        val resolved = resolve(
            componentConfiguration = componentConfiguration,
            platform = LayoutElement.Platform.APP,
            fallbackMainText = null,
            fallbackMainTextColor = "#333333",
            fallbackDescriptionText = null,
            fallbackDescriptionTextColor = null,
            translate = translate,
        )

        assertThat(resolved.mainText).isEqualTo("translated:categories.sale")
        assertThat(resolved.descriptionText).isEqualTo("translated:sale_category.subheader.flash_sales_power_user")
    }

    @Test
    fun `resolves main text color for the given platform`() {
        val componentConfiguration = ComponentConfiguration(
            mainTextColor = PlatformColorConfiguration(
                platformToColor = mapOf(LayoutElement.Platform.APP to HexColor("#ffffff")),
            ),
        )

        val resolved = resolve(
            componentConfiguration = componentConfiguration,
            platform = LayoutElement.Platform.APP,
            fallbackMainText = null,
            fallbackMainTextColor = "#333333",
            fallbackDescriptionText = null,
            fallbackDescriptionTextColor = null,
            translate = translate,
        )

        assertThat(resolved.mainTextColor).isEqualTo("#ffffff")
    }

    @Test
    fun `falls back to the default main text color when platform is null`() {
        val componentConfiguration = ComponentConfiguration(
            mainTextColor = PlatformColorConfiguration(defaultColor = HexColor("#ffffff")),
        )

        val resolved = resolve(
            componentConfiguration = componentConfiguration,
            platform = null,
            fallbackMainText = null,
            fallbackMainTextColor = "#333333",
            fallbackDescriptionText = null,
            fallbackDescriptionTextColor = null,
            translate = translate,
        )

        assertThat(resolved.mainTextColor).isEqualTo("#333333")
    }

    @Test
    fun `resolves description text color when configured`() {
        val componentConfiguration = ComponentConfiguration(descriptionTextColor = HexColor("#111111"))

        val resolved = resolve(
            componentConfiguration = componentConfiguration,
            platform = LayoutElement.Platform.APP,
            fallbackMainText = null,
            fallbackMainTextColor = "#333333",
            fallbackDescriptionText = null,
            fallbackDescriptionTextColor = null,
            translate = translate,
        )

        assertThat(resolved.descriptionTextColor).isEqualTo("#111111")
    }

    @Test
    fun `resolveOnClickEventName falls back to the default when not configured`() {
        val onClickEventName = resolveOnClickEventName(
            componentConfiguration = ComponentConfiguration(),
            defaultOnClickEventName = "default_on_click_event_name",
        )

        assertThat(onClickEventName).isEqualTo("default_on_click_event_name")
    }

    @Test
    fun `resolveOnClickEventName uses the configured override when present`() {
        val onClickEventName = resolveOnClickEventName(
            componentConfiguration = ComponentConfiguration(onClickEventName = "custom_event_name"),
            defaultOnClickEventName = "default_on_click_event_name",
        )

        assertThat(onClickEventName).isEqualTo("custom_event_name")
    }

    @Test
    fun `defaultOnClickEventName joins the snake-cased identifier, path, and platform`() {
        val onClickEventName = defaultOnClickEventName(
            componentIdentifier = "BrowseMobileSimpleTextBannerRecommender",
            pathIdentifier = "sale",
            platform = LayoutElement.Platform.APP,
        )

        assertThat(onClickEventName).isEqualTo("browse_mobile_simple_text_banner_recommender_sale_app")
    }

    @Test
    fun `defaultOnClickEventName tolerates a null identifier or platform`() {
        val onClickEventName = defaultOnClickEventName(
            componentIdentifier = null,
            pathIdentifier = "sale",
            platform = null,
        )

        assertThat(onClickEventName).isEqualTo("null_sale_null")
    }
}

package com.faire.layout.home_feed

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ComponentContainerData
import com.faire.layout.home_feed.SDUIStoresLikeYoursBannerComponentFactory.VariantSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentContainerStyleSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.VerticalSpacing
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.StoresLikeYoursBannerComponent
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.logging.ProductSurfaceContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class SDUIStoresLikeYoursBannerComponentFactoryTest {
    @Test
    fun `builds signal chips variant with chips, default background color, and logging metadata`() {
        val tiles = List(6) { index ->
            Tile(loggingData = TileLoggingData(instanceIdentifier = "tile-$index"))
        }
        val ctaOnClick = listOf(
            Action(navigate = NavigateAction(link = "/stores-like-yours")),
            Action(logEvent = LoggingAction(eventName = "stores_like_yours_banner_cta_click")),
        )
        val onViewActions = listOf(
            Action(assignSetting = AssignSettingAction(settingName = "STORES_LIKE_YOURS_XP_261126")),
        )
        val containerData = ComponentContainerData.ProductContainerData(
            productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
            productContainerVariant = null,
        )

        val component = SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
            title = "Picked for stores like yours",
            ctaLabel = "Explore your hub",
            ctaOnClick = ctaOnClick,
            tiles = tiles,
            variant = VariantSpec.SignalChips(
                label = "Matched to your store:",
                chips = listOf("Boutique", "Organic", "Pacific Northwest"),
            ),
            requestId = "req-123",
            styleSpec = ComponentContainerStyleSpec(
                verticalSpacing = VerticalSpacing.SimpleSpacing(
                    topSpacing = Spacing.R,
                    bottomSpacing = Spacing.R,
                ),
            ),
            componentContainerData = containerData,
            onView = onViewActions,
        )

        assertThat(component).isNotNull()
        with(component!!) {
            assertThat(id).isNotBlank()
            assertThat(this.onView).isEqualTo(onViewActions)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(style?.topSpacing).isEqualTo(Spacing.R)
            assertThat(style?.bottomSpacing).isEqualTo(Spacing.R)

            val logging = loggingData!!
            assertThat(logging.componentName).isEqualTo(SDUIStoresLikeYoursBannerComponentFactory.COMPONENT_NAME)
            assertThat(logging.componentType).isEqualTo(StoresLikeYoursBannerComponent::class.java.name)
            assertThat(logging.requestId).isEqualTo("req-123")
            assertThat(logging.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.HOME_FEED)

            val banner = storesLikeYoursBannerComponent!!
            assertThat(banner.title).isEqualTo("Picked for stores like yours")
            assertThat(banner.ctaLabel).isEqualTo("Explore your hub")
            assertThat(banner.ctaOnClick).isEqualTo(ctaOnClick)
            assertThat(banner.tiles).isEqualTo(tiles)
            assertThat(banner.backgroundColor).isNull()
            assertThat(banner.matchedCopy).isNull()
            assertThat(banner.signalChips).isEqualTo(
                StoresLikeYoursBannerComponent.SignalChips(
                    label = "Matched to your store:",
                    chips = listOf(
                        StoresLikeYoursBannerComponent.SignalChip(label = "Boutique"),
                        StoresLikeYoursBannerComponent.SignalChip(label = "Organic"),
                        StoresLikeYoursBannerComponent.SignalChip(label = "Pacific Northwest"),
                    ),
                ),
            )
        }
    }

    @Test
    fun `omits signal chips label when chips list is empty`() {
        val component = SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
            title = "Picked for stores like yours",
            ctaLabel = "Explore your hub",
            ctaOnClick = listOf(Action(navigate = NavigateAction(link = "/stores-like-yours"))),
            tiles = listOf(Tile(loggingData = TileLoggingData(instanceIdentifier = "tile-0"))),
            variant = VariantSpec.SignalChips(
                label = "Matched to your store:",
                chips = listOf(),
            ),
            requestId = "req-empty-chips",
        )

        val signalChips = component!!.storesLikeYoursBannerComponent!!.signalChips!!
        assertThat(signalChips.label).isNull()
        assertThat(signalChips.chips).isEmpty()
    }

    @Test
    fun `builds matched copy variant with eyebrow and body`() {
        val tiles = listOf(Tile(loggingData = TileLoggingData(instanceIdentifier = "tile-0")))

        val component = SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
            title = "Trending in gift shops like yours",
            ctaLabel = "See all picks",
            ctaOnClick = listOf(Action(navigate = NavigateAction(link = "/stores-like-yours"))),
            tiles = tiles,
            variant = VariantSpec.MatchedCopy(
                eyebrow = "BASED ON YOUR STORE PROFILE",
                body = "Curated from independent gift & home retailers with similar aesthetics.",
            ),
            requestId = "req-matched-copy",
        )

        val banner = component!!.storesLikeYoursBannerComponent!!
        assertThat(banner.signalChips).isNull()
        assertThat(banner.matchedCopy).isEqualTo(
            StoresLikeYoursBannerComponent.MatchedCopy(
                eyebrow = "BASED ON YOUR STORE PROFILE",
                body = "Curated from independent gift & home retailers with similar aesthetics.",
            ),
        )
    }

    @Test
    fun `returns null when tiles list is empty`() {
        val component = SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
            title = "Picked for stores like yours",
            ctaLabel = "Explore your hub",
            ctaOnClick = listOf(Action(navigate = NavigateAction(link = "/stores-like-yours"))),
            tiles = listOf(),
            variant = VariantSpec.SignalChips(
                label = "Matched to your store:",
                chips = listOf("Boutique"),
            ),
            requestId = "req-no-tiles",
        )

        assertThat(component).isNull()
    }

    @Test
    fun `supports custom background color override`() {
        val tiles = listOf(Tile(loggingData = TileLoggingData(instanceIdentifier = "tile-0")))
        val customColor = ServerColor(colorHexValue = "#F5F2EB")

        val customComponent = SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
            title = "Picked for stores like yours",
            ctaLabel = "Explore your hub",
            ctaOnClick = listOf(),
            tiles = tiles,
            variant = VariantSpec.MatchedCopy(eyebrow = null, body = "Matched for you"),
            requestId = null,
            backgroundColor = customColor,
        )

        assertThat(customComponent!!.storesLikeYoursBannerComponent!!.backgroundColor).isEqualTo(customColor)
    }
}

package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.Tile.ResponsiveProductTileVariant
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class FpsProductTileFactoryTest {
    private lateinit var urlFactory: UrlFactory
    private lateinit var navigationResolver: SDUINavigationLinkResolver

    @BeforeEach
    fun setUp() {
        urlFactory = mockk()
        navigationResolver = mockk()

        every { urlFactory.productPage(any()) } returns "https://www.faire.com/product/test".toHttpUrl()
        every { navigationResolver.resolveLink(any()) } answers { firstArg<okhttp3.HttpUrl>().toString() }
    }

    private fun leanProductTile(productToken: String, brandToken: String): LeanProductTile {
        return LeanProductTile(product = LeanProduct(token = productToken, brandToken = brandToken))
    }

    private fun buildComponent(
        leanProductTile: LeanProductTile,
        tilePosition: Int = 0,
        isMobileApp: Boolean = false,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        responsiveVariant: ResponsiveProductTileVariant? = null,
        brand: LeanProductTile.Brand? = null,
        onView: List<Action> = listOf(),
        style: Component.ComponentStyle? = null,
    ): Component? {
        return FpsProductTileFactory.buildComponent(
            leanProductTile = leanProductTile,
            tilePosition = tilePosition,
            isMobileApp = isMobileApp,
            variant = variant,
            responsiveVariant = responsiveVariant,
            brand = brand,
            urlFactory = urlFactory,
            navigationResolver = navigationResolver,
            requestId = "req",
            componentName = "TEST_COMPONENT",
            componentContainerDefinition = null,
            onView = onView,
            style = style,
            renderableTileAdaptor = null,
        )
    }

    @Test
    fun `builds a tile at the given absolute position`() {
        val component = buildComponent(leanProductTile = leanProductTile("p1", "b1"), tilePosition = 41)!!

        val tile = component.tileWrapperComponent!!.tile!!
        assertThat(tile.loggingData!!.tilePosition).isEqualTo(41)
        assertThat(tile.loggingData!!.instanceIdentifier).isEqualTo("p1")
    }

    @Test
    fun `sets responsiveVariant on the built tile`() {
        val responsiveVariant = ResponsiveProductTileVariant(mobileAndAbove = ProductTileVariant.CONDENSED)

        val component = buildComponent(
            leanProductTile = leanProductTile("p1", "b1"),
            isMobileApp = true,
            responsiveVariant = responsiveVariant,
        )!!

        assertThat(
            component.tileWrapperComponent!!.tile!!.productTile!!.responsiveVariant,
        ).isEqualTo(responsiveVariant)
    }

    @Test
    fun `passes the brand through as the single-tile brand source`() {
        val brand = LeanProductTile.Brand(token = "b1", name = "Brand One")

        val component = buildComponent(
            leanProductTile = leanProductTile("p1", "b1"),
            isMobileApp = true,
            brand = brand,
        )!!

        val productTile = component.tileWrapperComponent!!.tile!!.productTile!!
        assertThat(productTile.brandInfo!!.token).isEqualTo("b1")
        assertThat(productTile.brandInfo!!.name).isEqualTo("Brand One")
    }

    @Test
    fun `tile onView derives from settingsToAssignOnView on the lean product tile`() {
        val leanProductTile = leanProductTile("p1", "b1").copy(settingsToAssignOnView = listOf("s1", "s2"))

        val component = buildComponent(leanProductTile = leanProductTile)!!

        assertThat(component.tileWrapperComponent!!.tile!!.onView).isEqualTo(
            listOf(
                Action(assignSetting = AssignSettingAction(settingName = "s1")),
                Action(assignSetting = AssignSettingAction(settingName = "s2")),
            ),
        )
    }

    @Test
    fun `web discovery tiles still build an SDUI product tile, not a ProductWithBrandInfoTile`() {
        val component = buildComponent(leanProductTile = leanProductTile("p1", "b1"))!!

        val tile = component.tileWrapperComponent!!.tile!!
        assertThat(tile.productTile).isNotNull()
        assertThat(tile.productWithBrandInfoTile).isNull()
    }

    @Test
    fun `mobile app tiles navigate to the product page`() {
        val component = buildComponent(leanProductTile = leanProductTile("p1", "b1"), isMobileApp = true)!!

        val tile = component.tileWrapperComponent!!.tile!!
        assertThat(tile.onClick.single().navigate!!.link).isEqualTo("https://www.faire.com/product/test")
    }

    @Test
    fun `wraps the built tile in a Component carrying the componentName, requestId, and onView`() {
        val onView = listOf(Action(assignSetting = AssignSettingAction(settingName = "s1")))

        val component = buildComponent(leanProductTile = leanProductTile("p1", "b1"), onView = onView)!!

        assertThat(component.loggingData!!.componentName).isEqualTo("TEST_COMPONENT")
        assertThat(component.loggingData!!.requestId).isEqualTo("req")
        assertThat(component.loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
        assertThat(component.onView).isEqualTo(onView)
    }
}

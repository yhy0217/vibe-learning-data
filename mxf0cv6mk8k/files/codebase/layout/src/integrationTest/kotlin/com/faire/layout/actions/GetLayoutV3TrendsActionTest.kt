package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TREND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.data.SplitImageBannerComponent
import com.faire.proto.data.TrendDetailsPageLayoutRequest
import com.faire.settings.SettingsMutator
import com.faire.trends.producers.TrendProducer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRENDS)
internal class GetLayoutV3TrendsActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var trendProducer: TrendProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productTileImpressionRecordingTestFilter: ProductTileImpressionRecordingTestFilter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var getLayoutV3TrendsAction: GetLayoutV3TrendsAction

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()

        // Disable impression recording validation for these tests
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false
    }

    @Test
    fun `can generate trend details page`() {
        val trendToken = Token.generate<TREND>()
        val trend = trendProducer.produces(listOf(trendToken)).values.single()

        val brand = testSetupHelper.createBrand()
        for (productToken in trend.productTokens) {
            testSetupHelper.createProductForBrand(brandToken = brand.token, productToken = productToken)
        }

        val layout = retailerUser.getTrendsPageLayout(trendToken)
        val layoutSection = layout.content.single().layoutSection!!

        // Page structure should be banner, product tiles, trends by the numbers
        assertThat(layoutSection.components.mapNotNull { it.loggingData?.componentType }).containsExactly(
            SplitImageBannerComponent::class.java.name,
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TRENDS_BY_THE_NUMBERS",
        )

        with(layoutSection.components.single { it.splitImageBannerComponent != null }.splitImageBannerComponent!!) {
            assertThat(title).isEqualTo(trend.title)
            assertThat(mobileImageUrl).isEqualTo(trend.headerImage!!.url)
            assertThat(tabletImageUrl).isEqualTo(trend.headerImage!!.url)
        }

        assertThat(
            layoutSection.components.mapNotNull {
                it.tileWrapperComponent?.tile?.productTile?.product?.product?.token?.toToken<PRODUCT>()
            },
        ).containsExactlyElementsOf(trend.productTokens)

        assertThat(layoutSection.components.single { it.clientDrivenComponent != null }.clientDrivenComponent!!.variant)
            .isEqualTo(ClientDrivenComponent.Variant.TREND_BY_THE_NUMBERS)

        with(layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 1, 2, 5, 3, 4))
            assertThat(tabletAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
            assertThat(desktopAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
            assertThat(xLargeAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
        }

        with(layout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.TREND_DETAILS_PAGE)
            assertThat(requestId).isNotNull()
            assertThat(viewInstanceIdentifier).isEqualTo(trendToken.id)
        }
    }

    @Test
    fun `logged-out retailer can see trend details page`() {
        val trendToken = Token.generate<TREND>()
        val trend = trendProducer.produces(listOf(trendToken)).values.single()

        val brand = testSetupHelper.createBrand()
        for (productToken in trend.productTokens) {
            testSetupHelper.createProductForBrand(brandToken = brand.token, productToken = productToken)
        }

        val anonymousUser = anonymousUserTesterFactory.create()

        val layout = anonymousUser.inSession {
            getLayoutV3TrendsAction.apiTrendDetailsPageLayout(
                TrendDetailsPageLayoutRequest(trendToken = trendToken.id),
            )
        }

        val layoutSection = layout.content.single().layoutSection!!

        // Page structure should be banner, product tiles, trends by the numbers
        assertThat(layoutSection.components.mapNotNull { it.loggingData?.componentType }).containsExactly(
            SplitImageBannerComponent::class.java.name,
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TILE_WRAPPER_COMPONENT",
            "TRENDS_BY_THE_NUMBERS",
        )

        with(layoutSection.components.single { it.splitImageBannerComponent != null }.splitImageBannerComponent!!) {
            assertThat(title).isEqualTo(trend.title)
            assertThat(mobileImageUrl).isEqualTo(trend.headerImage!!.url)
            assertThat(tabletImageUrl).isEqualTo(trend.headerImage!!.url)
        }

        val productTiles = layoutSection.components.mapNotNull { it.tileWrapperComponent?.tile }
        assertThat(productTiles.map { it.loggingData?.instanceIdentifier?.toToken<PRODUCT>() })
            .containsExactlyElementsOf(trend.productTokens)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile).isNotNull()
        }

        assertThat(layoutSection.components.single { it.clientDrivenComponent != null }.clientDrivenComponent!!.variant)
            .isEqualTo(ClientDrivenComponent.Variant.TREND_BY_THE_NUMBERS)

        with(layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 1, 2, 5, 3, 4))
            assertThat(tabletAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
            assertThat(desktopAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
            assertThat(xLargeAndAbove.map { it.componentIndex }).isEqualTo(listOf(0, 5, 1, 2, 3, 4))
        }

        with(layout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.TREND_DETAILS_PAGE)
            assertThat(requestId).isNotNull()
            assertThat(viewInstanceIdentifier).isEqualTo(trendToken.id)
        }
    }

    @Test
    fun `trend details page layout throws bad request for null trend token`() {
        assertThatThrownBy {
            retailerUser.getTrendsPageLayout(trendTokenString = null)
        }.isBadRequest("trendToken is required")
    }

    @Test
    fun `trend details page layout throws bad request for invalid trend token`() {
        assertThatThrownBy {
            retailerUser.getTrendsPageLayout(trendTokenString = "invalid token")
        }.isBadRequest("trendToken must be a valid token")
    }

    @Test
    fun `trend details page has zero horizontal padding when grid immersion enabled on mobile app`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val trendToken = Token.generate<TREND>()
        val trend = trendProducer.produces(listOf(trendToken)).values.single()

        val brand = testSetupHelper.createBrand()
        for (productToken in trend.productTokens) {
            testSetupHelper.createProductForBrand(brandToken = brand.token, productToken = productToken)
        }

        val layout = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getTrendsPageLayout(trendToken)
        }

        val section = layout.content.single()
        assertThat(section.style!!.contentWidth).isNull()
        assertThat(section.style!!.responsiveHorizontalPadding!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        val layoutSection = section.layoutSection!!
        val tileComponents = layoutSection.components.filter { it.tileWrapperComponent != null }
        assertThat(tileComponents.map { it.tileWrapperComponent!!.tile!!.productTile!!.product!!.containerStyle })
            .containsOnly(LeanProductTile.ContainerStyle.IMMERSIVE)
    }

    @Test
    fun `trend details page has default horizontal padding when grid immersion disabled on mobile app`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val trendToken = Token.generate<TREND>()
        val trend = trendProducer.produces(listOf(trendToken)).values.single()

        val brand = testSetupHelper.createBrand()
        for (productToken in trend.productTokens) {
            testSetupHelper.createProductForBrand(brandToken = brand.token, productToken = productToken)
        }

        val layout = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getTrendsPageLayout(trendToken)
        }

        val section = layout.content.single()
        assertThat(section.style!!.contentWidth).isNull()
        assertThat(section.style!!.responsiveHorizontalPadding!!.mobileAndAbove).isEqualTo(Spacing.R)
        val layoutSection = section.layoutSection!!
        val tileComponents = layoutSection.components.filter { it.tileWrapperComponent != null }
        assertThat(tileComponents.map { it.tileWrapperComponent!!.tile!!.productTile!!.product!!.containerStyle })
            .containsOnly(LeanProductTile.ContainerStyle.DEFAULT)
    }

    @Test
    fun `trend details page has default horizontal padding on web regardless of grid immersion setting`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val trendToken = Token.generate<TREND>()
        val trend = trendProducer.produces(listOf(trendToken)).values.single()

        val brand = testSetupHelper.createBrand()
        for (productToken in trend.productTokens) {
            testSetupHelper.createProductForBrand(brandToken = brand.token, productToken = productToken)
        }

        val layout = retailerUser.getTrendsPageLayout(trendToken)

        val section = layout.content.single()
        assertThat(section.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        assertThat(section.style!!.responsiveHorizontalPadding!!.mobileAndAbove).isEqualTo(Spacing.R)
        val layoutSection = section.layoutSection!!
        val tileComponents = layoutSection.components.filter { it.tileWrapperComponent != null }
        assertThat(tileComponents.map { it.tileWrapperComponent!!.tile!!.productTile!!.product!!.containerStyle })
            .containsOnly(LeanProductTile.ContainerStyle.DEFAULT)
    }
}

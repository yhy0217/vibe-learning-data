package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Spacing
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchGridImmersionTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `search page mobile - grid immersion setting disabled returns default spacing`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
        }

        assertNoErrorMetrics()
    }

    @Test
    fun `search page mobile - grid immersion setting enabled returns XXS for mobile`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XXS)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
        }

        assertNoErrorMetrics()
    }

    @Test
    fun `search page mobile - grid immersion setting assignment on first product tile`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        val productTiles = response.layoutComponents!!.components.filter {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile != null
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XXS)
        }

        if (productTiles.isNotEmpty()) {
            val firstProductTile = productTiles.first()
            assertThat(firstProductTile.onView.mapNotNull { it.assignSetting?.settingName })
                .contains("MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103")

            productTiles.drop(1).forEach { component ->
                assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
                    .doesNotContain("MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103")
            }
        }

        assertNoErrorMetrics()
    }

    @Test
    fun `search page web - grid immersion setting does not affect web spacing`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XXS)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
        }

        assertNoErrorMetrics()
    }
}

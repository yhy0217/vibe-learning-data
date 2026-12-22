package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTIONS_INFO_LINE = "2 colors"
private const val EXPECTED_MINIMUM_ORDER = "$100 min"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSDUISearchPageFetcherTileTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
    }

    @Test
    fun `renderable search grid tiles show brand info and options info line`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                hasColorVariations = true,
            )
        }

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

        val productTiles = extractRenderableProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            with(tile) {
                assertThat(brandInfo).isEqualTo(
                    RenderableProductTileBrandInfoSection(
                        brandToken = brand.token.id,
                        variant = RenderableProductTileBrandInfoSection.ResponsiveVariant(
                            mobileAndAbove = RenderableProductTileBrandInfoSection.Variant(
                                standard = RenderableProductTileBrandInfoSection.Variant.Standard(
                                    name = RenderableProductTileBrandInfoSection.BrandName(
                                        brandName = brand.name,
                                    ),
                                    minimumOrder = EXPECTED_MINIMUM_ORDER,
                                ),
                            ),
                        ),
                    ),
                )
                assertThat(productInfo!!.infoLines.map { it.text }).containsExactly(OPTIONS_INFO_LINE)
            }
        }
    }

    private fun extractRenderableProductTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<RenderableProductTile> {
        return response.layoutComponents?.components.orEmpty().mapNotNull { component ->
            component.tileWrapperComponent?.tile?.renderableProductTile
        }
    }
}

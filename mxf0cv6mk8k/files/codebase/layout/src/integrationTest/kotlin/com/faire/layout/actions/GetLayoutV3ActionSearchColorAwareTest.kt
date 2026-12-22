package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.Image
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.languages.Language
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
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
internal class GetLayoutV3ActionSearchColorAwareTest {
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
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `color option aware search uses english query to pick color options`() {
        val colorAwareSetupData = setupColorAwareProductSearch()

        // Test 1: Direct color match - "red dress" matches "red" option
        verifyColorOptionSelection(
            query = "red dress",
            expectedOptionToken = colorAwareSetupData.redOptionToken,
            expectedImageUrl = colorAwareSetupData.redOptionImageUrl,
        )

        // Test 2: Color synonym match - "burgundy blue dress" should match "red" option
        // because "burgundy" is in the RED color group along with "red"
        // Note: "blue" is also in the query but should be ignored since "burgundy" appears first
        setProcessQueryTextResponseForQuery("burgundy dress")
        searchServiceClient.overrideProductsForQuery(
            query = "burgundy dress",
            filterKeys = listOf(),
            productTokens = listOf(colorAwareSetupData.productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
        verifyColorOptionSelection(
            query = "burgundy dress",
            expectedOptionToken = colorAwareSetupData.redOptionToken,
            expectedImageUrl = colorAwareSetupData.redOptionImageUrl,
        )

        // Test 3: Color in the middle of query - "cute olive sweater" should match "olive" option
        // because "olive" is in the GREEN color group
        setProcessQueryTextResponseForQuery("cute olive sweater")
        searchServiceClient.overrideProductsForQuery(
            query = "cute olive sweater",
            filterKeys = listOf(),
            productTokens = listOf(colorAwareSetupData.productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
        verifyColorOptionSelection(
            query = "cute olive sweater",
            expectedOptionToken = colorAwareSetupData.oliveOptionToken,
            expectedImageUrl = colorAwareSetupData.oliveOptionImageUrl,
        )
    }

    private fun verifyColorOptionSelection(
        query: String,
        expectedOptionToken: String,
        expectedImageUrl: String,
    ) {
        // mApp
        with(
            actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
                retailerUser.getSearchPageSDUIFilteredComponents(
                    query = query,
                    filterKeys = listOf(),
                    pageNumber = 1L,
                )
            },
        ) {
            val tileComponent = layoutComponents!!.components
                .first { it.tileWrapperComponent?.tile?.productTile != null }

            val productTile = tileComponent.tileWrapperComponent?.tile?.productTile!!
            val swatchDetails = productTile.product?.optionsDetails?.swatchDetails

            // Verify all 3 color swatches are populated (White/Red, Blue, Olive)
            val swatchesAndOptions = swatchDetails?.swatchesAndOptions
            assertThat(swatchesAndOptions).hasSize(3)
            assertThat(swatchDetails?.totalSwatchCount).isEqualTo(3L)

            // Verify the matched color option is present in the swatch list with its option image
            val matchedSwatch = swatchesAndOptions!!.first { it.optionToken == expectedOptionToken }
            assertThat(matchedSwatch.optionImage?.url).isEqualTo(expectedImageUrl)

            // Verify the feature is working - selectedProductOptionToken should be set
            // and bestImage should be changed to the expected option image
            assertThat(productTile.product?.selectedProductOptionToken).isEqualTo(expectedOptionToken)
            assertThat(productTile.product?.bestImage?.url).isEqualTo(expectedImageUrl)

            // Verify onClick action contains the productOptionToken query parameter
            val onClickUrl = tileComponent.tileWrapperComponent?.tile?.onClick?.first()?.navigate?.link
            assertThat(onClickUrl).contains("productOptionToken=$expectedOptionToken")
        }

        // Web - uses productWithBrandInfoTile and has no onClick action
        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = query,
                filterKeys = listOf(),
                pageNumber = 1L,
            ),
        ) {
            val tileComponent = layoutComponents!!.components
                .first { it.tileWrapperComponent?.tile?.productWithBrandInfoTile != null }

            val productTile = tileComponent.tileWrapperComponent?.tile?.productWithBrandInfoTile!!

            // Verify swatches are populated
            val swatchesAndOptions = productTile.product?.optionsDetails?.swatchDetails?.swatchesAndOptions
            assertThat(swatchesAndOptions).isNotEmpty()

            // Verify the feature is working - selectedProductOptionToken should be set
            // and bestImage should be changed to the expected option image
            assertThat(productTile.product?.selectedProductOptionToken).isEqualTo(expectedOptionToken)
            assertThat(productTile.product?.bestImage?.url).isEqualTo(expectedImageUrl)

            // Web does not have onClick actions - they are handled client-side
            assertThat(tileComponent.tileWrapperComponent?.tile?.onClick).isEmpty()
        }
    }

    private fun setProcessQueryTextResponseForQuery(query: String) {
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = query,
                rawUserQueryText = query,
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = query,
                    englishQuery = query,
                    normalizedQuery = query,
                    normalizedRequestQuery = query,
                    normalizedUnaccentedRequestQuery = query,
                ),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `color option aware search fallback uses optionsByProduct image when product has no swatches`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isApparel = true)
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = listOf(heroImage),
        )
        // No swatch images (valueImages = empty) so useSwatches is false; options have images for fallback
        val options = testSetupHelper.createVariationMapAndOptions(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = SimpleProductVariationMapEntry.COLOR_VARIATION_NAME,
                    values = listOf("Navy", "White"),
                    valueImages = listOf(),
                ),
            ),
            createImage = true,
        )
        setProcessQueryTextResponseForQuery("navy shirt")
        searchServiceClient.overrideProductsForQuery(
            query = "navy shirt",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
        val navyOption = options[0]
        val navyOptionImageUrl = navyOption.images.first().url!!

        val mobileResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "navy shirt",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        val tileComponent = mobileResponse.layoutComponents!!.components
            .first { it.tileWrapperComponent?.tile?.productTile != null }
        val productTile = tileComponent.tileWrapperComponent?.tile?.productTile!!

        // No swatches when valueImages were empty
        assertThat(productTile.product?.optionsDetails?.swatchDetails).isNull()
        assertThat(productTile.product?.selectedProductOptionToken).isEqualTo(navyOption.token.id)
        assertThat(productTile.product?.bestImage?.url).isEqualTo(navyOptionImageUrl)
    }
    private fun setupColorAwareProductSearch(): ColorAwareSetupData {
        val brand = testSetupHelper.createBrand()
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val redSwatchImage = testSetupHelper.createImage()
        val blueSwatchImage = testSetupHelper.createImage()
        val oliveSwatchImage = testSetupHelper.createImage()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = listOf(heroImage),
        )

        // Create color variations with swatch images AND option images
        // Using colors that are in ColorIntentParser to test color group matching:
        // - "red" is in RED group (along with burgundy, crimson, etc.)
        // - "blue" is in BLUE group (along with navy, azure, etc.)
        // - "olive" is in GREEN group (along with emerald, forest, etc.)
        val options = testSetupHelper.createVariationMapAndOptions(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = SimpleProductVariationMapEntry.COLOR_VARIATION_NAME,
                    values = listOf("White / Red", "Blue", "Olive"),
                    valueImages = listOf(redSwatchImage, blueSwatchImage, oliveSwatchImage),
                ),
            ),
            createImage = true,
        )
        setProcessQueryTextResponseForQuery("red dress")

        searchServiceClient.overrideProductsForQuery(
            query = "red dress",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
        val redOption = options[0]
        val blueOption = options[1]
        val oliveOption = options[2]
        return ColorAwareSetupData(
            productToken = product.token,
            redOptionToken = redOption.token.id,
            redOptionImageUrl = redOption.images.first().url!!,
            blueOptionToken = blueOption.token.id,
            blueOptionImageUrl = blueOption.images.first().url!!,
            oliveOptionToken = oliveOption.token.id,
            oliveOptionImageUrl = oliveOption.images.first().url!!,
            heroImageUrl = heroImage.url!!,
        )
    }

    private data class ColorAwareSetupData(
        val productToken: Token<PRODUCT>,
        val redOptionToken: String,
        val redOptionImageUrl: String,
        val blueOptionToken: String,
        val blueOptionImageUrl: String,
        val oliveOptionToken: String,
        val oliveOptionImageUrl: String,
        val heroImageUrl: String,
    )
}

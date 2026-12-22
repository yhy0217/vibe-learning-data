package com.faire.layout.post_atc_toast

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.CartRecommendationSetting.GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915
import com.faire.layout.OnClickEventNames.POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GetLayoutV3PostAtcToastAction
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GridComponent
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.SearchFaireSourceProductsResponse
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private const val IMPRESSIONS_PATH = "/post-atc-toast"
private const val CANDIDATE_COUNT = 50
private const val FAIRE_SOURCE_TITLE = "More Faire Source items"
private const val FAIRE_SOURCE_UNDER_MINIMUM_TITLE = "More Faire Source items—share the $50 min"

// Tile rows use "<base path>/<onClickEventName>"; the request row uses the base path.
private const val TILE_IMPRESSIONS_PATH =
    "$IMPRESSIONS_PATH/$POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GetLayoutV3PostAtcToastTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory
    @Inject private lateinit var brandUserTesterFactory: BrandUserTester.Factory
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var postAtcToastAction: GetLayoutV3PostAtcToastAction
    @Inject private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        cartToken = retailerUser.getRetailer().activeCartToken!!.toToken()
        settingsMutator.writeSingleValue(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915, false, retailerUser.token.id)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["not-a-brand-token"])
    fun `throws bad request when the brand token is missing or malformed`(brandToken: String?) {
        assertThatThrownBy {
            postAtcToastAction.getPostAtcToast(GetPostAtcToastRequest(brandToken = brandToken))
        }.isBadRequest(GetLayoutV3PostAtcToastAction.BAD_BRAND_TOKEN_MESSAGE)
    }

    @Test
    fun `rejects callers that are not retailers`() {
        val brand = testSetupHelper.createBrand()

        assertThatThrownBy { anonymousUserTesterFactory.create().getPostAtcToast(brand.token) }.isUnauthorized()
        assertThatThrownBy { brandUserTesterFactory.create(brand.token).getPostAtcToast(brand.token) }.isUnauthorized()
    }

    @Test
    fun `renders the complete your cart grid for the brand just added to`() {
        val brand = testSetupHelper.createBrand()
        seedCartItemForBrand(brand.token)
        val recommended = seedRecommendations(brand.token)

        val response = retailerUser.getPostAtcToast(brand.token)
        val viewLayout = response.viewLayout!!

        assertThat(response.faireSourceUnderMinimumViewLayout).isNull()
        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.POST_ATC_TOAST)
            assertThat(viewInstanceIdentifier).isEqualTo(brand.token.id)
        }
        val grid = viewLayout.singleGrid()
        assertThat(grid.servedProductTokens()).containsExactlyElementsOf(recommended.map { it.id })
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(listOf(mobileAndAbove, desktopAndAbove)).containsOnly(3)
        }
        assertThat(grid.renderableTiles()).allSatisfy {
            assertThat(it.productInfo!!.name).isNull()
            assertThat(it.productInfo!!.price).isNotNull()
            assertThat(it.brandInfo).isNull()
        }

        val impressionRequest = impressionTester.getImpressionRequests().single { it.path == IMPRESSIONS_PATH }
        assertThat(impressionRequest.requestId).isNotNull()
        val servedImpressionIds = grid.renderableTiles().map { it.metadata?.loggingMetadata?.impressionId }
        assertThat(servedImpressionIds).doesNotContainNull().doesNotHaveDuplicates()

        val productImpressions = impressionTester.getProductImpressions().filter { it.path == TILE_IMPRESSIONS_PATH }
        assertThat(productImpressions.map { it.impressionId }).containsExactlyInAnyOrderElementsOf(servedImpressionIds)
        assertThat(productImpressions.map { it.requestId }).containsOnly(impressionRequest.requestId)
        assertThat(productImpressions.map { it.productSurfaceContainer })
            .containsOnly(ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID)
    }

    @Test
    fun `renders cross-brand Faire Source recommendations for a Faire Source brand`() {
        val toast = seedFaireSourceToast()

        val response = retailerUser.getPostAtcToast(toast.brandToken, listOf(toast.addedProductToken))

        with(response.viewLayout!!.singleGrid()) {
            assertThat(servedProductTokens()).containsExactlyElementsOf(toast.recommendedProductTokens)
            assertThat(title!!.text).isEqualTo(FAIRE_SOURCE_TITLE)
            assertThat(renderableTiles().map { it.brandInfo?.variant?.mobileAndAbove?.condensed?.name?.brandName })
                .containsOnly(toast.recommendedBrandName)
        }
        with(response.faireSourceUnderMinimumViewLayout!!.singleGrid()) {
            assertThat(servedProductTokens()).containsExactlyElementsOf(toast.recommendedProductTokens)
            assertThat(title!!.text).isEqualTo(FAIRE_SOURCE_UNDER_MINIMUM_TITLE)
            assertThat(gridTitle!!.slateTextSegments.single().content).isEqualTo(FAIRE_SOURCE_UNDER_MINIMUM_TITLE)
        }
    }

    @Test
    fun `titles the Faire Source grid by the minimum when the client sends whether it was reached`() {
        val toast = seedFaireSourceToast()

        val response = retailerUser.getPostAtcToast(
            brandToken = toast.brandToken,
            addedProductTokens = listOf(toast.addedProductToken),
            isFaireSourceMinimumReached = false,
        )

        assertThat(response.viewLayout!!.singleGrid().title!!.text)
            .isEqualTo(FAIRE_SOURCE_UNDER_MINIMUM_TITLE)
        assertThat(response.faireSourceUnderMinimumViewLayout!!.singleGrid().title!!.text)
            .isEqualTo(FAIRE_SOURCE_UNDER_MINIMUM_TITLE)
    }

    @Test
    fun `renders the grid on a first add when the cart has nothing for the brand yet`() {
        val brand = testSetupHelper.createBrand()
        val addedProduct = testSetupHelper.createProductForBrand(brand.token).token
        val recommended = seedRecommendations(brand.token)

        val grid = viewLayoutFor(brand.token, listOf(addedProduct)).singleGrid()

        assertThat(grid.servedProductTokens()).containsExactlyElementsOf(recommended.map { it.id })
    }

    @Test
    fun `renders a partial row in the three-column grid when only two products are recommendable`() {
        val brand = testSetupHelper.createBrand()
        seedCartItemForBrand(brand.token)
        val recommended = seedRecommendations(brand.token, count = 2)

        val grid = viewLayoutFor(brand.token).singleGrid()

        assertThat(grid.servedProductTokens()).containsExactlyElementsOf(recommended.map { it.id })
        assertThat(grid.columnLayout!!.fixed!!.responsiveNumColumns!!.mobileAndAbove).isEqualTo(3)
    }

    @Test
    fun `renders nothing when the brand has nothing in the cart`() {
        val brand = testSetupHelper.createBrand()
        seedRecommendations(brand.token)

        assertThat(viewLayoutFor(brand.token).directComponentList()).isEmpty()
    }

    private fun GridComponent.renderableTiles(): List<RenderableProductTile> =
        tiles.mapNotNull { it.renderableProductTile }

    private fun GridComponent.servedProductTokens(): List<String> =
        renderableTiles().mapNotNull { it.metadata?.productToken }

    private fun seedRecommendations(brandToken: Token<BRAND>, count: Int = 3): List<Token<PRODUCT>> {
        val recommended = List(count) { testSetupHelper.createProductForBrand(brandToken).token }
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            recommended.map { RpcProduct(token = it.id) },
        )
        return recommended
    }

    private fun viewLayoutFor(
        brandToken: Token<BRAND>,
        addedProductTokens: List<Token<PRODUCT>> = listOf(),
    ): ViewLayout = retailerUser.getPostAtcToast(brandToken, addedProductTokens).viewLayout!!

    private fun ViewLayout.directComponentList(): List<Component> = content.flatMap { it.directComponents() }

    private fun ViewLayout.singleGrid(): GridComponent = directComponentList().single().gridComponent!!

    private fun seedFaireSourceToast(): FaireSourceToast {
        val faireSourceBrand = createFaireSourceBrand()
        val addedProduct = testSetupHelper.createProductForBrand(faireSourceBrand.token).token
        val otherFaireSourceBrand = createFaireSourceBrand()
        val recommended = List(3) { testSetupHelper.createProductForBrand(otherFaireSourceBrand.token).token }
        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST,
                anchorProductTokens = listOf(addedProduct.id),
                maxNumResults = CANDIDATE_COUNT,
                excludedProductTokens = listOf(addedProduct.id),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = recommended.map { RpcProduct(token = it.id) },
            ),
        )
        return FaireSourceToast(
            brandToken = faireSourceBrand.token,
            addedProductToken = addedProduct,
            recommendedProductTokens = recommended.map { it.id },
            recommendedBrandName = otherFaireSourceBrand.name,
        )
    }

    private fun createFaireSourceBrand(): BrandEvent =
        testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)

    private fun seedCartItemForBrand(brandToken: Token<BRAND>) {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.token,
            productToken = testSetupHelper.createProductForBrand(brandToken).token,
        )
    }
}

private data class FaireSourceToast(
    val brandToken: Token<BRAND>,
    val addedProductToken: Token<PRODUCT>,
    val recommendedProductTokens: List<String>,
    val recommendedBrandName: String?,
)

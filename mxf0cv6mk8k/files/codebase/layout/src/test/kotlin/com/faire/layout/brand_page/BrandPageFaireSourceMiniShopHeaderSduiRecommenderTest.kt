package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Component
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.BRAND_PAGE
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class BrandPageFaireSourceMiniShopHeaderSduiRecommenderTest {

    private val faireSourceHeaderComponentProvider = mockk<FaireSourceMiniShopComponentProvider>()
    private val faireSourceProductsService = mockk<FaireSourceProductsService>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val settings = mockk<Settings>()

    private val recommender = BrandPageFaireSourceMiniShopHeaderSduiRecommender(
        faireSourceHeaderComponentProvider = faireSourceHeaderComponentProvider,
        faireSourceProductsService = faireSourceProductsService,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `update returns null when retailer session is absent`() {
        val stub = mockk<SessionData>()
        every { stub.retailerToken } returns null

        assertThat(recommender.resolveUpdatedData(compilerContext(session = stub))).isNull()
    }

    @Test
    fun `update returns null when the brand and retailer are not FBF-eligible`() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = any(),
                retailerToken = retailerToken,
            )
        } returns false

        assertThat(recommender.resolveUpdatedData(compilerContext())).isNull()
    }

    @Test
    fun `update returns null when not enough products exist for the grid`() {
        enableFbfEligibility()
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns 3
        stubRankedProducts(count = 2)

        assertThat(recommender.resolveUpdatedData(compilerContext())).isNull()
    }

    @Test
    fun `update returns data with correct fields on the happy path`() {
        enableFbfEligibility()
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns 1
        stubRankedProducts(count = 5)

        val data = recommender.resolveUpdatedData(compilerContext())!!
        assertThat(data.brandToken).isEqualTo(brandToken)
        assertThat(data.brandName).isEqualTo("Test Brand")
        assertThat(data.requestId).isEqualTo("test-request")
        assertThat(data.isMobileApp).isFalse()
    }

    @Test
    fun `convert builds the header with brand-page spacing`() {
        val providerComponent = Component(
            headerComponent = HeaderComponent(),
            style = Component.ComponentStyle(
                responsiveHorizontalSpacing = FaireSourceMiniShopComponentProvider.BRAND_PAGE_HORIZONTAL_SPACING,
            ),
        )
        every {
            faireSourceHeaderComponentProvider.getHeaderComponent(
                brandToken = brandToken,
                productToken = null,
                brandName = "Test Brand",
                requestId = "test-request",
                source = FaireSourceMiniShopSource.BRAND_PAGE,
                isMobileApp = false,
                responsiveHorizontalSpacing = FaireSourceMiniShopComponentProvider.BRAND_PAGE_HORIZONTAL_SPACING,
            )
        } returns providerComponent

        val data = BrandPageFaireSourceMiniShopHeaderUpdatedData(
            recommenderClassName = "BrandPageFaireSourceMiniShopHeaderSduiRecommender",
            brandToken = brandToken,
            brandName = "Test Brand",
            requestId = "test-request",
            isMobileApp = false,
        )

        assertThat(recommender.convert(compilerContext(), data, TileBatch.EMPTY))
            .containsExactly(providerComponent)
    }

    @Test
    fun `convert returns a legacy LayoutElement on the legacy LayoutElement path`() {
        every {
            genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                layoutElement = LayoutElement(
                    type = LayoutElement.Type.FAIRE_SOURCE_MINI_SHOP_HEADER,
                    onClickEventName = OnClickEventNames.BRAND_PAGE_FAIRE_SOURCE_MINI_SHOP_HEADER,
                    displayPage = BRAND_PAGE,
                    identifier = ComponentRecommenderDataDynamoProvider.GLOBAL,
                ),
                requestId = "test-request",
            )
        } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }

        val data = BrandPageFaireSourceMiniShopHeaderUpdatedData(
            brandToken = brandToken,
            brandName = "Test Brand",
            requestId = "test-request",
            isMobileApp = false,
        )

        val result = recommender.convert(
            compilerContext().setConvertToLegacyLayoutElementComponents(true),
            data,
            TileBatch.EMPTY,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().layoutElement).isEqualTo(
            LayoutElement(
                type = LayoutElement.Type.FAIRE_SOURCE_MINI_SHOP_HEADER,
                onClickEventName = OnClickEventNames.BRAND_PAGE_FAIRE_SOURCE_MINI_SHOP_HEADER,
                displayPage = BRAND_PAGE,
                identifier = ComponentRecommenderDataDynamoProvider.GLOBAL,
            ),
        )
    }

    private fun enableFbfEligibility() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = any(),
                retailerToken = retailerToken,
            )
        } returns true
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun stubRankedProducts(count: Int) {
        every {
            faireSourceProductsService.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = any(),
                productToken = null,
                requestId = any(),
                surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
            )
        } returns List(count) { RpcProduct(token = Token.generate<PRODUCT>().id) }
    }

    private fun compilerContext(session: SessionData? = null): UnimplementedLayoutCompilerContext {
        val resolvedSession = session ?: retailerSession()
        val layoutBrand = LayoutBrand(
            token = brandToken.id,
            name = "Test Brand",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val theRetailerToken = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = resolvedSession
            override val retailerTokenOptional: Token<RETAILER> = theRetailerToken
            override val retailer: LayoutRetailer? = null
        }.setBrand(layoutBrand)
            .apply {
                setDisplayPage(BRAND_PAGE)
                setIdentifier(brandToken.id)
                setRequestId("test-request")
            }
    }
}

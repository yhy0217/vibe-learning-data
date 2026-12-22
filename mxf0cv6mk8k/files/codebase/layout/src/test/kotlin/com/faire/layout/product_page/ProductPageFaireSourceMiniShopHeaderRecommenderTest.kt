package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopHeaderRecommenderTest {
    private val faireSourceHeaderComponentProvider = mockk<FaireSourceMiniShopComponentProvider>()
    private val faireSourceProductsService = mockk<FaireSourceProductsService>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val layoutCompilerContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
    private val settings = mockk<Settings>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private val recommender = ProductPageFaireSourceMiniShopHeaderRecommender(
        faireSourceHeaderComponentProvider = faireSourceHeaderComponentProvider,
        faireSourceProductsService = faireSourceProductsService,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        layoutCompilerContextProvider = layoutCompilerContextProvider,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        val field = ProductPageLayoutElementRecommender::class.java
            .getDeclaredField("actionScopedRequestInformation")
        field.isAccessible = true
        field.set(recommender, actionScopedRequestInformation)
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when brand is missing`() {
        val context = newContext(brand = null)

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when productToken is missing`() {
        val context = newContext(productToken = null)

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when retailer is not FBF-eligible`() {
        val context = newContext()
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
                retailerToken = retailerToken,
            )
        } returns false

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when brand is not FBF`() {
        val context = newContext(brand = layoutBrand(FulfilledByFaireStatusType.NOT_ENROLLED))
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), any())
        } returns false

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when request is not a ProductPageLayoutRequest`() {
        val context = newContext(request = BrandPageLayoutRequest())
        stubFbfEligibilityAllowed()

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when isSDUI is false`() {
        val context = newContext(request = ProductPageLayoutRequest(isSDUI = false))
        stubFbfEligibilityAllowed()

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when fewer products than minimum required`() {
        val context = newContext(requestId = "req-min")
        stubFbfEligibilityAllowed()
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns 3
        every {
            faireSourceProductsService.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = "req-min",
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns listOf(RpcProduct(token = Token.generate<PRODUCT>().id), RpcProduct(token = Token.generate<PRODUCT>().id))

        val result = recommender.updateOrRemoveElement(context, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns the layoutElement when sufficient products available`() {
        val context = newContext(requestId = "req-ok")
        stubFbfEligibilityAllowed()
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns 3
        every {
            faireSourceProductsService.getRankedProducts(
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender.MAXIMUM_RECOMMENDATION_TILES,
                productToken = productToken,
                requestId = "req-ok",
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
            )
        } returns listOf(
            RpcProduct(token = Token.generate<PRODUCT>().id),
            RpcProduct(token = Token.generate<PRODUCT>().id),
            RpcProduct(token = Token.generate<PRODUCT>().id),
        )

        val unpopulated = LayoutElement(type = LayoutElement.Type.FAIRE_SOURCE_MINI_SHOP_HEADER)
        val result = recommender.updateOrRemoveElement(context, unpopulated)

        assertThat(result).isEqualTo(unpopulated)
    }

    @Test
    fun `finalizeSDUIComponent returns null when brand name is missing`() {
        val context = newContext(brand = LayoutBrand(token = brandToken.id))
        every { layoutCompilerContextProvider.get() } returns context

        val result = recommender.finalizeSDUIComponent(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponent = Component(),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `finalizeSDUIComponent returns the product page header component from the provider`() {
        val context = newContext()
        every { layoutCompilerContextProvider.get() } returns context
        val expected = Component(headerComponent = HeaderComponent())
        every {
            faireSourceHeaderComponentProvider.getHeaderComponent(
                brandToken = brandToken,
                productToken = productToken,
                brandName = "Acme",
                requestId = "req-default",
                source = FaireSourceMiniShopSource.PRODUCT_PAGE,
                isMobileApp = false,
                responsiveHorizontalSpacing = FaireSourceMiniShopComponentProvider.DEFAULT_HORIZONTAL_SPACING,
            )
        } returns expected

        val result = recommender.finalizeSDUIComponent(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponent = Component(),
        )

        assertThat(result).isEqualTo(expected)
    }

    private fun stubFbfEligibilityAllowed() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), any())
        } returns true
    }

    private fun newContext(
        brand: LayoutBrand? = layoutBrand(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US),
        productToken: Token<PRODUCT>? = this.productToken,
        retailerToken: Token<RETAILER>? = this.retailerToken,
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String? = "req-default",
    ): LayoutCompilerContext {
        val context = TestPdpLayoutCompilerContext(retailerToken)
        context.setBrand(brand)
        context.setRequest(request)
        if (productToken != null) {
            context.setIdentifier(productToken.id)
        }
        if (requestId != null) {
            context.setRequestId(requestId)
        }
        return context
    }

    private fun layoutBrand(status: FulfilledByFaireStatusType): LayoutBrand {
        return LayoutBrand(token = brandToken.id, fulfilledByFaireStatus = status, name = "Acme")
    }

    private class TestPdpLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val retailer: LayoutRetailer? = retailerTokenOptional?.let { token ->
            LayoutRetailer(token = token.id)
        }
    }
}

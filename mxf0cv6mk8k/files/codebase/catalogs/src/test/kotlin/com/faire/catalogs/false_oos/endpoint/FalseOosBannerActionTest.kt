package com.faire.catalogs.false_oos.endpoint

import com.faire.api.isForbidden
import com.faire.catalogs.false_oos.service.FalseOosDetectionService
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.FalseOosDetectionResult
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.TopProduct
import com.faire.catalogs.false_oos.service.FalseOosInventoryDataLoader
import com.faire.catalogs.false_oos.service.FalseOosInventoryQuantities
import com.faire.catalogs.proto.GetFalseOosBannerResponse
import com.faire.catalogs.proto.GetFalseOosBannerResponse.FalseOosInventorySource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

private const val SAMPLE_PRODUCT_NAME = "Wool Blanket"
private const val SAMPLE_PRODUCT_OPTION_NAME = "Charcoal"
private const val SAMPLE_IMAGE_URL = "https://cdn.faire.com/wool-blanket-charcoal.jpg"
private const val PLACEHOLDER_PRODUCT_NAME = "p"
private const val PLACEHOLDER_PRODUCT_OPTION_NAME = "po"
private const val CONTROL_GROUP_FALSE_OOS_COUNT = 0
private const val ELIGIBLE_FALSE_OOS_COUNT = 3
private const val CATALOG_CONNECT_FALSE_OOS_COUNT = 1

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosBannerActionTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val fakeFalseOosDetectionService = FakeFalseOosDetectionService()
    private val fakeInventoryDataLoader = FakeFalseOosInventoryDataLoader()
    private val action = FalseOosBannerAction(
        sessionDataProvider,
        fakeFalseOosDetectionService.mock,
        fakeInventoryDataLoader.mock,
    )

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `control group returns shouldShowBanner=false with no other fields`() {
        givenAuthenticatedAs(brandToken)
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            FalseOosDetectionResult(
                shouldShowBanner = false,
                falseOosCount = CONTROL_GROUP_FALSE_OOS_COUNT,
                topProduct = null,
                falseOosProducts = listOf(),
                inventorySource = null,
                isAutoSyncIneligible = false,
            ),
        )

        val response = action.getBanner()

        assertThat(response).isEqualTo(GetFalseOosBannerResponse(shouldShowBanner = false))
        assertThat(response.falseOosCount).isNull()
        assertThat(response.topProduct).isNull()
        assertThat(response.inventorySource).isNull()
    }

    @Test
    fun `eligible brand returns shouldShowBanner with count, topProduct, and inventorySource`() {
        givenAuthenticatedAs(brandToken)
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            FalseOosDetectionResult(
                shouldShowBanner = true,
                falseOosCount = ELIGIBLE_FALSE_OOS_COUNT,
                topProduct = TopProduct(
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    productName = SAMPLE_PRODUCT_NAME,
                    productOptionName = SAMPLE_PRODUCT_OPTION_NAME,
                ),
                falseOosProducts = listOf(),
                inventorySource = InventorySource.SHOPIFY,
                isAutoSyncIneligible = false,
            ),
        )
        fakeInventoryDataLoader.stubImageUrl(productOptionToken, SAMPLE_IMAGE_URL)

        val response = action.getBanner()

        assertThat(response.shouldShowBanner).isTrue()
        assertThat(response.falseOosCount).isEqualTo(ELIGIBLE_FALSE_OOS_COUNT)
        assertThat(response.inventorySource).isEqualTo(FalseOosInventorySource.SHOPIFY)
        val topProduct = response.topProduct!!
        assertThat(topProduct.productToken).isEqualTo(productToken.id)
        assertThat(topProduct.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(topProduct.productName).isEqualTo(SAMPLE_PRODUCT_NAME)
        assertThat(topProduct.productOptionName).isEqualTo(SAMPLE_PRODUCT_OPTION_NAME)
        assertThat(topProduct.imageUrl).isEqualTo(SAMPLE_IMAGE_URL)
        // Image is resolved only for the single featured option.
        assertThat(fakeInventoryDataLoader.loadCalls).containsExactly(listOf(productOptionToken))
    }

    @Test
    fun `top product image is null when the option has no display image`() {
        givenAuthenticatedAs(brandToken)
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            FalseOosDetectionResult(
                shouldShowBanner = true,
                falseOosCount = ELIGIBLE_FALSE_OOS_COUNT,
                topProduct = TopProduct(
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    productName = SAMPLE_PRODUCT_NAME,
                    productOptionName = SAMPLE_PRODUCT_OPTION_NAME,
                ),
                falseOosProducts = listOf(),
                inventorySource = InventorySource.SHOPIFY,
                isAutoSyncIneligible = false,
            ),
        )
        // No stub → loader returns an empty map → imageUrl resolves to null.

        val response = action.getBanner()

        assertThat(response.topProduct!!.imageUrl).isNull()
    }

    @Test
    fun `catalog connect inventory source maps to CATALOG_CONNECT`() {
        givenAuthenticatedAs(brandToken)
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            FalseOosDetectionResult(
                shouldShowBanner = true,
                falseOosCount = CATALOG_CONNECT_FALSE_OOS_COUNT,
                topProduct = TopProduct(
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    productName = PLACEHOLDER_PRODUCT_NAME,
                    productOptionName = PLACEHOLDER_PRODUCT_OPTION_NAME,
                ),
                falseOosProducts = listOf(),
                inventorySource = InventorySource.CATALOG_CONNECT,
                isAutoSyncIneligible = false,
            ),
        )

        val response = action.getBanner()

        assertThat(response.inventorySource).isEqualTo(FalseOosInventorySource.CATALOG_CONNECT)
    }

    @Test
    fun `maker-editor session editing as brand resolves the brand token via brandOrEditAsBrandToken`() {
        // SessionData.brandOrEditAsBrandToken is an interface default property computed as
        // `brandToken ?: editingAsBrandToken`. Stubbing the computed property doesn't intercept
        // the underlying field reads, so we stub both underlying fields directly.
        givenSession(brandToken = null, editingAsBrandToken = brandToken)
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            FalseOosDetectionResult(
                shouldShowBanner = false,
                falseOosCount = CONTROL_GROUP_FALSE_OOS_COUNT,
                topProduct = null,
                falseOosProducts = listOf(),
                inventorySource = null,
                isAutoSyncIneligible = false,
            ),
        )

        action.getBanner()

        assertThat(fakeFalseOosDetectionService.detectFalseOosCalls).containsExactly(brandToken)
    }

    @Test
    fun `authenticated request without brand token throws forbidden`() {
        givenSession(brandToken = null, editingAsBrandToken = null)

        assertThatThrownBy { action.getBanner() }.isForbidden()

        assertThat(fakeFalseOosDetectionService.detectFalseOosCalls).isEmpty()
    }

    private fun givenAuthenticatedAs(brand: Token<BRAND>) {
        givenSession(brandToken = brand, editingAsBrandToken = null)
    }

    /**
     * Stub `brandToken`, `editingAsBrandToken`, and the computed `brandOrEditAsBrandToken`
     * (= `brandToken ?: editingAsBrandToken`) all at once. `brandOrEditAsBrandToken` is an
     * interface default property; depending on the mockk dispatch, either the property stub or
     * the default getter's underlying reads will resolve the value, so stub all three.
     */
    private fun givenSession(brandToken: Token<BRAND>?, editingAsBrandToken: Token<BRAND>?) {
        val effectiveBrandToken = brandToken ?: editingAsBrandToken
        every { sessionDataProvider.getOrThrow() } returns mockk<CoreSessionData> {
            every { this@mockk.brandToken } returns brandToken
            every { this@mockk.editingAsBrandToken } returns editingAsBrandToken
            every { brandOrEditAsBrandToken } returns effectiveBrandToken
        }
    }

    /**
     * Fake wrapper around a relaxed mockk [FalseOosDetectionService] that records each
     * detectFalseOos invocation so tests can assert on call counts and arguments without using
     * verify().
     */
    private class FakeFalseOosDetectionService {
        val mock: FalseOosDetectionService = mockk(relaxed = true)
        val detectFalseOosCalls: MutableList<Token<BRAND>> = mutableListOf()
        private val responsesByBrand: MutableMap<Token<BRAND>, FalseOosDetectionResult> = mutableMapOf()

        init {
            every { mock.detectFalseOos(any()) } answers {
                val brandToken = firstArg<Token<BRAND>>()
                detectFalseOosCalls += brandToken
                responsesByBrand.getValue(brandToken)
            }
        }

        fun stubDetectFalseOos(brandToken: Token<BRAND>, result: FalseOosDetectionResult) {
            responsesByBrand[brandToken] = result
        }
    }

    /**
     * Fake wrapper around a relaxed mockk [FalseOosInventoryDataLoader] that records each lookup and
     * lets a test seed the display image for an option. Defaults to an empty map (no image).
     */
    private class FakeFalseOosInventoryDataLoader {
        val mock: FalseOosInventoryDataLoader = mockk(relaxed = true)
        val loadCalls: MutableList<List<Token<PRODUCT_OPTION>>> = mutableListOf()
        private val imageUrlsByToken: MutableMap<Token<PRODUCT_OPTION>, String> = mutableMapOf()

        init {
            every { mock.loadInventoryByProductOptionToken(any()) } answers {
                val tokens = firstArg<List<Token<PRODUCT_OPTION>>>()
                loadCalls += tokens
                tokens.mapNotNull { token ->
                    imageUrlsByToken[token]?.let { token to it.toQuantities() }
                }.toMap()
            }
        }

        fun stubImageUrl(productOptionToken: Token<PRODUCT_OPTION>, imageUrl: String) {
            imageUrlsByToken[productOptionToken] = imageUrl
        }

        private fun String.toQuantities(): FalseOosInventoryQuantities = FalseOosInventoryQuantities(
            onHandInventory = ProtoInventoryQuantity(),
            committedInventory = ProtoInventoryQuantity(),
            imageUrl = this,
        )
    }
}

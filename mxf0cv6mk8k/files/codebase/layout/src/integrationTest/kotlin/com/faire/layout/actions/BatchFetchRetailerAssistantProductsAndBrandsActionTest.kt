package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.ServiceAccount
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.misk.authentication.UserSessionAuthorizationInterceptorTestModule
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val REQUIRED_CAPABILITIES = setOf(CapabilityEnum.VIEW_PRODUCT)

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class BatchFetchRetailerAssistantProductsAndBrandsActionTest {
    @MiskTestModule
    val module = TestModule()

    class TestModule : ReusableTestModule() {
        override fun configure() {
            install(TestLayoutAppModule())
            install(UserSessionAuthorizationInterceptorTestModule())
        }
    }

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `returns products and their brands for AI Tools callers`() {
        val brand = testSetupHelper.createBrand(name = "Brand Co")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Stoneware mug")

        val response = aiToolsDelegatedFor(retailerUserTesterFactory.create())
            .batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(productTokens = listOf(product.token.id)),
            )

        assertThat(response.productsByToken.getValue(product.token.id).basic!!.name).isEqualTo("Stoneware mug")
        assertThat(response.brandsByToken.getValue(brand.token.id).name).isEqualTo("Brand Co")
        assertThat(response.hiddenOrUnknownProductTokens).isEmpty()
    }

    @Test
    fun `falls back to original product name and description when machine-translated text is blank`() {
        val brand = testSetupHelper.createBrand(name = "Brand Co")
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Stoneware mug",
            description = "Original hand-thrown mug.",
            machineTranslatedEnglishName = "",
            machineTranslatedEnglishDescription = "   ",
        )

        val response = aiToolsDelegatedFor(retailerUserTesterFactory.create())
            .batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(productTokens = listOf(product.token.id)),
            )

        with(response.productsByToken.getValue(product.token.id).basic!!) {
            assertThat(name).isEqualTo("Stoneware mug")
            assertThat(description).isEqualTo("Original hand-thrown mug.")
        }
    }

    @Test
    fun `rejects AI Tools callers missing the VIEW_PRODUCT capability`() {
        val caller = aiToolsDelegatedFor(
            retailerUserTester = retailerUserTesterFactory.create(),
            capabilities = setOf(),
        )

        assertThatThrownBy {
            caller.batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            )
        }.isForbidden("Missing capabilities: [${CapabilityEnum.VIEW_PRODUCT.name}]")
    }

    @Test
    fun `rejects callers other than the AI Tools service accounts`() {
        val retailer = retailerUserTesterFactory.create().apply { setCapabilities(REQUIRED_CAPABILITIES) }

        assertThatThrownBy {
            retailer.batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            )
        }.isUnauthorized()
    }

    @Test
    fun `rejects a retailer session delegated to a service account other than AI Tools`() {
        val delegated = retailerUserTesterFactory.createDelegatedToServiceAccount(
            retailerUserTester = retailerUserTesterFactory.create(),
            serviceAccountName = ServiceAccount.DECAGON.name,
        ).apply { setCapabilities(REQUIRED_CAPABILITIES) }

        assertThatThrownBy {
            delegated.batchFetchRetailerAssistantProductsAndBrands(BatchFetchRetailerAssistantProductsAndBrandsRequest())
        }.isUnauthorized()
    }

    @Test
    fun `rejects more than 20 options per product`() {
        assertThatThrownBy {
            aiToolsDelegatedFor(retailerUserTesterFactory.create()).batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(maxOptionsPerProduct = 21),
            )
        }.isBadRequest()
    }

    @Test
    fun `rejects an options cap that decodes as a negative number`() {
        assertThatThrownBy {
            aiToolsDelegatedFor(retailerUserTesterFactory.create()).batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(maxOptionsPerProduct = -1),
            )
        }.isBadRequest()
    }

    @Test
    fun `rejects more than 200 product tokens`() {
        val productTokens = List(201) { Token.generate<PRODUCT>().id }

        assertThatThrownBy {
            aiToolsDelegatedFor(retailerUserTesterFactory.create()).batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(productTokens = productTokens),
            )
        }.isBadRequest()
    }

    @Test
    fun `returns products with empty brands when includeBrands is false`() {
        val brand = testSetupHelper.createBrand(name = "Brand Co")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Stoneware mug")

        val response = aiToolsDelegatedFor(retailerUserTesterFactory.create())
            .batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    productTokens = listOf(product.token.id),
                    includeBrands = false,
                ),
            )

        with(response) {
            assertThat(productsByToken.getValue(product.token.id).basic!!.name).isEqualTo("Stoneware mug")
            assertThat(brandsByToken).isEmpty()
            assertThat(hiddenOrUnknownProductTokens).isEmpty()
            assertThat(hiddenOrUnknownBrandTokens).isEmpty()
        }
    }

    @Test
    fun `rejects brandTokens when includeBrands is false`() {
        assertThatThrownBy {
            aiToolsDelegatedFor(retailerUserTesterFactory.create()).batchFetchRetailerAssistantProductsAndBrands(
                BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    brandTokens = listOf(Token.generate<BRAND>().id),
                    includeBrands = false,
                ),
            )
        }.isBadRequest("brandTokens must be empty when includeBrands is false")
    }

    private fun aiToolsDelegatedFor(
        retailerUserTester: RetailerUserTester,
        capabilities: Set<CapabilityEnum> = REQUIRED_CAPABILITIES,
    ): RetailerUserTester {
        return retailerUserTesterFactory.createDelegatedToServiceAccount(
            retailerUserTester = retailerUserTester,
            serviceAccountName = ServiceAccount.AI_TOOLS.name,
        ).apply { setCapabilities(capabilities) }
    }
}

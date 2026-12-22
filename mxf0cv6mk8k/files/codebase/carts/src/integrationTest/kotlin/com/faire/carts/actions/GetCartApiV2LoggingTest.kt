package com.faire.carts.actions

import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.carts.CartSetting.ANDROID_BRAND_CART_REPOSITORY_CACHE_260213
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_LOGGING_KEY
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_NON_PAGINATED
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_PAGINATED
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ForTests
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.misk.web.HttpActionResourceNameContainer
import com.faire.scope.ActionLoggingMetadata
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2LoggingTest {
    @MiskTestModule
    val module = ReusableModules.override(TestCartsAppModule()).with(GetCartApiV2LoggingTestOverrideModule)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedResourceNameContainer: ActionScoped<HttpActionResourceNameContainer?>

    @Inject
    private lateinit var actionScopedLoggingMetadata: ActionScoped<ActionLoggingMetadata>

    @Inject
    private lateinit var actionScopedDataNetworkInterceptor: ActionScopedDataNetworkInterceptor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun resetInterceptBlock() {
        actionScopedDataNetworkInterceptor.interceptBlock = {}
    }

    @Test
    fun `logs retrieval types`() {
        val (retailerUser, brandToken) = setupRetailerWithCartItem()
        val brandTokenId = brandToken.id

        lateinit var recordedContainerName: String
        lateinit var recordedLoggingMetadata: ActionLoggingMetadata
        actionScopedDataNetworkInterceptor.interceptBlock = {
            recordedContainerName = actionScopedResourceNameContainer.get()!!.getResourceName()
            recordedLoggingMetadata = actionScopedLoggingMetadata.get()
        }

        assertThat(
            retailerUser.getCart()
                .brandCarts
                .single()
                .brandToken,
        ).isEqualTo(brandTokenId)

        assertThat(recordedContainerName)
            .isEqualTo("GetCartV2Action#apiGetCart/$GET_CART_RETIEVAL_TYPE_NON_PAGINATED")
        assertThat(recordedLoggingMetadata.first { it.key == GET_CART_RETIEVAL_TYPE_LOGGING_KEY }.value)
            .isEqualTo(GET_CART_RETIEVAL_TYPE_NON_PAGINATED)

        assertThat(
            retailerUser.getCart(maxResults = 1)
                .brandCarts
                .single()
                .brandToken,
        ).isEqualTo(brandTokenId)

        assertThat(recordedContainerName)
            .isEqualTo("GetCartV2Action#apiGetCart/$GET_CART_RETIEVAL_TYPE_PAGINATED")
        assertThat(recordedLoggingMetadata.first { it.key == GET_CART_RETIEVAL_TYPE_LOGGING_KEY }.value)
            .isEqualTo(GET_CART_RETIEVAL_TYPE_PAGINATED)

        assertThat(
            retailerUser.getCart(brandTokens = listOf(brandToken))
                .brandCarts
                .single()
                .brandToken,
        ).isEqualTo(brandTokenId)

        assertThat(recordedContainerName)
            .isEqualTo("GetCartV2Action#apiGetCart/$GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS")
        assertThat(recordedLoggingMetadata.first { it.key == GET_CART_RETIEVAL_TYPE_LOGGING_KEY }.value)
            .isEqualTo(GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS)
    }

    @Test
    fun `android request records android brand cart repository cache setting access`() {
        val (retailerUser, brandToken) = setupRetailerWithCartItem()
        val brandTokenId = brandToken.id
        lateinit var recordedLoggingMetadata: ActionLoggingMetadata

        actionScopedDataNetworkInterceptor.interceptBlock = {
            recordedLoggingMetadata = actionScopedLoggingMetadata.get()
        }

        actionScopedRequestInformationProvider.asRetailerMobileApp {
            assertThat(
                retailerUser.getCart()
                    .brandCarts
                    .single()
                    .brandToken,
            ).isEqualTo(brandTokenId)
        }
        assertThat(recordedLoggingMetadata.map { it.key })
            .contains(recordedActionSettingMetadataKey(ANDROID_BRAND_CART_REPOSITORY_CACHE_260213.name))
    }

    @Test
    fun `ios request does not record android brand cart repository cache setting access`() {
        val (retailerUser, brandToken) = setupRetailerWithCartItem()
        val brandTokenId = brandToken.id
        lateinit var recordedLoggingMetadata: ActionLoggingMetadata

        actionScopedDataNetworkInterceptor.interceptBlock = {
            recordedLoggingMetadata = actionScopedLoggingMetadata.get()
        }

        actionScopedRequestInformationProvider.asRetailerMobileApp(appOs = APP_OS_IOS) {
            assertThat(
                retailerUser.getCart()
                    .brandCarts
                    .single()
                    .brandToken,
            ).isEqualTo(brandTokenId)
        }
        assertThat(recordedLoggingMetadata.map { it.key })
            .doesNotContain(recordedActionSettingMetadataKey(ANDROID_BRAND_CART_REPOSITORY_CACHE_260213.name))
    }

    @Singleton
    class ActionScopedDataNetworkInterceptor @Inject constructor() : NetworkInterceptor {
        var interceptBlock: () -> Unit = {}

        override fun intercept(chain: NetworkChain) {
            try {
                chain.proceed(chain.httpCall)
            } finally {
                interceptBlock()
            }
        }

        @Singleton
        class Factory @Inject internal constructor(
            private val actionScopedDataNetworkInterceptor: ActionScopedDataNetworkInterceptor,
        ) : NetworkInterceptor.Factory {
            override fun create(action: Action): NetworkInterceptor = actionScopedDataNetworkInterceptor
        }
    }

    private fun recordedActionSettingMetadataKey(settingName: String): String {
        return "faire.recorded_action_settings.$settingName"
    }

    private fun setupRetailerWithCartItem(): Pair<RetailerUserTester, Token<BRAND>> {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 30L)
        return retailerUser to brand.token
    }
}

private object GetCartApiV2LoggingTestOverrideModule : KAbstractModule() {
    override fun configure() {
        multibind<NetworkInterceptor.Factory>(ForTests::class)
            .to<GetCartApiV2LoggingTest.ActionScopedDataNetworkInterceptor.Factory>()
    }
}

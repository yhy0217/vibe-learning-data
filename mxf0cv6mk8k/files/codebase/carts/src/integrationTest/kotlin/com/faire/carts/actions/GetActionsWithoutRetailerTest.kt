package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.CreateCartRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.carts.CartV2
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.recommendations.activity.UserInteractionEvent
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetActionsWithoutRetailerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var createCartAction: CreateCartAction

    @Inject
    private lateinit var backendOnlyRetailerFactory: BackendOnlyRetailer.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var backendOnlyRetailer: BackendOnlyRetailer

    @BeforeEach
    fun setup() {
        retailerToken = Token.generate()
        backendOnlyRetailer = backendOnlyRetailerFactory.create(retailerToken)
    }

    @Test
    fun `empty cart can be fetched without a retailer`() {
        val cartToken = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailerToken.id,
            ),
        ).token!!.toToken<CART>()

        val cart = backendOnlyRetailer.getCart(cartToken)
        assertThat(cart.token).isEqualTo(cartToken.id)
        assertThat(cart.brandCarts).isEmpty()

        assertThat(eventBus.takeEvents<UserInteractionEvent>().single().userInteraction.cartInteraction!!.cartToken)
            .isEqualTo(cartToken.id)
    }

    @Test
    fun `GetBrandsInCart can be called without a retailer`() {
        val cartToken = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailerToken.id,
            ),
        ).token!!.toToken<CART>()

        val response = backendOnlyRetailer.getBrandsInCart(cartToken)
        assertThat(response.brandInfo).isEmpty()
    }

    private class BackendOnlyRetailer(
        private val factory: Factory,
        private val basicUser: BasicUser,
    ) : BaseUserTester() {
        override val actionScope = factory.actionScope
        override val requestInformationProvider = factory.requestScopedRequestInformationProvider
        override val sessionDataProvider = factory.sessionDataProvider
        override val interceptorChainEmulator = factory.interceptorChainEmulator
        override val webActionResponseMarshaller = factory.webActionResponseMarshaller
        override val injectorProvider = factory.injectorProvider
        override val userToken: Token<USER> get() = basicUser.token!!.toToken()

        override fun setSessionData(): SessionData {
            return factory.sessionDataProvider.set(basicUser, isEmployeeImpersonating = false)
        }

        fun getCart(cartToken: Token<CART>): CartV2 {
            return wrapAuthenticated(factory.getCartV2Action).apiGetCart(
                cartToken = cartToken.id,
                brandTokens = listOf(),
                sortBrandCartsBy = null,
                shippingMethodType = null,
                savedForLater = null,
                cursor = null,
                maxResults = null,
                query = null,
                isSideCart = false,
                isBestOfFaire = null,
                hasFbfBenefits = null,
                includeOnlySelectedItemsInTotals = null,
                includeOnlySelectedItems = null,
            )
        }

        fun getBrandsInCart(cartToken: Token<CART>): GetBrandsInCartResponse {
            return wrapAuthenticated(factory.getBrandsInCartAction).getBrandsInCart(cartToken.id, listOf())
        }

        @Singleton
        class Factory @Inject internal constructor(
            internal val actionScope: ActionScope,
            internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
            internal val sessionDataProvider: TestSessionDataProvider,
            internal val interceptorChainEmulator: InterceptorChainEmulator,
            internal val webActionResponseMarshaller: WebActionResponseMarshaller,
            internal val injectorProvider: Provider<Injector>,
            internal val clock: Clock,
            internal val getCartV2Action: GetCartV2Action,
            internal val getBrandsInCartAction: GetBrandsInCartAction,
        ) {
            fun create(retailerToken: Token<RETAILER>, localeKey: LocaleKey = LocaleKey.ENGLISH): BackendOnlyRetailer {
                val basicUser = BasicUser(
                    type = User.Type.USER,
                    token = Token.generate<USER>().id,
                    retailerToken = retailerToken.id,
                    firstName = "John",
                    lastName = "Doe",
                    localeKey = localeKey.toProto(),
                    emailAddress = UUID.randomUUID().toString() + "+testuser@faire.com",
                    active = true,
                    blacklisted = false,
                    isEmployee = false,
                    roles = listOf(),
                    profileImage = Image(
                        token = Token.generate<IMAGE>().id,
                        url = "https://cdn.faire.com/fastly/profile_image.png",
                    ),
                    createdAt = clock.currentTimeMillis(),
                    updatedAt = clock.currentTimeMillis(),
                )

                return BackendOnlyRetailer(this, basicUser)
            }
        }
    }
}

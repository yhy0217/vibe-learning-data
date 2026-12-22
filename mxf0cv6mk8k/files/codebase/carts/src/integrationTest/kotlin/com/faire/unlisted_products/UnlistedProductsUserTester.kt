package com.faire.unlisted_products

import com.faire.address.Country
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.AcceptUnlistedProductsRequest
import com.faire.carts.proto.AcceptUnlistedProductsResponse
import com.faire.carts.proto.AssociateUnlistedProductsRequest
import com.faire.carts.proto.AssociateUnlistedProductsRequest.BrandOrderTokenCartTokenPair
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsRequest
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsResponse
import com.faire.carts.proto.GetUnlistedProductCountRequest
import com.faire.carts.proto.GetUnlistedProductsRequest
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.RejectUnlistedProductsRequest
import com.faire.carts.proto.RejectUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.orders.events.BrandOrderEvent
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.unlisted_products.actions.AcceptUnlistedProductsAction
import com.faire.unlisted_products.actions.AssociateUnlistedProductsAction
import com.faire.unlisted_products.actions.CreateOrUpdateUnlistedProductsAction
import com.faire.unlisted_products.actions.GetUnlistedProductCountAction
import com.faire.unlisted_products.actions.GetUnlistedProductsAction
import com.faire.unlisted_products.actions.RejectUnlistedProductsAction
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import org.joda.time.DateTime
import java.util.UUID

internal class UnlistedProductsUserTester(
    private val factory: Factory,
    private val basicUser: BasicUser,
    private val testSetupHelper: TestSetupHelper,
) : BaseUserTester() {
    private val createOrUpdateUnlistedProductsAction = wrapAuthenticated(factory.createOrUpdateUnlistedProductsAction)
    private val getUnlistedProductsAction = wrapAuthenticated(factory.getUnlistedProductsAction)
    private val acceptUnlistedProductsAction = wrapAuthenticated(factory.acceptUnlistedProductsAction)
    private val rejectUnlistedProductsAction = wrapAuthenticated(factory.rejectUnlistedProductsAction)
    private val getUnlistedProductCountAction = wrapAuthenticated(factory.getUnlistedProductCountAction)
    private val associateUnlistedProductsAction = wrapAuthenticated(factory.associateUnlistedProductsAction)

    override val actionScope = factory.actionScope
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val sessionDataProvider = factory.sessionDataProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    override fun setSessionData(): SessionData {
        return factory.sessionDataProvider.set(
            basicUser,
            isEmployeeImpersonating = false,
            retailerToken = basicUser.retailerToken?.toToken(),
            brandToken = basicUser.brandToken?.toToken(),
        )
    }

    fun getRetailerToken(): Token<RETAILER> {
        return basicUser.retailerToken!!.toToken()
    }

    fun getBrandToken(): Token<BRAND> {
        return basicUser.brandToken!!.toToken()
    }

    fun createOrUpdateUnlistedProducts(
        cartToken: Token<CART>?,
        brandToken: Token<BRAND>?,
        unlistedProducts: List<UnlistedProduct>,
    ): CreateOrUpdateUnlistedProductsResponse {
        val request = CreateOrUpdateUnlistedProductsRequest(
            cartToken = cartToken?.id,
            brandToken = brandToken?.id,
            unlistedProducts = unlistedProducts,
        )

        return createOrUpdateUnlistedProductsAction.createOrUpdateUnlistedProducts(request)
    }

    fun getUnlistedProducts(
        cartToken: Token<CART>? = null,
        brandOrderToken: Token<BRAND_ORDER>? = null,
    ): GetUnlistedProductsResponse {
        return getUnlistedProductsAction.getUnlistedProducts(
            cartToken = cartToken,
            brandOrderToken = brandOrderToken,
        )
    }

    fun internalGetUnlistedProducts(
        cartToken: Token<CART>? = null,
        brandOrderToken: Token<BRAND_ORDER>? = null,
    ): GetUnlistedProductsResponse {
        return getUnlistedProductsAction.GetUnlistedProducts(
            GetUnlistedProductsRequest(
                retailerToken = basicUser.retailerToken,
                cartToken = cartToken?.id,
                brandOrderToken = brandOrderToken?.id,
            ),
        )
    }

    fun acceptUnlistedProducts(
        unlistedProduct: List<UnlistedProduct>,
    ): AcceptUnlistedProductsResponse {
        val request = AcceptUnlistedProductsRequest(unlistedProducts = unlistedProduct)
        return acceptUnlistedProductsAction.acceptUnlistedProducts(request)
    }

    fun rejectUnlistedProducts(
        unlistedProducts: List<UnlistedProduct>,
    ): RejectUnlistedProductsResponse {
        return rejectUnlistedProductsAction.rejectUnlistedProducts(
            RejectUnlistedProductsRequest(unlistedProducts),
        )
    }

    fun getUnlistedProductCount(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        states: List<UnlistedProduct.State> = listOf(),
    ): Map<Token<BRAND_ORDER>, Long> {
        return getUnlistedProductCountAction.GetUnlistedProductCount(
            GetUnlistedProductCountRequest(
                brandOrderTokens = brandOrderTokens.map { it.id },
                states = states,
            ),
        ).unlistedProductCountByBrandOrderToken.mapKeys { it.key.toToken() }
    }

    fun associateUnlistedProducts(associations: List<BrandOrderTokenCartTokenPair>) {
        associateUnlistedProductsAction.AssociateUnlistedProducts(
            AssociateUnlistedProductsRequest(associations),
        )
    }

    fun orderUnlistedProducts(
        unlistedProducts: List<UnlistedProduct>,
        originalPreorderShipDate: DateTime? = null,
    ): BrandOrderEvent {
        val cartToken = unlistedProducts.first().cartToken!!.toToken<CART>()
        val brandToken = unlistedProducts.first().brandToken!!.toToken<BRAND>()
        val retailerToken = getRetailerToken()
        val brandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            originalPreorderShipDate = originalPreorderShipDate,
        )
        associateUnlistedProducts(
            listOf(
                BrandOrderTokenCartTokenPair(
                    brandOrderToken = brandOrder.token.id,
                    cartToken = cartToken.id,
                    brandToken = brandToken.id,
                ),
            ),
        )

        return brandOrder
    }

    @Singleton
    internal class Factory @Inject constructor(
        internal val actionScope: ActionScope,
        internal val clock: Clock,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val injectorProvider: Provider<Injector>,
        internal val createOrUpdateUnlistedProductsAction: CreateOrUpdateUnlistedProductsAction,
        internal val getUnlistedProductsAction: GetUnlistedProductsAction,
        internal val acceptUnlistedProductsAction: AcceptUnlistedProductsAction,
        internal val rejectUnlistedProductsAction: RejectUnlistedProductsAction,
        internal val getUnlistedProductCountAction: GetUnlistedProductCountAction,
        internal val associateUnlistedProductsAction: AssociateUnlistedProductsAction,
        internal val retailerUserTesterFactory: RetailerUserTester.Factory,
        internal val testSetupHelper: TestSetupHelper,
    ) {

        fun createRetailer(retailerToken: Token<RETAILER>? = null): UnlistedProductsUserTester {
            return createUser(retailerToken = retailerToken ?: retailerUserTesterFactory.create(Country.USA).retailerToken)
        }

        fun createBrand(
            brandToken: Token<BRAND> = Token.generate(),
        ): UnlistedProductsUserTester {
            return createUser(brandToken = brandToken)
        }

        fun createBasicUser(): UnlistedProductsUserTester {
            return createUser()
        }

        private fun createUser(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            firstName: String = "Test",
            lastName: String = "User",
            emailAddress: String = UUID.randomUUID().toString() + "+testuser@faire.com",
            userToken: Token<USER> = Token.generate(),
            brandToken: Token<BRAND>? = null,
            retailerToken: Token<RETAILER>? = null,
        ): UnlistedProductsUserTester {
            val basicUser = BasicUser(
                type = User.Type.USER,
                token = userToken.id,
                brandToken = brandToken?.id,
                retailerToken = retailerToken?.id,
                firstName = firstName,
                lastName = lastName,
                localeKey = localeKey.toProto(),
                emailAddress = emailAddress,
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

            return UnlistedProductsUserTester(this, basicUser, testSetupHelper)
        }
    }
}

package com.faire.carts.test

import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.actions.GetCartContextPanelAction
import com.faire.carts.actions.UpdateBrandInvoiceOrPurchaseOrderCartAction
import com.faire.carts.actions.UpdateCartV2Action
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartResponse
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.context_panel.GetCartContextPanelResponse
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.User
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import java.util.UUID

internal class BrandUserTester(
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

    private val updateCartAction = wrapAuthenticated(factory.updateCartV2Action)
    private val updateBrandInvoiceCartAction = wrapAuthenticated(factory.updateBrandInvoiceOrPurchaseOrderCartAction)
    private val getCartContextPanelAction = wrapAuthenticated(factory.getCartContextPanelAction)

    fun updateCart(cartToken: Token<CART>, request: UpdateCartRequestV2): UpdateCartResponseV2 {
        return updateCartAction.apiUpdateCart(cartToken, request)
    }

    fun addToBrandInvoiceCart(
        cartToken: Token<CART>,
        product: ProductEvent? = null, // productToken can be null in create-draft-order API.
        productOption: ProductOptionEvent,
        quantity: Long = 1L,
        includesTester: Boolean? = null,
        customizations: List<ItemCustomization> = listOf(),
        requestedShipDates: Map<String, Long> = mapOf(),
        isForBrandInvoice: Boolean = false,
    ): Pair<UpdateRequestCartItem, String> {
        val cartItemForUpdate = UpdateRequestCartItem(
            productToken = product?.token?.id,
            productOptionToken = productOption.token.id,
            brandToken = productOption.brandToken.id,
            quantity = quantity,
            customizations = customizations,
            savedForLater = false,
            includesTester = includesTester,
        )

        val updateResponse = updateBrandInvoiceCart(
            UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                token = cartToken.id,
                items = listOf(cartItemForUpdate),
                requestedShipDates = requestedShipDates,
                isForBrandInvoice = isForBrandInvoice,
            ),
        )
        return Pair(cartItemForUpdate, updateResponse.brandData.single().updatedItemTokens.single())
    }

    fun updateBrandInvoiceCart(
        request: UpdateBrandInvoiceOrPurchaseOrderCartRequest,
    ): UpdateBrandInvoiceOrPurchaseOrderCartResponse {
        return updateBrandInvoiceCartAction.UpdateBrandInvoiceOrPurchaseOrderCart(request)
    }

    fun getCartContextPanel(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): GetCartContextPanelResponse {
        return getCartContextPanelAction.getCartContextPanel(
            brandToken = brandToken,
            retailerToken = retailerToken,
        )
    }

    override fun setSessionData(): SessionData {
        return factory.sessionDataProvider.set(
            basicUser,
            isEmployeeImpersonating = false,
        )
    }

    @Singleton
    internal class Factory @Inject constructor(
        internal val updateCartV2Action: UpdateCartV2Action,
        internal val updateBrandInvoiceOrPurchaseOrderCartAction: UpdateBrandInvoiceOrPurchaseOrderCartAction,
        internal val createCartAction: CreateCartAction,
        internal val getCartContextPanelAction: GetCartContextPanelAction,
        internal val actionScope: ActionScope,
        internal val clock: Clock,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val injectorProvider: Provider<Injector>,
        private val testSetupHelper: TestSetupHelper,
    ) {
        // Only valid LocaleKeys are the ones defined in BRAND_AVAILABLE_LOCALES_V2
        fun create(localeKey: LocaleKey = LocaleKey.ENGLISH, brandToken: Token<BRAND>? = null): BrandUserTester {
            val basicUser = BasicUser(
                type = User.Type.BRAND_USER,
                token = Token.generate<USER>().id,
                brandToken = brandToken?.id,
                firstName = "Brandy",
                lastName = "",
                localeKey = localeKey.toProto(),
                emailAddress = UUID.randomUUID().toString() + "+branduser@faire.com",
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

            testSetupHelper.createUser(
                token = basicUser.token!!.toToken(),
                emailAddress = basicUser.emailAddress!!,
                imageToken = basicUser.profileImage!!.token!!.toToken(),
                firstName = basicUser.firstName,
                lastName = basicUser.lastName,
                validFullName = "${basicUser.firstName} ${basicUser.lastName}",
                localeKey = localeKey,
            )

            return BrandUserTester(this, basicUser)
        }
    }
}

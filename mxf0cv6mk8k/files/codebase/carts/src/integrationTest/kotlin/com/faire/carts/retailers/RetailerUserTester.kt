package com.faire.carts.retailers

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.address.LegacyStateOrProvince
import com.faire.address.from
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.capabilities.proto.Team
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.AcknowledgeBrandCartNudgeShownAction
import com.faire.carts.actions.AcknowledgeCartItemUpdatesAction
import com.faire.carts.actions.AddOrIncrementCartItemsAction
import com.faire.carts.actions.BatchUpdateCartItemSelectedAction
import com.faire.carts.actions.CheckoutCartAction
import com.faire.carts.actions.ComputeExpectedAddToCartAmountAction
import com.faire.carts.actions.CreateBrandCartReviewRequestAction
import com.faire.carts.actions.CreateBrandCartReviewRequestsAction
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.actions.CreateFaireSourceCartReviewAction
import com.faire.carts.actions.CreateNewBrandInvoiceCartItemsAction
import com.faire.carts.actions.FetchBrandCartWithItemsAction
import com.faire.carts.actions.FilterBrandsInActiveCartAction
import com.faire.carts.actions.GetAbandonedBrandCartNudgeAction
import com.faire.carts.actions.GetAbandonedCartNudgeActionV3
import com.faire.carts.actions.GetBrandCartsAction
import com.faire.carts.actions.GetBrandCartsCollaboratorsAction
import com.faire.carts.actions.GetBrandsInCartAction
import com.faire.carts.actions.GetBrandsInCartWithTotalsAction
import com.faire.carts.actions.GetCartBasicInfoAction
import com.faire.carts.actions.GetCartContextPanelAction
import com.faire.carts.actions.GetCartListSummaryAction
import com.faire.carts.actions.GetCartShippingCostEstimateAction
import com.faire.carts.actions.GetCartSummaryAction
import com.faire.carts.actions.GetCartTokenAction
import com.faire.carts.actions.GetCartV2Action
import com.faire.carts.actions.GetCheckoutSummaryAction
import com.faire.carts.actions.GetFaireSourceCartAction
import com.faire.carts.actions.GetFaireSourceCartPreviewAction
import com.faire.carts.actions.GetFaireSourceCartSummaryAction
import com.faire.carts.actions.GetItemInventoryAction
import com.faire.carts.actions.GetLeanCartAction
import com.faire.carts.actions.GetOrderCartDataAction
import com.faire.carts.actions.GetPotentialBrandCartReviewersAction
import com.faire.carts.actions.GetPotentialBrandCartReviewersActionV2
import com.faire.carts.actions.GetReadyToCheckoutBrandTokensAction
import com.faire.carts.actions.RemoveBrandsFromCartAction
import com.faire.carts.actions.SetBrokerageFeeForBrandCartAction
import com.faire.carts.actions.SetTaxDetailsAction
import com.faire.carts.actions.UpdateCartV2Action
import com.faire.carts.actions.ValidateCartItemsForOrderAction
import com.faire.carts.nudges.purchasability.GetRecentlyPurchasableCartItemAction
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest
import com.faire.carts.proto.AcknowledgeBrandCartNudgedShadowRequest
import com.faire.carts.proto.AddOrIncrementCartItemsRequest
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.CartItemTaxDetails
import com.faire.carts.proto.CheckoutCartRequest
import com.faire.carts.proto.CheckoutCartResponse
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowRequest
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.proto.CreateFaireSourceCartReviewResponse
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsRequest
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsResponse
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsRequest
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsResponse
import com.faire.carts.proto.FetchBrandCartWithItemsRequest
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.proto.GetAbandonedBrandCartNudgeV3Request
import com.faire.carts.proto.GetCartBasicInfoRequest
import com.faire.carts.proto.GetCartBasicInfoResponse
import com.faire.carts.proto.GetCartListSummaryResponse
import com.faire.carts.proto.GetCartShippingCostEstimateRequest
import com.faire.carts.proto.GetCartShippingCostEstimateResponse
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.carts.proto.GetItemInventoryRequest
import com.faire.carts.proto.GetLeanCartRequest
import com.faire.carts.proto.GetLeanCartResponse
import com.faire.carts.proto.GetOrderCartDataRequest
import com.faire.carts.proto.GetOrderCartDataResponse
import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensRequest
import com.faire.carts.proto.GetRecentlyPurchasableCartItemRequest
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.SetTaxDetailsRequest
import com.faire.carts.proto.UnlistedProduct
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.carts.proto.ValidateCartItemsForOrderResponse
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.common.test.ForTests
import com.faire.common.toToken
import com.faire.core.context_panel.GetCartContextPanelResponse
import com.faire.core.inject.seedMapEntry
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
import com.faire.proto.carts.AcknowledgeBrandCartNudgedResponse
import com.faire.proto.carts.AcknowledgeCartItemUpdatesRequest
import com.faire.proto.carts.AcknowledgeCartItemUpdatesResponse
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.BatchUpdateCartItemSelectedResponse
import com.faire.proto.carts.BrandCartWithItems
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.CartTokenResponse
import com.faire.proto.carts.CartV2
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest
import com.faire.proto.carts.ComputeExpectedAddToCartAmountResponse
import com.faire.proto.carts.FilterBrandsInActiveCartResponse
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetBrandCartPreviewsListResponse
import com.faire.proto.carts.GetBrandCartsCollaboratorsRequest
import com.faire.proto.carts.GetBrandCartsCollaboratorsResponse
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.carts.GetBrandsInCartWithTotalsResponse
import com.faire.proto.carts.GetFaireSourceCartPreviewResponse
import com.faire.proto.carts.GetFaireSourceCartResponse
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.carts.ItemInventoryResponse
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.carts.RemoveBrandsFromCartRequest
import com.faire.proto.carts.RemoveBrandsFromCartResponse
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.Address
import com.faire.proto.data.BasicUser
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.StateOrProvince
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.data.User
import com.faire.proto.languages.Language
import com.faire.session.SessionsClient
import com.faire.session.SetAccountUserTeamsRequest
import com.faire.shipments.client.FakeShipToAddressClient
import com.faire.unlisted_products.actions.CreateOrUpdateUnlistedProductsAction
import com.faire.writemode.WriteMode
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.web.FakeHttpCall
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import java.util.Optional
import java.util.UUID
import com.faire.carts.proto.TaxDetail as TaxDetailProto

// Disclaimer: These are just countries frequently used in tests.
private val currencyForCountry = mapOf(
    Country.USA to USD,
    Country.GBR to CurrencyUnit.GBP,
    Country.AUS to CurrencyUnit.AUD,
    Country.FRA to CurrencyUnit.EUR,
    Country.NLD to CurrencyUnit.EUR,
    Country.DEU to CurrencyUnit.EUR,
)

internal class RetailerUserTester(
    private val factory: Factory,
    private val testSetupHelper: TestSetupHelper,
    private val basicUser: BasicUser,
    private val initialCartToken: Token<CART>,
    val accountUserToken: Token<ACCOUNT_USER>,
) : BaseUserTester() {
    var cartToken: Token<CART> = initialCartToken
        private set
    var visitId: String = TestSessionDataProvider.DEFAULT_VISIT_ID

    private val clock = factory.clock

    private val getLeanCartAction = wrapAuthenticated(factory.grpcActions.getLeanCartAction)
    private val getCartV2Action = wrapAuthenticated(factory.grpcActions.getCartV2Action)
    private val getBrandCartsAction = wrapAuthenticated(factory.grpcActions.getBrandCartsAction)
    private val getBrandsInCartAction = wrapAuthenticated(factory.grpcActions.getBrandsInCartAction)
    private val filterBrandsInActiveCartAction = wrapAuthenticated(factory.grpcActions.filterBrandsInActiveCartAction)
    private val getBrandsInCartWithTotalsAction = wrapAuthenticated(factory.grpcActions.getBrandsInCartWithTotalsAction)
    private val getBrandCartsCollaboratorsAction =
        wrapAuthenticated(factory.grpcActions.getBrandCartsCollaboratorsAction)
    private val getItemInventoryAction = wrapAuthenticated(factory.grpcActions.getItemInventoryAction)
    private val updateCartV2Action = wrapAuthenticated(factory.grpcActions.updateCartV2Action)
    private val batchUpdateCartItemSelectedAction =
        wrapAuthenticated(factory.grpcActions.batchUpdateCartItemSelectedAction)
    private val getCartBasicInfoAction = wrapAuthenticated(factory.grpcActions.getCartBasicInfoAction)
    private val getReadyToCheckoutBrandTokensAction =
        wrapAuthenticated(factory.grpcActions.getReadyToCheckoutBrandTokensAction)
    private val setTaxDetailsAction = wrapAuthenticated(factory.grpcActions.setTaxDetailsAction)
    private val setBrokerageFeeForBrandCartAction = wrapAuthenticated(factory.grpcActions.setBrokerageFeeForBrandCartAction)
    private val createNewBrandInvoiceCartItemsAction = wrapAuthenticated(
        factory.grpcActions.createNewBrandInvoiceCartItemsAction,
    )
    private val createBrandCartReviewRequestAction = wrapAuthenticated(
        factory.grpcActions.createBrandCartReviewRequestAction,
    )
    private val createBrandCartReviewRequestsAction = wrapAuthenticated(
        factory.grpcActions.createBrandCartReviewRequestsAction,
    )
    private val createFaireSourceCartReviewAction = wrapAuthenticated(
        factory.grpcActions.createFaireSourceCartReviewAction,
    )
    private val getPotentialBrandCartReviewersAction = wrapAuthenticated(
        factory.grpcActions.getPotentialBrandCartReviewersAction,
    )
    private val getPotentialBrandCartReviewersActionV2 = wrapAuthenticated(
        factory.grpcActions.getPotentialBrandCartReviewersActionV2,
    )
    private val computeExpectedAddToCartAmountAction = wrapAuthenticated(
        factory.grpcActions.computeExpectedAddToCartAmountAction,
    )
    private val checkoutCartAction = wrapAuthenticated(factory.grpcActions.checkoutCartAction)
    private val validateItemsForOrderAction = wrapAuthenticated(factory.grpcActions.validateCartItemsForOrderAction)
    private val getOrderCartDataAction = wrapAuthenticated(factory.grpcActions.getOrderCartDataAction)
    private val getAbandonedBrandCartNudgeAction =
        wrapAuthenticated(factory.grpcActions.getAbandonedBrandCartNudgeAction)
    private val getAbandonedCartNudgeActionV3 =
        wrapAuthenticated(factory.grpcActions.getAbandonedCartNudgeActionV3)
    private val getRecentlyPurchasableCartItemAction =
        wrapAuthenticated(factory.grpcActions.getRecentlyPurchasableCartItemAction)
    private val acknowledgeBrandCartNudgeShownAction = wrapAuthenticated(
        factory.grpcActions.acknowledgeBrandCartNudgeShownAction,
    )
    private val fetchBrandCartWithItemsAction = wrapAuthenticated(factory.grpcActions.fetchBrandCartWithItemsAction)
    private val addOrIncrementCartItemsAction = wrapAuthenticated(factory.grpcActions.addOrIncrementCartItemsAction)

    private val getCartContextPanelAction = wrapAuthenticated(factory.grpcActions.getCartContextPanelAction)

    private val getCartShippingCostEstimateAction = factory.grpcActions.getCartShippingCostEstimateAction

    private val createOrUpdateUnlistedProductsAction =
        wrapAuthenticated(factory.grpcActions.createOrUpdateUnlistedProductsAction)

    private val getFaireSourceCartAction = wrapAuthenticated(factory.grpcActions.getFaireSourceCartAction)
    private val getFaireSourceCartPreviewAction = wrapAuthenticated(factory.grpcActions.getFaireSourceCartPreviewAction)

    private val getCartListSummaryAction = wrapAuthenticated(factory.grpcActions.getCartListSummaryAction)

    private val getCartSummaryAction = wrapAuthenticated(factory.grpcActions.getCartSummaryAction)
    private val getFaireSourceCartSummaryAction = wrapAuthenticated(factory.grpcActions.getFaireSourceCartSummaryAction)
    private val getCheckoutSummaryAction = wrapAuthenticated(factory.grpcActions.getCheckoutSummaryAction)

    private val removeBrandsFromCartAction = wrapAuthenticated(factory.grpcActions.removeBrandsFromCartAction)

    private val getCartTokenAction = wrapAuthenticated(factory.grpcActions.getCartToken)

    private val acknowledgeCartItemUpdatesAction =
        wrapAuthenticated(factory.grpcActions.acknowledgeCartItemUpdatesAction)

    override val actionScope = factory.actionScope
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val sessionDataProvider = factory.sessionDataProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val networkInterceptorFactories: List<NetworkInterceptor.Factory> = factory.networkInterceptorFactories
    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    override fun setSessionData(): SessionData {
        return factory.sessionDataProvider.set(
            basicUser,
            isEmployeeImpersonating = false,
            accountUserToken = accountUserToken,
            retailerToken = basicUser.retailerToken?.toToken(),
            visitId = visitId,
        )
    }

    private fun setReadOnlySessionData(): SessionData {
        return factory.sessionDataProvider.set(
            basicUser,
            isEmployeeImpersonating = false,
            accountUserToken = accountUserToken,
            retailerToken = basicUser.retailerToken?.toToken(),
            visitId = visitId,
            writeMode = WriteMode.WRITE_MODE_RO,
        )
    }

    internal fun getBasicUser(): BasicUser {
        return this.basicUser
    }

    fun getLeanCart(brandTokens: Collection<Token<BRAND>> = setOf()): GetLeanCartResponse {
        return getLeanCartAction.GetLeanCart(GetLeanCartRequest(token = cartToken.id, brandTokens = brandTokens.map { it.id }))
    }

    fun getCart(
        cartToken: Token<CART> = this.cartToken,
        brandTokens: List<Token<BRAND>> = listOf(),
        sortBrandCartsBy: BrandCartsSortBy? = null,
        shippingMethodType: ShippingMethod.ShippingMethodType? = null,
        savedForLater: Boolean? = null,
        cursor: String? = null,
        maxResults: Int? = null,
        query: String? = null,
        isSideCart: Boolean = false,
        isBestOfFaire: Boolean? = null,
        hasFbfBenefits: Boolean? = null,
        includeOnlySelectedItemsInTotals: Boolean? = null,
        includeOnlySelectedItems: Boolean? = null,
    ): CartV2 {
        return getCartV2Action.apiGetCart(
            cartToken = cartToken.id,
            brandTokens = brandTokens.map { it.id },
            sortBrandCartsBy = sortBrandCartsBy,
            shippingMethodType = shippingMethodType,
            savedForLater = savedForLater,
            cursor = cursor,
            maxResults = maxResults,
            query = query,
            isSideCart = isSideCart,
            isBestOfFaire = isBestOfFaire,
            hasFbfBenefits = hasFbfBenefits,
            includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }

    fun getBrandCarts(
        filterBrandCartsByKeys: List<String>? = null,
        cursor: String? = null,
        maxResults: Int? = 20,
        query: String? = null,
    ): GetBrandCartPreviewsListResponse {
        return getBrandCartsAction.getBrandCarts(
            filterBrandCartsByKeys = filterBrandCartsByKeys,
            cursor = cursor,
            maxResults = maxResults,
            query = query,
        )
    }

    fun getBrandCartsCollaborators(request: GetBrandCartsCollaboratorsRequest): GetBrandCartsCollaboratorsResponse {
        return getBrandCartsCollaboratorsAction.GetBrandCartsCollaborators(request)
    }

    fun getItemInventory(
        cartToken: Token<CART> = this.cartToken,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): ItemInventoryResponse {
        return getItemInventoryAction.GetItemInventory(
            GetItemInventoryRequest(
                cartToken = cartToken.id,
                brandTokens = brandTokens.map { it.id },
            ),
        )
    }

    fun getAbandonedBrandCartNudge(cartToken: Token<CART>): AbandonedBrandCartNudgeResponse {
        return getAbandonedBrandCartNudgeAction.GetAbandonedBrandCartNudge(
            GetAbandonedBrandCartNudgeRequest(cartToken = cartToken.id),
        )
    }

    fun getAbandonedBrandCartNudgeV3(cartToken: Token<CART>): GetAbandonedBrandCartNudgeV3Response {
        return getAbandonedCartNudgeActionV3.GetAbandonedBrandCartNudgeV3(
            GetAbandonedBrandCartNudgeV3Request(cartToken = cartToken.id),
        )
    }

    fun getRecentlyPurchasableCartItem(): GetRecentlyPurchasableCartItemResponse {
        return getRecentlyPurchasableCartItemAction.GetRecentlyPurchasableCartItem(
            GetRecentlyPurchasableCartItemRequest(retailerToken = retailerToken.id),
        )
    }

    fun acknowledgeBrandCartNudged(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>? = null,
        nudgeType: AcknowledgeBrandCartNudgedRequest.NudgeType? = null,
    ): AcknowledgeBrandCartNudgedResponse {
        return acknowledgeBrandCartNudgeShownAction.AcknowledgeBrandCartNudged(
            AcknowledgeBrandCartNudgedShadowRequest(
                cartToken = cartToken.id,
                request = AcknowledgeBrandCartNudgedRequest(
                    brandToken = brandToken?.id,
                    nudgeType = nudgeType,
                ),
            ),
        )
    }

    fun getBrandCartToken(
        brandToken: Token<BRAND>,
        cartToken: Token<CART> = this.cartToken,
    ): Token<BRAND_CART> {
        return getBrandCart(brandToken, cartToken)!!.brandCart!!.token!!.toToken()
    }

    fun getBrandCart(brandToken: Token<BRAND>, cartToken: Token<CART> = this.cartToken): BrandCartWithItems? {
        val request = FetchBrandCartWithItemsRequest(
            token = cartToken.id,
            brandTokens = listOf(brandToken.id),
        )
        return fetchBrandCartWithItemsAction.FetchBrandCartWithItems(request).brandCarts.singleOrNull()
    }

    fun addOrIncrementCartItems(
        cartToken: Token<CART>,
        items: List<IncrementItem>,
    ): AddOrIncrementCartItemsResponse {
        return addOrIncrementCartItemsAction.AddOrIncrementCartItems(
            AddOrIncrementCartItemsRequest(
                cartToken = cartToken.id,
                items = items,
            ),
        )
    }

    fun addToCart(
        product: ProductEvent,
        productOption: ProductOptionEvent,
        quantity: Long = 1L,
        includesTester: Boolean? = null,
        customizations: List<ItemCustomization> = listOf(),
        taxDetails: List<TaxDetailProto> = listOf(),
    ): UpdateCartResponseV2 {
        var appliedIncludesTester: Boolean? = includesTester
        var appliedTesterPrice: FaireMoney? = null
        if (productOption.hasTesters == true) {
            appliedIncludesTester = includesTester ?: true
            appliedTesterPrice = product.testerPrices.first().testerPrice
        }

        val cartItemsForUpdate = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                productToken = product.token.id,
                productOptionToken = productOption.token.id,
                brandToken = productOption.brandToken.id,
                quantity = quantity,
                customizations = customizations,
                savedForLater = false,
                includesTester = appliedIncludesTester,
                testerPrice = appliedTesterPrice,
            ),
        )
        val request = UpdateCartRequestV2(
            items = cartItemsForUpdate,
        )

        val response = updateCartV2Action.apiUpdateCart(cartToken, request)
        // Edge case where updating cart is a no-op
        if (response.updatedBrandData.isEmpty()
            || response.updatedBrandData.flatMap { it.updatedCartItemTokens }.isEmpty()
        ) {
            return response
        }

        // Emulate the behavior of RefreshTaxDetailsEvent.
        setTaxDetailsAction.SetTaxDetails(
            SetTaxDetailsRequest(
                listOf(
                    CartItemTaxDetails(
                        cartItemToken = response.singleAddedItemToken().id,
                        taxDetails = taxDetails,
                    ),
                ),
            ),
        )

        return response
    }

    fun addToCart(
        vararg products: TestSetupProduct,
        cases: Long = 1L,
    ): UpdateCartResponseV2 {
        val itemsForUpdate = products.map { product ->
            val productOption = product.options.single()
            var appliedIncludesTester = false
            var appliedTesterPrice: FaireMoney? = null
            if (productOption.hasTesters == true) {
                appliedIncludesTester = true
                appliedTesterPrice = product.testerPrices.first().testerPrice
            }

            UpdateCartRequestV2.CartItemForUpdate(
                productToken = product.token.id,
                productOptionToken = productOption.token.id,
                brandToken = productOption.brandToken.id,
                quantity = product.unitMultiplier * cases,
                customizations = listOf(),
                savedForLater = false,
                includesTester = appliedIncludesTester,
                testerPrice = appliedTesterPrice,
            )
        }

        return updateCart(itemsForUpdate)
    }

    fun addToCartWithCustomization(
        customizationValue: String,
        cases: Long,
        product: TestSetupProduct,
        productCustomization: ProductEvent.Customization? = null,
    ): UpdateCartResponseV2 {
        val customization = productCustomization ?: product.productEvent.customizations.single()
        return addToCart(
            product.productEvent,
            product.options.single(),
            quantity = product.unitMultiplier * cases,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = customization.type,
                    value_ = customizationValue,
                ),
            ),
        )
    }

    fun updateCart(
        cartItemToken: Token<CART_ITEM>,
        quantity: Long,
    ): UpdateCartResponseV2 {
        val cartItemsForUpdate = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                token = cartItemToken.id,
                quantity = quantity,
            ),
        )
        val request = UpdateCartRequestV2(
            items = cartItemsForUpdate,
        )

        return updateCartV2Action.apiUpdateCart(cartToken, request)
    }

    fun updateCart(
        request: UpdateCartRequestV2,
        cartToken: Token<CART> = this.cartToken,
        autoPopulateBrandCarts: Boolean = true,
    ): UpdateCartResponseV2 {
        val computeBrandCarts = request.brandCarts.isEmpty() &&
            request.items.all { it.brandToken != null } &&
            autoPopulateBrandCarts

        val requestToSend = if (computeBrandCarts) {
            val brandCartsFromItems = request.items
                .groupBy { it.brandToken!! }
                .mapValues { cartItemsForUpdateToBrandCartForUpdate(it.value, request.requestedShipDates[it.key]) }
            val brandCartsWithOnlyShipDates = shipDatesToBrandCartsForUpdate(
                requestedShipDates = request.requestedShipDates.filterNot { brandCartsFromItems.containsKey(it.key) },
            )
            request.copy(
                brandCarts = brandCartsFromItems.values + brandCartsWithOnlyShipDates,
                items = listOf(),
                requestedShipDates = mapOf(),
            )
        } else {
            request
        }

        return updateCartV2Action.apiUpdateCart(cartToken, requestToSend)
    }

    fun updateCart(
        cartItemsForUpdate: List<UpdateCartRequestV2.CartItemForUpdate>,
    ): UpdateCartResponseV2 {
        return updateCartV2Action.apiUpdateCart(
            cartToken,
            UpdateCartRequestV2(
                items = cartItemsForUpdate,
            ),
        )
    }

    fun updateBrandCartSavedForLater(brandToken: Token<BRAND>, savedForLater: Boolean = true): UpdateCartResponseV2 {
        return updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brandToken.id,
                        savedForLater = savedForLater,
                    ),
                ),
            ),
        )
    }

    fun updateCart(cartItem: CartItemV2): UpdateCartResponseV2 {
        return updateCart(listOf(cartItem))
    }

    @JvmName("updateCartConvertCartItemV2")
    fun updateCart(cartItems: List<CartItemV2>): UpdateCartResponseV2 {
        val cartItemsForUpdate = cartItems.map { it.toCartItemForUpdate() }
        return updateCart(UpdateCartRequestV2(items = cartItemsForUpdate))
    }

    fun batchUpdateCartItemsSelected(request: BatchUpdateCartItemSelectedRequest): BatchUpdateCartItemSelectedResponse {
        return batchUpdateCartItemSelectedAction.apiBatchUpdateCartItemsSelected(request)
    }

    fun getCartBasicInfo(): GetCartBasicInfoResponse {
        return getCartBasicInfoAction.GetCartBasicInfo(
            GetCartBasicInfoRequest(
                token = cartToken.id,
            ),
        )
    }

    fun addPrePackToCart(prePackToken: Token<PREPACK>, quantity: Long = 1L): UpdateCartResponseV2 {
        return updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = prePackToken.id,
                        quantity = quantity,
                    ),
                ),
            ),
        )
    }

    fun removeFromCart(cartItemToken: Token<CART_ITEM>): UpdateCartResponseV2 {
        val cartItemsForUpdate = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                token = cartItemToken.id,
                quantity = 0L,
            ),
        )
        val request = UpdateCartRequestV2(
            items = cartItemsForUpdate,
        )

        return updateCartV2Action.apiUpdateCart(cartToken, request)
    }

    val retailerToken: Token<RETAILER>
        get() = basicUser.retailerToken!!.toToken()

    /**
     * NOTE: Assumes the new address is both the new best address and the new shipping address for the retailer.
     */
    fun setRetailerAddress(address: Address?): RetailerUserTester {
        testSetupHelper.updateRetailer(this.retailerToken) { event ->
            val country = Country.from(address?.country)
            val stateOrProvince = when {
                address?.stateOrProvince != null -> address.stateOrProvince
                address?.state != null -> StateOrProvince.from(address.state, country)
                else -> null
            }
            val bestLocation = address?.copy(
                token = Token.generate<ADDRESS>().id,
                stateOrProvince = stateOrProvince,
            )

            event.copy(
                country = country ?: event.country,
                bestAddressState = stateOrProvince?.let { LegacyStateOrProvince.Companion.from(it) },
                shippingCountry = country,
                shippingStateOrProvince = stateOrProvince,
                addressCountry = country,
                addressStateOrProvince = stateOrProvince,
                bestLocation = bestLocation,
            )
        }

        return this
    }

    /**
     * NOTE: Assumes the new address is only the new best address for the retailer.
     */
    fun setRetailerDefaultAddress(address: Address?): RetailerUserTester {
        testSetupHelper.updateRetailer(this.retailerToken) { event ->
            val country = Country.from(address?.country)
            val stateOrProvince = when {
                address?.stateOrProvince != null -> address.stateOrProvince
                address?.state != null -> StateOrProvince.from(address.state, country)
                else -> null
            }
            val bestLocation = address?.copy(
                token = Token.generate<ADDRESS>().id,
                stateOrProvince = stateOrProvince,
            )

            event.copy(
                country = country ?: event.country,
                bestAddressState = stateOrProvince?.let { LegacyStateOrProvince.Companion.from(it) },
                addressCountry = country,
                addressStateOrProvince = stateOrProvince,
                bestLocation = bestLocation,
            )
        }

        return this
    }

    /**
     * NOTE: Assumes the new address is only the new shipping address for the retailer.
     */
    fun setRetailerShippingAddress(address: Address?): RetailerUserTester {
        testSetupHelper.updateRetailer(this.retailerToken) { event ->
            val country = Country.from(address?.country)
            val stateOrProvince = when {
                address?.stateOrProvince != null -> address.stateOrProvince
                address?.state != null -> StateOrProvince.from(address.state, country)
                else -> null
            }
            val postalCode = address?.postalCode
            val city = address?.city

            event.copy(
                shippingCountry = country,
                shippingStateOrProvince = stateOrProvince,
                shippingPostalCode = postalCode,
                shippingCity = city,
            )
        }

        return this
    }

    fun getBrandsInCart(
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): GetBrandsInCartResponse {
        return getBrandsInCartAction.getBrandsInCart(
            cartToken = cartToken.id,
            brandTokens = brandTokens.map { it.id },
        )
    }

    fun filterBrandsInActiveCart(brandTokens: List<Token<BRAND>>): FilterBrandsInActiveCartResponse {
        return filterBrandsInActiveCartAction.filterBrandsInActiveCart(brandTokens)
    }

    fun getBrandsInCartWithTotals(
        cartToken: Token<CART>,
    ): GetBrandsInCartWithTotalsResponse {
        return getBrandsInCartWithTotalsAction.getBrandsInCartWithTotals(
            cartToken = cartToken.id,
        )
    }

    fun getFaireSourceCart(
        cartToken: Token<CART>,
        selectedBrandTokens: List<Token<BRAND>>? = null,
        isSideCart: Boolean? = null,
        includeOnlySelectedItemsInTotals: Boolean? = null,
        includeOnlySelectedItems: Boolean? = null,
    ): GetFaireSourceCartResponse {
        return getFaireSourceCartAction.getFaireSourceCart(
            cartToken = cartToken,
            selectedBrandTokens = selectedBrandTokens,
            isSideCart = isSideCart,
            includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }

    fun getFaireSourceCartPreview(
        query: String? = null,
        filterBrandCartsByKeys: List<String>? = listOf(),
    ): GetFaireSourceCartPreviewResponse {
        return getFaireSourceCartPreviewAction.getFaireSourceCartPreview(query, filterBrandCartsByKeys)
    }

    fun setTaxDetails(
        cartItemTaxDetails: Map<Token<CART_ITEM>, List<TaxDetailProto>>,
    ) {
        setTaxDetailsAction.SetTaxDetails(
            request = SetTaxDetailsRequest(
                cartItemTaxDetails = cartItemTaxDetails.map { (cartItemToken, taxDetails) ->
                    CartItemTaxDetails(cartItemToken.id, taxDetails)
                },
            ),
        )
    }

    fun setBrokerageFees(
        brandToken: Token<BRAND>,
        taxDetails: List<TaxDetailProto>,
    ) {
        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            request = SetBrokerageFeeForBrandCartRequest(
                cartToken = cartToken.id,
                brandToken = brandToken.id,
                taxDetails = taxDetails,
            ),
        )
    }

    fun createNewBrandInvoiceCartItems(items: List<UpdateRequestCartItem>): CreateNewBrandInvoiceCartItemsResponse {
        return createNewBrandInvoiceCartItemsAction.CreateNewBrandInvoiceCartItems(
            request = CreateNewBrandInvoiceCartItemsRequest(
                token = this.cartToken.id,
                items = items,
            ),
        )
    }

    fun checkoutCart(
        brandTokens: List<Token<BRAND>>,
        orderCartToken: Token<CART>? = Token.generate(),
        isForBrandInvoice: Boolean = false,
        includeOnlySelectedItems: Boolean = false,
        cartItemTokens: List<Token<CART_ITEM>> = listOf(),
    ): CheckoutCartResponse {
        val response = checkoutCartAction.CheckoutCart(
            CheckoutCartRequest(
                retailerCartToken = this.cartToken.id,
                brandTokens = brandTokens.map { it.id },
                orderCartToken = orderCartToken?.id,
                isForBrandInvoice = isForBrandInvoice,
                includeOnlySelectedItems = includeOnlySelectedItems,
                cartItemTokens = cartItemTokens.map { it.id },
            ),
        )

        // Update firstOrderAt, lastOrderAt on the retailer.
        testSetupHelper.updateRetailer(retailerToken) { retailerEvent ->
            retailerEvent.copy(
                cartToken = this.cartToken,
                firstOrderAt = retailerEvent.firstOrderAt ?: clock.currentDateTime(),
                lastOrderAt = clock.currentDateTime(),
            )
        }

        // Publish OrderSnapshot and BrandOrder events.
        for (brandToken in brandTokens) {
            testSetupHelper.createBrandOrder(
                retailerToken = retailerToken,
                brandToken = brandToken,
            )
        }

        testSetupHelper.createOrderSnapshot(
            retailerToken = retailerToken,
        )

        return response
    }

    fun getOrderCartData(
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>> = listOf(),
        includeOnlySelectedItems: Boolean = false,
    ): GetOrderCartDataResponse {
        return getOrderCartDataAction.GetOrderCartData(
            // TODO(sumit): consider passing items tokens to the action.
            //  Note: not passing in items tokens is ok for now because there are no tests for which items outside the ones
            //   passed in have errors (so the default behavior of checking all items covers all cases)
            request = GetOrderCartDataRequest(
                token = cartToken.id,
                brandTokens = brandTokens.map { it.id },
                includeOnlySelectedItems = includeOnlySelectedItems,
            ),
        )
    }

    fun validateCartItemsForOrder(
        cartToken: String,
        itemTokens: List<String>,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): ValidateCartItemsForOrderResponse {
        val responseFromOrderCartData = getOrderCartData(cartToken.toToken(), brandTokens)

        val responseFromValidateItems = validateItemsForOrderAction.ValidateCartItemsForOrder(
            request = ValidateCartItemsForOrderRequest(
                token = cartToken,
                itemTokens = itemTokens,
            ),
        )

        // Validate that the 2 responses are consistent
        assertThat(responseFromValidateItems.failureReason).isEqualTo(responseFromOrderCartData.failureReason)
        assertThat(responseFromValidateItems.failedBrandTokens).isEqualTo(responseFromOrderCartData.failedBrandTokens)

        return responseFromValidateItems
    }

    fun setLanguage(language: Language) {
        setLocale(LocaleKey.fromLanguageByDefaultCountry(language))
    }

    fun setLocale(localeKey: LocaleKey) {
        testSetupHelper.updateUser(userToken) {
            it.copy(localeKey = localeKey, language = localeKey.language)
        }
        this.localeKey = localeKey
    }

    fun setCurrency(currency: CurrencyUnit) {
        testSetupHelper.updateRetailer(retailerToken) {
            it.copy(currency = currency.toString())
        }
    }

    fun blacklist() {
        testSetupHelper.updateRetailer(retailerToken) {
            it.copy(blacklisted = true)
        }
    }

    fun createBrandCartReviewRequest(
        brandToken: String,
        request: CreateBrandCartReviewRequestEventRequest,
        cartToken: Token<CART> = this.cartToken,
    ) {
        createBrandCartReviewRequestAction.CreateBrandCartReviewRequest(
            request = CreateBrandCartReviewRequestEventShadowRequest(
                cartToken = cartToken.id,
                brandToken = brandToken,
                request = request,
            ),
        )
    }

    fun createBrandCartReviewRequests(
        request: CreateBrandCartReviewRequestEventRequest,
        cartToken: Token<CART> = this.cartToken,
    ) {
        createBrandCartReviewRequestsAction.CreateBrandCartReviewRequest(
            retailerToken = retailerToken,
            userToken = basicUser.token!!.toToken(),
            cartToken = cartToken,
            request = request,
        )
    }

    fun createFaireSourceCartReview(
        request: CreateFaireSourceCartReviewRequest,
    ): CreateFaireSourceCartReviewResponse {
        return createFaireSourceCartReviewAction.createFaireSourceCartReview(
            request = request,
        )
    }

    fun getPotentialBrandCartReviewers(
        request: GetPotentialBrandCartReviewersRequest,
    ): GetPotentialBrandCartReviewersResponse {
        return getPotentialBrandCartReviewersAction.GetPotentialBrandCartReviewers(
            request,
        )
    }

    fun getPotentialBrandCartReviewersV2(
        request: GetPotentialBrandCartReviewersRequest,
    ): GetPotentialBrandCartReviewersResponse {
        return getPotentialBrandCartReviewersActionV2.getPotentialBrandCartReviewers(
            cartToken = this.cartToken.id,
            request = request,
        )
    }

    fun computeExpectedAddToCartAmount(
        request: ComputeExpectedAddToCartAmountRequest,
    ): ComputeExpectedAddToCartAmountResponse {
        return computeExpectedAddToCartAmountAction.computeExpectedAddToCartAmount(request)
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

    fun getCartContextPanel(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): GetCartContextPanelResponse {
        return getCartContextPanelAction.getCartContextPanel(
            brandToken = brandToken,
            retailerToken = retailerToken,
        )
    }

    fun getCartShippingCostEstimate(
        cartToken: Token<CART>?,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): GetCartShippingCostEstimateResponse {
        return getCartShippingCostEstimateAction.GetCartShippingCostEstimate(
            GetCartShippingCostEstimateRequest(
                cartToken = cartToken?.id,
                brandTokens = brandTokens.map { it.id },
            ),
        )
    }

    fun getReadyToCheckoutBrandTokens(): Set<Token<BRAND>> {
        return getReadyToCheckoutBrandTokensAction
            .GetReadyToCheckoutBrandTokens(GetReadyToCheckoutBrandTokensRequest())
            .brandTokens
            .mapToSet { it.toToken<BRAND>() }
    }

    fun getCartListSummary(brandTokens: List<Token<BRAND>>? = null): GetCartListSummaryResponse {
        return getCartListSummaryAction.getCartListSummary(brandTokens)
    }

    fun getCartSummary(
        brandTokens: List<String>? = null,
        isSideCart: Boolean? = null,
        loadStrategy: LoadStrategy? = null,
        shippingAddressToken: String? = null,
    ): CartSummaryResponseV2 {
        return getCartSummaryAction.getCartSummary(
            brandTokens = brandTokens,
            isSideCart = isSideCart,
            loadStrategy = loadStrategy,
            shippingAddressToken = shippingAddressToken,
        )
    }

    fun getFaireSourceCartSummary(
        brandTokens: List<String> = listOf(),
        includeOnlySelectedItems: Boolean? = null,
    ): CartSummaryResponseV2 {
        return getFaireSourceCartSummaryAction.getFaireSourceCartSummary(
            GetFaireSourceCartSummaryRequest(brandTokens = brandTokens, includeOnlySelectedItems = includeOnlySelectedItems),
        )
    }

    fun getCheckoutSummary(includeOnlySelectedItems: Boolean? = null): CheckoutSummaryResponseV2 {
        return getCheckoutSummaryAction.getCheckoutSummary(
            brandTokens = null,
            promoCodes = null,
            shippingMethodType = null,
            shippingAddressToken = null,
            recoverFromUnpaid = null,
            fromEnrollmentModal = null,
            shippingEstimatePolicy = null,
            instrumentLinkToken = null,
            selectedPaymentTerm = null,
            selectedRetailerStore = null,
            loadStrategy = null,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }

    fun getCartSummaryOverRpc(request: GetCartSummaryRequest): CartSummaryResponseV2 {
        return getCartSummaryAction.GetCartSummary(request)
    }

    fun getFaireSourceCartSummaryOverRpc(request: GetFaireSourceCartSummaryRequest): CartSummaryResponseV2 {
        return getFaireSourceCartSummaryAction.GetFaireSourceCartSummary(request)
    }

    fun getCheckoutSummaryOverRpc(request: GetCheckoutSummaryRequest): CheckoutSummaryResponseV2 {
        return getCheckoutSummaryAction.GetCheckoutSummary(request)
    }

    fun removeBrandsFromCart(brandTokens: List<Token<BRAND>>): RemoveBrandsFromCartResponse {
        return removeBrandsFromCartAction.removeBrandsFromCart(
            request = RemoveBrandsFromCartRequest(brandTokens = brandTokens.map { it.id }),
        )
    }

    fun getCartToken(): CartTokenResponse = getCartTokenAction.getCartToken()

    fun acknowledgeCartItemUpdates(cartItemToken: Token<CART_ITEM>): AcknowledgeCartItemUpdatesResponse {
        return acknowledgeCartItemUpdatesAction.acknowledgeCartItemUpdates(cartItemToken, AcknowledgeCartItemUpdatesRequest())
    }

    fun <T> inSession(block: () -> T): T {
        return try {
            actionScope.create(
                mapOf(
                    keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                    seedMapEntry(Optional.empty<Action>()),
                    seedMapEntry(Optional.of(setSessionData())),
                ).filterNotNullValues() + localeKey?.seedMap().orEmpty() + requestInformationProvider.get().toSeedData(),
            ).inScope {
                block()
            }
        } finally {
            sessionDataProvider.remove()
        }
    }

    fun <T> inReadOnlySession(block: () -> T): T {
        return try {
            actionScope.create(
                mapOf(
                    keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                    seedMapEntry(Optional.empty<Action>()),
                    seedMapEntry(Optional.of(setReadOnlySessionData())),
                ).filterNotNullValues() + localeKey?.seedMap().orEmpty() + requestInformationProvider.get().toSeedData(),
            ).inScope {
                block()
            }
        } finally {
            sessionDataProvider.remove()
        }
    }

    @Singleton
    internal class GrpcActions @Inject constructor(
        internal val getLeanCartAction: GetLeanCartAction,
        internal val getCartV2Action: GetCartV2Action,
        internal val getBrandCartsAction: GetBrandCartsAction,
        internal val getBrandsInCartAction: GetBrandsInCartAction,
        internal val filterBrandsInActiveCartAction: FilterBrandsInActiveCartAction,
        internal val getBrandsInCartWithTotalsAction: GetBrandsInCartWithTotalsAction,
        internal val getBrandCartsCollaboratorsAction: GetBrandCartsCollaboratorsAction,
        internal val getItemInventoryAction: GetItemInventoryAction,
        internal val createCartAction: CreateCartAction,
        internal val updateCartV2Action: UpdateCartV2Action,
        internal val batchUpdateCartItemSelectedAction: BatchUpdateCartItemSelectedAction,
        internal val setTaxDetailsAction: SetTaxDetailsAction,
        internal val setBrokerageFeeForBrandCartAction: SetBrokerageFeeForBrandCartAction,
        internal val createNewBrandInvoiceCartItemsAction: CreateNewBrandInvoiceCartItemsAction,
        internal val checkoutCartAction: CheckoutCartAction,
        internal val validateCartItemsForOrderAction: ValidateCartItemsForOrderAction,
        internal val getOrderCartDataAction: GetOrderCartDataAction,
        internal val getAbandonedBrandCartNudgeAction: GetAbandonedBrandCartNudgeAction,
        internal val getAbandonedCartNudgeActionV3: GetAbandonedCartNudgeActionV3,
        internal val acknowledgeBrandCartNudgeShownAction: AcknowledgeBrandCartNudgeShownAction,
        internal val getCartBasicInfoAction: GetCartBasicInfoAction,
        internal val getReadyToCheckoutBrandTokensAction: GetReadyToCheckoutBrandTokensAction,
        internal val createBrandCartReviewRequestAction: CreateBrandCartReviewRequestAction,
        internal val createBrandCartReviewRequestsAction: CreateBrandCartReviewRequestsAction,
        internal val createFaireSourceCartReviewAction: CreateFaireSourceCartReviewAction,
        internal val getPotentialBrandCartReviewersAction: GetPotentialBrandCartReviewersAction,
        internal val getPotentialBrandCartReviewersActionV2: GetPotentialBrandCartReviewersActionV2,
        internal val getRecentlyPurchasableCartItemAction: GetRecentlyPurchasableCartItemAction,
        internal val computeExpectedAddToCartAmountAction: ComputeExpectedAddToCartAmountAction,
        internal val fetchBrandCartWithItemsAction: FetchBrandCartWithItemsAction,
        internal val createOrUpdateUnlistedProductsAction: CreateOrUpdateUnlistedProductsAction,
        internal val addOrIncrementCartItemsAction: AddOrIncrementCartItemsAction,
        internal val getCartContextPanelAction: GetCartContextPanelAction,
        internal val getCartShippingCostEstimateAction: GetCartShippingCostEstimateAction,
        internal val getFaireSourceCartAction: GetFaireSourceCartAction,
        internal val getFaireSourceCartPreviewAction: GetFaireSourceCartPreviewAction,
        internal val getCartListSummaryAction: GetCartListSummaryAction,
        internal val getCartSummaryAction: GetCartSummaryAction,
        internal val getFaireSourceCartSummaryAction: GetFaireSourceCartSummaryAction,
        internal val getCheckoutSummaryAction: GetCheckoutSummaryAction,
        internal val removeBrandsFromCartAction: RemoveBrandsFromCartAction,
        internal val getCartToken: GetCartTokenAction,
        internal val acknowledgeCartItemUpdatesAction: AcknowledgeCartItemUpdatesAction,
    )

    @Singleton
    internal class Factory @Inject constructor(
        internal val actionScope: ActionScope,
        internal val clock: Clock,
        internal val grpcActions: GrpcActions,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        @ForTests internal val networkInterceptorFactories: List<NetworkInterceptor.Factory>,
        private val testSetupHelper: TestSetupHelper,
        private val sessionsClient: SessionsClient,
        internal val injectorProvider: Provider<Injector>,
        private val fakeShipToAddressClient: FakeShipToAddressClient,
    ) {
        fun create(
            country: Country = USA,
            currency: CurrencyUnit? = null,
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            firstName: String = "Test",
            lastName: String = "User",
            emailAddress: String = UUID.randomUUID().toString() + "+testuser@faire.com",
            profileImageUrl: String = "https://cdn.faire.com/fastly/profile_image.png",
            userToken: Token<USER> = Token.generate(),
            isOnlineOnly: Boolean = false,
            identifyConfirmed: Boolean = true,
            // Set this to avoid creating the retailer record, mimicking entity replication delay
            skipRetailerPersistence: Boolean = false,
            shippingAddress: Address? = null,
            stateOrProvince: StateOrProvince? = if (country == USA) USA_CA else null,
        ): RetailerUserTester {
            val accountUserToken: Token<ACCOUNT_USER> = Token.generate()
            val basicUser = createUserAndAccountUser(
                localeKey = localeKey,
                firstName = firstName,
                lastName = lastName,
                emailAddress = emailAddress,
                profileImageUrl = profileImageUrl,
                userToken = userToken,
                accountUserToken = accountUserToken,
            )
            val retailerToken = basicUser.retailerToken!!.toToken<RETAILER>()

            val inferredCurrency = currency ?: currencyForCountry[country] ?: USD
            val cartToken = grpcActions.createCartAction.CreateCart(
                CreateCartRequest(
                    retailerToken = retailerToken.id,
                ),
            ).token!!.toToken<CART>()

            testSetupHelper.createRetailer(
                token = retailerToken,
                ownerUserToken = basicUser.token!!.toToken(),
                country = country,
                currency = inferredCurrency,
                cartToken = cartToken,
                isOnlineOnly = isOnlineOnly,
                identifyConfirmed = identifyConfirmed,
                skipRetailerPersistence = skipRetailerPersistence,
                stateOrProvince = stateOrProvince,
            )

            if (!skipRetailerPersistence) {
                val defaultShippingAddress = shippingAddress ?: USA_ADDRESS
                val addressEvent = testSetupHelper.createAddress(defaultShippingAddress)
                testSetupHelper.updateUser(basicUser.token!!.toToken()) { userEvent ->
                    userEvent.copy(defaultShippingAddressToken = addressEvent.token)
                }
                // Mirror the monolith's ShipToAddressResolver behavior: when a retailer has a default
                // shipping address, the RPC returns it. This keeps ship-to address tests stable.
                fakeShipToAddressClient.setDefaultShipToAddress(retailerToken, defaultShippingAddress)
                // Likewise seed the user-level active address so tests stay stable regardless of whether the
                // retailer is in control or treatment for ENHANCED_SHIPPING_ESTIMATE_UX_260505, which
                // resolves the ship-to destination via getActiveAddress(userToken).
                fakeShipToAddressClient.setActiveAddress(basicUser.token!!.toToken(), defaultShippingAddress)
            }

            return RetailerUserTester(this, testSetupHelper, basicUser, cartToken, accountUserToken)
        }

        fun createSubUser(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            firstName: String = "Test",
            lastName: String = "User",
            profileImageUrl: String = "https://cdn.faire.com/fastly/profile_image.png",
            userToken: Token<USER> = Token.generate(),
            retailerToken: Token<RETAILER>,
            cartToken: Token<CART>,
            teamEnums: List<Team.TeamEnum> = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
            ),
        ): RetailerUserTester {
            val accountUserToken: Token<ACCOUNT_USER> = Token.generate()
            val basicUser = createUserAndAccountUser(
                localeKey = localeKey,
                firstName = firstName,
                lastName = lastName,
                emailAddress = UUID.randomUUID().toString() + "+testuser@faire.com",
                profileImageUrl = profileImageUrl,
                userToken = userToken,
                retailerToken = retailerToken,
                teamEnums = teamEnums,
                accountUserToken = accountUserToken,
            )

            return RetailerUserTester(this, testSetupHelper, basicUser, cartToken, accountUserToken)
        }

        private fun createUserAndAccountUser(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            firstName: String = "Test",
            lastName: String = "User",
            emailAddress: String = "testuser@faire.com",
            profileImageUrl: String = "https://cdn.faire.com/fastly/profile_image.png",
            userToken: Token<USER> = Token.generate(),
            retailerToken: Token<RETAILER> = Token.generate(),
            teamEnums: List<Team.TeamEnum> = listOf(
                RetailerTeamConfiguration.RETAILER_OWNER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
            ),
            accountUserToken: Token<ACCOUNT_USER> = Token.generate(),
        ): BasicUser {
            val basicUser = BasicUser(
                type = User.Type.USER,
                token = userToken.id,
                retailerToken = retailerToken.id,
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
                    url = profileImageUrl,
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
            )

            testSetupHelper.createUser(
                token = basicUser.token!!.toToken(),
                emailAddress = basicUser.emailAddress!!,
                imageToken = basicUser.profileImage!!.token!!.toToken(),
                imageUrl = basicUser.profileImage!!.url!!,
                firstName = basicUser.firstName,
                lastName = basicUser.lastName,
                validFullName = "${basicUser.firstName} ${basicUser.lastName}",
                localeKey = localeKey,
                ownedRetailerToken = retailerToken,
            )

            val accountUserEvent = testSetupHelper.createAccountUser(
                token = accountUserToken,
                userToken = userToken,
                retailerToken = retailerToken,
            )

            sessionsClient.SetAccountUserTeams().executeBlocking(
                SetAccountUserTeamsRequest(
                    accountUserToken = accountUserEvent.token.id,
                    teamEnums = teamEnums,
                ),
            )

            return basicUser
        }
    }
}

fun CartItemV2.toCartItemForUpdate(): UpdateCartRequestV2.CartItemForUpdate {
    return UpdateCartRequestV2.CartItemForUpdate(
        token = token,
        brandToken = brandToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        productCollectionToken = productCollectionToken,
        quantity = quantity,
        customizations = customizations,
        savedForLater = false,
        includesTester = includesTester,
        testerPrice = testerPrice,
    )
}

private fun cartItemsForUpdateToBrandCartForUpdate(
    cartItems: List<UpdateCartRequestV2.CartItemForUpdate>,
    requestedShipDate: Long?,
): UpdateCartRequestV2.BrandCartForUpdate {
    val brandToken = cartItems.first().brandToken
    val savedForLater = cartItems.first().savedForLater
    require(cartItems.all { it.brandToken == brandToken && it.savedForLater == savedForLater })

    return UpdateCartRequestV2.BrandCartForUpdate(
        brandToken = brandToken,
        items = cartItems.map { it.copy(savedForLater = null) },
        requestedShipDate = requestedShipDate,
        savedForLater = savedForLater,
    )
}

private fun shipDatesToBrandCartsForUpdate(
    requestedShipDates: Map<String, Long>,
): List<UpdateCartRequestV2.BrandCartForUpdate> {
    return requestedShipDates.map { shipDateEntry ->
        UpdateCartRequestV2.BrandCartForUpdate(
            brandToken = shipDateEntry.key,
            requestedShipDate = shipDateEntry.value,
        )
    }
}

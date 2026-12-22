package com.faire.carts

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.brands.BrandEvent
import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.emulator.CartClientExceptions
import com.faire.carts.emulator.CheckoutCartActionEmulator
import com.faire.carts.emulator.InMemoryBrandCartCollaboratorDb
import com.faire.carts.emulator.InMemoryBrandInvoiceDb
import com.faire.carts.emulator.InMemoryCartBrandDb
import com.faire.carts.emulator.InMemoryCartProductCollectionDb
import com.faire.carts.emulator.InMemoryCartProductDb
import com.faire.carts.emulator.InMemoryCartProductOptionDb
import com.faire.carts.emulator.InMemoryCartRetailerDb
import com.faire.carts.emulator.InMemoryCartUserDb
import com.faire.carts.emulator.ShouldUpdateBrandInvoiceActionEmulator
import com.faire.carts.emulator.TestBrandCart
import com.faire.carts.emulator.TestCart
import com.faire.carts.emulator.TestCartItem
import com.faire.carts.emulator.TestCartItemAugmentor
import com.faire.carts.emulator.UpdateCartActionEmulator
import com.faire.carts.proto.AcknowledgeBrandCartNudgedShadowRequest
import com.faire.carts.proto.AddItemsToCartRequest
import com.faire.carts.proto.AddItemsToCartResponse
import com.faire.carts.proto.AddOrIncrementCartItemsRequest
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.AssociateUnlistedProductsRequest
import com.faire.carts.proto.AssociateUnlistedProductsResponse
import com.faire.carts.proto.BrandCartTaxDetails
import com.faire.carts.proto.CartItemProductToken
import com.faire.carts.proto.CartsServiceClient
import com.faire.carts.proto.CheckReplicatedEntitiesRequest
import com.faire.carts.proto.CheckReplicatedEntitiesResponse
import com.faire.carts.proto.CheckoutCartRequest
import com.faire.carts.proto.CheckoutCartResponse
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowResponse
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateBrandInvoiceCartResponse
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.CreateCartResponse
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsRequest
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsResponse
import com.faire.carts.proto.ExcludeProductTokensInCartRequest
import com.faire.carts.proto.ExcludeProductTokensInCartResponse
import com.faire.carts.proto.FetchBrandCartWithItemsRequest
import com.faire.carts.proto.FetchBrandCartWithItemsResponse
import com.faire.carts.proto.FetchCartItemsForBrandsRequest
import com.faire.carts.proto.FetchCartItemsForBrandsResponse
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.proto.GetAbandonedBrandCartNudgeV3Request
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsRequest
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsResponse
import com.faire.carts.proto.GetBrandsInCartRequest
import com.faire.carts.proto.GetCartBasicInfoRequest
import com.faire.carts.proto.GetCartBasicInfoResponse
import com.faire.carts.proto.GetCartItemsProductTokenInCartRequest
import com.faire.carts.proto.GetCartItemsProductTokenInCartResponse
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.proto.GetCartResponse
import com.faire.carts.proto.GetCartShippingCostEstimateRequest
import com.faire.carts.proto.GetCartShippingCostEstimateResponse
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.carts.proto.GetCartTotalRequest
import com.faire.carts.proto.GetCartTotalResponse
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.carts.proto.GetItemInventoryRequest
import com.faire.carts.proto.GetLeanCartItemRequest
import com.faire.carts.proto.GetLeanCartItemResponse
import com.faire.carts.proto.GetLeanCartRequest
import com.faire.carts.proto.GetLeanCartResponse
import com.faire.carts.proto.GetLeanCartsRequest
import com.faire.carts.proto.GetLeanCartsResponse
import com.faire.carts.proto.GetOldestCartItemCreatedAtRequest
import com.faire.carts.proto.GetOldestCartItemCreatedAtResponse
import com.faire.carts.proto.GetOrderCartDataRequest
import com.faire.carts.proto.GetOrderCartDataResponse
import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensRequest
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensResponse
import com.faire.carts.proto.GetRecentlyPurchasableCartItemRequest
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.proto.GetTaxDetailsForBrandCartsRequest
import com.faire.carts.proto.GetTaxDetailsForBrandCartsResponse
import com.faire.carts.proto.GetUnlistedProductCountRequest
import com.faire.carts.proto.GetUnlistedProductCountResponse
import com.faire.carts.proto.GetUnlistedProductsRequest
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.LeanCart
import com.faire.carts.proto.ReplicatedEntityResponse
import com.faire.carts.proto.SessionlessAddOrIncrementCartItemsRequest
import com.faire.carts.proto.SetBrokerageFeeEstimatesRequest
import com.faire.carts.proto.SetBrokerageFeeEstimatesResponse
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.SetBrokerageFeeForBrandCartResponse
import com.faire.carts.proto.SetCartActiveRequest
import com.faire.carts.proto.SetCartActiveResponse
import com.faire.carts.proto.SetCartRetailerRequest
import com.faire.carts.proto.SetCartRetailerResponse
import com.faire.carts.proto.SetImportFeesRequest
import com.faire.carts.proto.SetImportFeesResponse
import com.faire.carts.proto.SetTaxDetailsRequest
import com.faire.carts.proto.SetTaxDetailsResponse
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartRequest
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.carts.proto.UnlistedProducts
import com.faire.carts.proto.UpdateAutoMovedBrandCartsRequest
import com.faire.carts.proto.UpdateAutoMovedBrandCartsResponse
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartResponse
import com.faire.carts.proto.UpdateCartItemQuantityRequest
import com.faire.carts.proto.UpdateCartItemQuantityResponse
import com.faire.carts.proto.UpdateCartShadowRequest
import com.faire.carts.proto.UpdateRequestedShipDateRequest
import com.faire.carts.proto.UpdateRequestedShipDateResponse
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.carts.proto.ValidateCartItemsForOrderResponse
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.filterIf
import com.faire.common.filterIfNotNull
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.mapToSet
import com.faire.common.test.ResettableFake
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.protos.cartItemToken
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.money.MoneyChanger
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
import com.faire.proto.carts.AcknowledgeBrandCartNudgedResponse
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetBrandCartsCollaboratorsRequest
import com.faire.proto.carts.GetBrandCartsCollaboratorsResponse
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.carts.ItemInventoryResponse
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.retailers.RetailerEvent
import com.faire.settings.Settings
import com.faire.stateful_fake.StatefulFake
import com.faire.users.UserEvent
import com.squareup.wire.GrpcCall
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.scope.ActionScope
import org.joda.money.CurrencyUnit

/**
 * A fake implementation of [CartsServiceClient] that can be used in tests.
 * It uses emulators to implement the basic behavior of the real service.
 */
@Singleton
class FakeCartsServiceClient @Inject internal constructor(
    @Named("CartRpcRecorder") val requestRecorder: FakeRpcClientRequestRecorder,
    private val updateCartActionEmulator: UpdateCartActionEmulator,
    private val checkoutCartActionEmulator: CheckoutCartActionEmulator,
    private val shouldUpdateBrandInvoiceActionEmulator: ShouldUpdateBrandInvoiceActionEmulator,
    private val testCartItemAugmentor: TestCartItemAugmentor,
    private val cartProductDb: InMemoryCartProductDb,
    private val cartProductOptionDb: InMemoryCartProductOptionDb,
    private val cartProductCollectionDb: InMemoryCartProductCollectionDb,
    private val cartRetailerDb: InMemoryCartRetailerDb,
    private val brandInvoiceDb: InMemoryBrandInvoiceDb,
    private val clock: Clock,
    private val eventBus: TestEventBus,
    private val moneyChanger: MoneyChanger,
    private val cartCollaboratorDb: InMemoryBrandCartCollaboratorDb,
    private val cartUserDb: InMemoryCartUserDb,
    private val cartBrandDb: InMemoryCartBrandDb,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val actionScope: ActionScope,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : CartsServiceClient, StatefulFake<FakeCartsServiceClient.State>, ResettableFake {

    /**
     * The state used to restore in-memory data re-used in tests
     */
    data class State(
        val carts: MutableMap<Token<CART>, TestCart>,
        val overrideGetCartResponses: MutableMap<Token<CART>, TestCart?>,
        val overrideValidateItemForOrderResponses: MutableMap<Token<CART>, ValidateCartItemsForOrderResponse>,
        val overrideValidationResponseForItem: MutableMap<Token<CART_ITEM>, ValidateCartItemsForOrderResponse>,
        val overrideRetailerReplicatedCheck: EntitiesReplicatedResponseOverride?,
        val productEvents: MutableMap<Token<PRODUCT>, ProductEvent>,
        val productOptionEvents: MutableMap<Token<PRODUCT_OPTION>, ProductOptionEvent>,
        val productCollectionEvents: MutableMap<Token<PREPACK>, ProductCollectionEvent>,
        val retailerEvents: MutableMap<Token<RETAILER>, RetailerEvent>,
        val userEvents: MutableMap<Token<USER>, UserEvent>,
        val brandInvoiceEvents: MutableMap<Token<CART>, BrandInvoiceEvent>,
        val brandEvents: MutableMap<Token<BRAND>, BrandEvent>,
        val overrideGetCartShippingCostEstimateResponses: MutableMap<Token<CART>, GetCartShippingCostEstimateResponse>,
        val overrideFetchBrandWithCartItemsResponses: MutableMap<Token<CART>, FetchBrandCartWithItemsResponse>,
        val overrideGetCartTotalResponses: MutableMap<Token<CART>, GetCartTotalResponse>,
        val overrideGetLeanCartResponses: MutableMap<Token<CART>, GetLeanCartResponse>,
    )

    /**
     * Object to override the response of the [CheckReplicatedEntitiesResponse] call
     */
    data class EntitiesReplicatedResponseOverride(
        val found: Boolean = false,
        val sourceVersion: Long? = null,
        val returnAfterXAttempts: Long = 0,
        var currentAttempts: Long = 1,
    )

    private var carts: MutableMap<Token<CART>, TestCart> = mutableMapOf()

    private var overrideGetCartResponses = mutableMapOf<Token<CART>, TestCart?>()

    private var overrideValidateItemForOrderResponses = mutableMapOf<Token<CART>, ValidateCartItemsForOrderResponse>()

    private var overrideValidationResponseForItem = mutableMapOf<Token<CART_ITEM>, ValidateCartItemsForOrderResponse>()

    private var overrideEntityReplicatedCheck: EntitiesReplicatedResponseOverride? = null

    private val checkoutRequests = mutableMapOf<Token<CART>, CheckoutCartRequest>()

    private val checkEntitiesRequests = mutableMapOf<String, MutableList<CheckReplicatedEntitiesResponse>>()

    private val nextGetUnlistedProductCountResponses = mutableListOf<Map<String, Long>>()

    private val nextGetUnlistedProductsResponses = mutableListOf<Map<String, UnlistedProducts>>()

    private val overrideGetCartShippingCostEstimateResponses = mutableMapOf<Token<CART>, GetCartShippingCostEstimateResponse>()

    private val overrideFetchBrandWithCartItemsResponses = mutableMapOf<Token<CART>, FetchBrandCartWithItemsResponse>()

    private val overrideGetCartTotalResponses = mutableMapOf<Token<CART>, GetCartTotalResponse>()
    private val overrideGetLeanCartResponses = mutableMapOf<Token<CART>, GetLeanCartResponse>()

    override fun reset() {
        requestRecorder.clear()
        carts.clear()
        overrideGetCartResponses.clear()
        overrideValidateItemForOrderResponses.clear()
        overrideValidationResponseForItem.clear()
        overrideEntityReplicatedCheck = null
        checkoutRequests.clear()
        checkEntitiesRequests.clear()
        nextGetUnlistedProductCountResponses.clear()
        nextGetUnlistedProductsResponses.clear()
        overrideGetCartShippingCostEstimateResponses.clear()
        overrideFetchBrandWithCartItemsResponses.clear()
        overrideGetCartTotalResponses.clear()
        overrideGetLeanCartResponses.clear()
        cartProductDb.getState().clear()
        cartProductOptionDb.getState().clear()
        cartProductCollectionDb.getState().clear()
        cartRetailerDb.getState().clear()
        cartUserDb.getState().clear()
        cartBrandDb.getState().clear()
        brandInvoiceDb.getState().clear()
    }

    // Fake GRPC that only exists for backend tests
    // TODO: Remove this and replace with a non grpc helper
    //       https://fairewholesale.atlassian.net/browse/FD-284330
    fun GetCart(): GrpcCall<GetCartRequest, GetCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.cartToken!!.toToken<CART>()

            val cart = if (cartToken in overrideGetCartResponses) {
                overrideGetCartResponses[cartToken]?.toCartV2Proto()
            } else {
                carts[cartToken]?.toCartV2Proto()
            }

            if (cart != null) {
                GetCartResponse(cart = cart)
            } else {
                throw GrpcException(GrpcStatus.Companion.NOT_FOUND, "Cart not found")
            }
        }
    }

    override fun GetBrandCartsCollaborators():
        GrpcCall<GetBrandCartsCollaboratorsRequest, GetBrandCartsCollaboratorsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->

            val cartToken = request.cartToken?.toToken<CART>() ?: throw CartClientExceptions.badRequest("cartToken is required")
            if (request.brandTokens.isEmpty()) {
                throw CartClientExceptions.badRequest("brandTokens is required")
            }

            val cart = carts[cartToken] ?: return@makeGrpcCall GetBrandCartsCollaboratorsResponse()
            val brandCartTokens = cart.brandCarts.asSequence()
                .filter { it.brandToken.id in request.brandTokens }
                .mapToSet { it.token }

            // TODO(sumit): exclude de-activated sub users

            val collaboratorsByBrandCart = cartCollaboratorDb.getCollaborators(brandCartTokens)
            GetBrandCartsCollaboratorsResponse(
                collaboratorsByBrandCart.map { (brandCartToken, collaborators) ->
                    GetBrandCartsCollaboratorsResponse.CartCollaboratorByBrandCartToken(
                        brandCartToken = brandCartToken.id,
                        collaborators = collaborators,
                    )
                },
            )
        }
    }

    override fun CreateBrandCartReviewRequest():
        GrpcCall<CreateBrandCartReviewRequestEventShadowRequest, CreateBrandCartReviewRequestEventShadowResponse> {
        // TODO (orkhan): Implement this when tests migrate to fake RPC
        return TestGrpcCall.makeGrpcCall {
            CreateBrandCartReviewRequestEventShadowResponse()
        }
    }

    override fun GetPotentialBrandCartReviewers():
        GrpcCall<GetPotentialBrandCartReviewersRequest, GetPotentialBrandCartReviewersResponse> {
        // TODO (orkhan): Implement this when tests migrate to fake RPC
        return TestGrpcCall.makeGrpcCall {
            GetPotentialBrandCartReviewersResponse()
        }
    }

    override fun GetItemInventory(): GrpcCall<GetItemInventoryRequest, ItemInventoryResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.cartToken!!.toToken()]
                ?: throw GrpcException(GrpcStatus.Companion.NOT_FOUND, "Cart not found")

            val cartItems = cart.brandCarts
                .flatMap { brandCart -> brandCart.cartItems }
                .filter { item -> item.quantity > 0 }

            // This implementation is broken - aggregateQuantity and quantity are calculated on the item regardless
            // of whether or not the item is part of a product collection.
            // See CartItemInventoryFetcher for the real implementation.
            val inventoryItems = cartItems.associateBy({ it.token.id }) { cartItem ->
                ItemInventoryResponse.InventoryItem(
                    productToken = cartItem.productToken.id,
                    productOptionToken = cartItem.productCollectionToken?.id ?: cartItem.productOptionToken.id,
                    customizations = listOf(),
                    includesTester = cartItem.includesTester,
                    quantity = cartItem.quantity,
                    aggregateQuantity = cartItem.quantity,
                )
            }

            val brandCartsActive = cartItems.distinctBy { it.brandToken }.size
            val isMobile = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
            // Hardcoded rather than looked up via StringTranslator: these are locale-agnostic
            // numeric display values, and carts-client does not depend on carts string resources.
            val totalBrandsInCartFormatted = when {
                (brandCartsActive > 99) && isMobile -> "99+"
                (brandCartsActive > 999) -> "999+"
                else -> brandCartsActive.toString()
            }

            ItemInventoryResponse(
                cartToken = request.cartToken,
                cartItemTokenToInventoryItem = inventoryItems,
                totalBrandsInCartFormatted = totalBrandsInCartFormatted,
            )
        }
    }

    override fun GetBrandsInCart(): GrpcCall<GetBrandsInCartRequest, GetBrandsInCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.cartToken!!.toToken()]
                ?: throw GrpcException(GrpcStatus.Companion.NOT_FOUND, "Cart not found")

            val brandTokens = cart.brandCarts
                .asSequence()
                .flatMap { brandCart -> brandCart.cartItems }
                .filter { item -> item.quantity > 0 }
                .map { item -> item.brandToken.id }
                .distinct()

            GetBrandsInCartResponse(
                brandInfo = brandTokens.associateWith { brandToken ->
                    GetBrandsInCartResponse.BrandInfo(
                        token = brandToken,
                        name = "test brand name",
                        shouldShowInsiderFreeShippingBadge = false,
                    )
                },
            )
        }
    }

    override fun GetCartSummary(): GrpcCall<GetCartSummaryRequest, CartSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CartSummaryResponseV2()
        }
    }

    override fun GetFaireSourceCartSummary(): GrpcCall<GetFaireSourceCartSummaryRequest, CartSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CartSummaryResponseV2()
        }
    }

    override fun GetCheckoutSummary(): GrpcCall<GetCheckoutSummaryRequest, CheckoutSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CheckoutSummaryResponseV2()
        }
    }

    override fun GetAbandonedBrandCartNudge():
        GrpcCall<GetAbandonedBrandCartNudgeRequest, AbandonedBrandCartNudgeResponse> {
        // TODO (jacob): Implement this when tests migrate to fake RPC
        return TestGrpcCall.makeGrpcCall {
            AbandonedBrandCartNudgeResponse()
        }
    }

    override fun GetAbandonedBrandCartNudgeV3():
        GrpcCall<GetAbandonedBrandCartNudgeV3Request, GetAbandonedBrandCartNudgeV3Response> {
        return TestGrpcCall.makeGrpcCall {
            GetAbandonedBrandCartNudgeV3Response()
        }
    }

    override fun AcknowledgeBrandCartNudged():
        GrpcCall<AcknowledgeBrandCartNudgedShadowRequest, AcknowledgeBrandCartNudgedResponse> {
        // TODO (jacob): Implement this when tests migrate to fake RPC
        return TestGrpcCall.makeGrpcCall {
            AcknowledgeBrandCartNudgedResponse()
        }
    }

    override fun GetLeanCart(): GrpcCall<GetLeanCartRequest, GetLeanCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val leanCart = getLeanCart(request.token!!.toToken())
            GetLeanCartResponse(cart = leanCart)
        }
    }

    override fun GetLeanCarts(): GrpcCall<GetLeanCartsRequest, GetLeanCartsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val leanCarts = mutableMapOf<String, LeanCart>()
            for (token in request.tokens) {
                leanCarts[token] = carts[token.toToken()]?.toLeanCartProto()
                    ?: throw GrpcException(GrpcStatus.Companion.NOT_FOUND, "Cart not found")
            }

            GetLeanCartsResponse(leanCarts)
        }
    }

    override fun GetLeanCartItem(): GrpcCall<GetLeanCartItemRequest, GetLeanCartItemResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val token = request.token?.toToken<CART_ITEM>() ?: throw ApiException.badRequest("Missing token")
            val leanCartItem =
                carts.values.flatMap { it.brandCarts.flatMap { it.cartItems } }.single { it.token == token }
                    .toLeanCartItemProto()
            GetLeanCartItemResponse(item = leanCartItem)
        }
    }

    override fun GetCartBasicInfo(): GrpcCall<GetCartBasicInfoRequest, GetCartBasicInfoResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            carts[request.token!!.toToken()]?.let { cart ->
                GetCartBasicInfoResponse(
                    token = cart.token.id,
                    active = cart.active,
                    requestedShipDates = cart.getRequestedShipDates(),
                    retailerToken = cart.retailerToken?.id,
                    isForPurchaseOrder = cart.isForPurchaseOrder,
                    version = cart.version,
                )
            } ?: GetCartBasicInfoResponse()
        }
    }

    override fun GetReadyToCheckoutBrandTokens(): GrpcCall<GetReadyToCheckoutBrandTokensRequest, GetReadyToCheckoutBrandTokensResponse> {
        return TestGrpcCall.makeGrpcCall {
            val brandTokens = carts.values
                .filter { it.active }
                .flatMap { cart -> cart.brandCarts }
                .filter { brandCart -> brandCart.cartItems.any { it.quantity > 0 } }
                .map { brandCart -> brandCart.brandToken.id }
                .distinct()
            GetReadyToCheckoutBrandTokensResponse(brandTokens = brandTokens)
        }
    }

    override fun CreateCart(): GrpcCall<CreateCartRequest, CreateCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val token = Token.generate<CART>()
            carts[token] = TestCart(
                token = token,
                retailerToken = request.retailerToken?.toToken(),
                active = true,
                isForPurchaseOrder = request.isForPurchaseOrder == true,
                createdAt = clock.currentDateTime(),
                version = 1,
            )

            CreateCartResponse(token = token.id)
        }
    }

    fun seedCart(cartToken: Token<CART>, retailerToken: Token<RETAILER>?) {
        carts[cartToken] = TestCart(
            token = cartToken,
            retailerToken = retailerToken,
            active = true,
            createdAt = clock.currentDateTime(),
            version = 1,
        )
    }

    fun seedCartItem(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        priceCents: Long,
    ): Token<CART_ITEM> {
        val now = clock.currentDateTime()
        val cart = carts.getValue(cartToken)
        var brandCart = cart.brandCarts.firstOrNull { it.brandToken == brandToken }
        if (brandCart == null) {
            brandCart = TestBrandCart(
                token = Token.generate(),
                brandToken = brandToken,
                cartToken = cartToken,
                retailerToken = cart.retailerToken,
                lastUpdatedByRetailerAt = now,
            )
            cart.brandCarts.add(brandCart)
        }
        val cartItem = TestCartItem(
            token = Token.generate(),
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            productCollectionToken = null,
            quantity = 1L,
            priceCents = priceCents,
            retailPriceCents = 2 * priceCents,
            testerPrice = null,
            currency = CurrencyUnit.USD,
            addedToCartAt = now,
            isCustomProduct = false,
            type = CartItemV2.Type.SINGLE_PRODUCT,
            includesTester = false,
            createdAt = now,
            updatedAt = now,
        )
        brandCart.cartItems.add(cartItem)
        return cartItem.token
    }

    override fun CreateBrandInvoiceCart(): GrpcCall<CreateBrandInvoiceCartRequest, CreateBrandInvoiceCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.cartToken!!.toToken<CART>()
            val retailerToken = request.retailerToken?.toToken<RETAILER>()
            val cart = TestCart(
                token = cartToken,
                retailerToken = retailerToken,
                createdAt = clock.currentDateTime(),
            )

            val brandToken = request.brandToken!!.toToken<BRAND>()
            val brandCart = TestBrandCart(
                token = Token.generate(),
                brandToken = brandToken,
                cartToken = cart.token,
                retailerToken = retailerToken,
                lastUpdatedByRetailerAt = clock.currentDateTime(),
                fulfilledByFaireBenefitsType = faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(
                    cartBrandDb.getFulfilledByFaireStatus(brandToken),
                ),
            )

            publishBrandCart(brandCart.toCartsBrandCartEvent())
            cart.brandCarts.add(brandCart)
            carts[cartToken] = cart

            CreateBrandInvoiceCartResponse(cartToken = cartToken.id)
        }
    }

    override fun SetCartActive(): GrpcCall<SetCartActiveRequest, SetCartActiveResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing token")
            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "No Cart found with token of $cartToken")
            carts[cartToken] = cart
            cart.active = request.active == true
            SetCartActiveResponse()
        }
    }

    override fun CheckoutCart(): GrpcCall<CheckoutCartRequest, CheckoutCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val retailerCartToken = request.retailerCartToken?.toToken<CART>()
                ?: throw CartClientExceptions.badRequest("Retailer cart token must be non-null")
            val orderCartToken = request.orderCartToken?.toToken<CART>()
                ?: throw CartClientExceptions.badRequest("Order cart token must be non-null")

            val retailerCart = carts.getValue(retailerCartToken)
            val brandsToCheckout = request.brandTokens.mapToSet { token -> token.toToken<BRAND>() }
            val maybeOrderCart = checkoutCartActionEmulator.checkoutCart(
                retailerCart = retailerCart,
                brandsToCheckout = brandsToCheckout,
                orderCartToken = orderCartToken,
                includeOnlySelectedItems = request.includeOnlySelectedItems ?: false,
                cartItemTokens = request.cartItemTokens.mapToSet { it.toToken() },
            )

            if (maybeOrderCart != null) {
                carts[orderCartToken] = maybeOrderCart
                retailerCart.active = true
            }
            checkoutRequests[retailerCartToken] = request

            CheckoutCartResponse()
        }
    }

    override fun UpdateRequestedShipDate(): GrpcCall<UpdateRequestedShipDateRequest, UpdateRequestedShipDateResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val token = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing token")
            val brandToken = request.brandToken?.toToken<BRAND>() ?: throw ApiException.badRequest("Missing brandToken")

            val cart = carts[token] ?: throw CartClientExceptions.notFound(message = "Cart not found")
            var brandCart = cart.brandCarts.firstOrNull { it.brandToken == brandToken }
            if (brandCart == null) { // brand invoices
                val requestBrandToken = request.brandToken!!.toToken<BRAND>()
                brandCart = TestBrandCart(
                    token = Token.generate(),
                    brandToken = requestBrandToken,
                    cartToken = cart.token,
                    retailerToken = cart.retailerToken,
                    lastUpdatedByRetailerAt = clock.currentDateTime(),
                    fulfilledByFaireBenefitsType = faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(
                        cartBrandDb.getFulfilledByFaireStatus(brandToken),
                    ),
                )
                cart.brandCarts.add(brandCart)
            }

            brandCart.requestedShipDate = request.requestedShipDate?.let { DateTimes.fromMillis(it) }
            publishBrandCart(brandCart.toCartsBrandCartEvent())
            UpdateRequestedShipDateResponse()
        }
    }

    override fun UpdateCartItemQuantity(): GrpcCall<UpdateCartItemQuantityRequest, UpdateCartItemQuantityResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = requireRequestNotNull(request.cartToken) { "cartToken is required" }.toToken<CART>()
            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "Cart not found")

            val cartItemsByToken = cart.brandCarts
                .flatMap { it.cartItems.map { item -> item.token to (it to item) } }
                .associateBy({ it.first }, { it.second })
            val notFoundTokens = request.itemQuantities.keys.minus(cartItemsByToken.keys.mapToSet { it.id })
            if (notFoundTokens.isNotEmpty()) {
                throw ApiException.notFound(message = "Missing cart items with tokens $notFoundTokens")
            }

            val changedBrandCarts = mutableSetOf<TestBrandCart>()
            for (entry in request.itemQuantities) {
                val cartItemToken = entry.key.toToken<CART_ITEM>()
                val (brandCart, cartItem) = cartItemsByToken.getValue(cartItemToken)
                cartItem.updateQuantity(entry.value)

                brandCart.lastUpdatedByRetailerAt = clock.currentDateTime()
                changedBrandCarts.add(brandCart)
            }
            for (publishableBrandCart in changedBrandCarts) {
                publishBrandCart(publishableBrandCart.toCartsBrandCartEvent())
            }

            UpdateCartItemQuantityResponse()
        }
    }

    override fun SetCartRetailer(): GrpcCall<SetCartRetailerRequest, SetCartRetailerResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val token = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing cart token")
            val retailerToken = request.retailerToken?.toToken<RETAILER>()
            val cart = carts[token] ?: throw CartClientExceptions.notFound(message = "Cart not found")

            cart.brandCarts.forEach { brandCart ->
                brandCart.retailerToken = retailerToken
                publishBrandCart(brandCart.toCartsBrandCartEvent())
            }
            cart.retailerToken = retailerToken

            SetCartRetailerResponse()
        }
    }

    override fun GetCartTotal(): GrpcCall<GetCartTotalRequest, GetCartTotalResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getCartTotal(request)
        }
    }

    override fun GetBrandCartAmounts(): GrpcCall<GetBrandCartAmountsRequest, GetBrandCartAmountsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = request.token?.let { carts[it.toToken()] }
            val brandTokens = request.brandTokens.ifEmpty { cart?.brandCarts.orEmpty().map { it.brandToken.id } }
            GetBrandCartAmountsResponse(
                cartAmountsByBrand = brandTokens.associateWith { brandToken ->
                    val getCartResponse = getCartTotal(
                        GetCartTotalRequest(request.token, request.currency, listOf(brandToken)),
                    )
                    GetBrandCartAmountsResponse.BrandCartAmounts(getCartResponse.amount, getCartResponse.maxItemAmount)
                },
                cartVersion = cart?.version,
            )
        }
    }

    override fun GetOldestCartItemCreatedAt():
        GrpcCall<GetOldestCartItemCreatedAtRequest, GetOldestCartItemCreatedAtResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val token = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing token")
            val cart = carts[token] ?: throw CartClientExceptions.notFound(message = "Cart not found")

            val minCreatedAt = cart.brandCarts.flatMap { it.cartItems }.minOf { it.createdAt?.millis ?: Long.MAX_VALUE }
            GetOldestCartItemCreatedAtResponse(createdAt = if (minCreatedAt == Long.MAX_VALUE) null else minCreatedAt)
        }
    }

    override fun GetCartItemsProductTokenInCart():
        GrpcCall<GetCartItemsProductTokenInCartRequest, GetCartItemsProductTokenInCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing token")
            val addedAfter = request.addedAfter?.let { DateTimes.fromMillis(it) }
            val brandToken = request.brandToken?.toToken<BRAND>()
            val maxResults = request.maxResults?.toInt() ?: Int.MAX_VALUE
            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "Cart not found")

            val cartItemsToCheck = cart.brandCarts.flatMap { it.cartItems }
                .filterIf(brandToken != null) { it.brandToken == brandToken }
                .filterIf(addedAfter != null) { it.addedToCartAt > addedAfter }
                .sortedByDescending { it.addedToCartAt }

            val productsToCheck = cartItemsToCheck.map { it.productToken }
            val productsByToken = cartProductDb.loadCartProductsForUpdate(productsToCheck)

            val cartItemProductTokens = cartItemsToCheck
                .asSequence()
                .filter { !productsByToken.getValue(it.productToken).isDeleted }
                .take(maxResults)
                .map { CartItemProductToken(it.productToken.id, it.addedToCartAt.millis) }
                .toList()

            GetCartItemsProductTokenInCartResponse(cartItemProductTokens = cartItemProductTokens)
        }
    }

    override fun ExcludeProductTokensInCart():
        GrpcCall<ExcludeProductTokensInCartRequest, ExcludeProductTokensInCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.cartToken?.toToken<CART>() ?: throw ApiException.badRequest("Missing cartToken")
            if (request.productTokens.isEmpty()) {
                return@makeGrpcCall ExcludeProductTokensInCartResponse(productTokens = listOf())
            }
            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "Cart not found")
            val brandToken = request.brandToken?.toToken<BRAND>()

            val productTokensInCart = cart.brandCarts.asSequence()
                .filterIf(brandToken != null) { it.brandToken == brandToken }
                .flatMap { it.cartItems.asSequence() }
                .filter { it.quantity > 0 }
                .mapToSet { it.productToken.id }
            val excluded = request.productTokens - productTokensInCart

            ExcludeProductTokensInCartResponse(productTokens = excluded)
        }
    }

    override fun FetchCartItemsForBrands(): GrpcCall<FetchCartItemsForBrandsRequest, FetchCartItemsForBrandsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val items = fetchCartItemsForBrands(
                cartToken = request.token!!.toToken(),
                brandTokens = request.brandTokens.map { it.toToken() },
                includeDeleted = request.includeDeleted == true,
            )

            FetchCartItemsForBrandsResponse(items = items)
        }
    }

    override fun FetchBrandCartWithItems(): GrpcCall<FetchBrandCartWithItemsRequest, FetchBrandCartWithItemsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.token!!.toToken<CART>()
            if (request.includeAutoRemovedBrandCarts == true && cartToken in overrideFetchBrandWithCartItemsResponses) {
                return@makeGrpcCall overrideFetchBrandWithCartItemsResponses.getValue(cartToken)
            }

            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "Cart not found")
            val brandTokens = request.brandTokens.map { it.toToken<BRAND>() }
            val state = request.state

            val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            val isSaveForLaterFaireSourceEnabled = retailerSessionData?.let {
                settings.get(it, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)
            } ?: false

            val brandCartsWithItems = cart.brandCarts
                .filterIf(brandTokens.isEmpty() && (request.isFbfBenefitsRetailer ?: false)) {
                    it.fulfilledByFaireBenefitsType != FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
                }
                .filterIf(brandTokens.isNotEmpty()) {
                    it.brandToken in brandTokens
                }
                .filterIfNotNull(state) { testBrandCart, brandCartState ->
                    testBrandCart.state == brandCartState
                }
                .let { testBrandCarts ->
                    if (isSaveForLaterFaireSourceEnabled) {
                        testBrandCarts.sortedWith(
                            compareBy<TestBrandCart> { it.state }
                                .thenByDescending { it.lastItemAddedAt }
                                .thenBy { it.brandToken.id },
                        )
                    } else {
                        testBrandCarts.sortedWith(
                            compareByDescending<TestBrandCart> { it.lastItemAddedAt }.thenBy { it.brandToken.id },
                        )
                    }
                }
                .map { testBrandCart ->
                    testBrandCart.toBrandCartWithItemsField(testBrandCart.cartItems.filter { it.quantity > 0 })
                }

            FetchBrandCartWithItemsResponse(brandCarts = brandCartsWithItems)
        }
    }

    override fun ValidateCartItemsForOrder():
        GrpcCall<ValidateCartItemsForOrderRequest, ValidateCartItemsForOrderResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.token?.toToken<CART>() ?: throw ApiException.badRequest("Missing token")
            val itemsToVerify = request.itemTokens.map { it.toToken<CART_ITEM>() }
            getValidateCartItemsForOrderResponse(cartToken, itemsToVerify)
        }
    }

    override fun GetOrderCartData(): GrpcCall<GetOrderCartDataRequest, GetOrderCartDataResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val includeOnlySelectedItems = request.includeOnlySelectedItems ?: false
            val leanCart = getLeanCart(request.token!!.toToken(), includeOnlySelectedItems)
            val items = fetchCartItemsForBrands(
                cartToken = request.token!!.toToken(),
                brandTokens = request.brandTokens.map { it.toToken() },
                includeDeleted = false,
                includeOnlySelectedItems = includeOnlySelectedItems,
            )

            val validationResponse = getValidateCartItemsForOrderResponse(
                cartToken = request.token!!.toToken(),
                itemsToVerify = items.map { it.cartItemToken },
            )

            GetOrderCartDataResponse(
                cart = leanCart,
                items = items,
                failureReason = validationResponse.failureReason,
                failedBrandTokens = validationResponse.failedBrandTokens,
                failureMessageKey = validationResponse.failureMessageKey,
            )
        }
    }

    override fun AddItemsToCart(): GrpcCall<AddItemsToCartRequest, AddItemsToCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.cartToken!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
            updateCartActionEmulator.addItems(cart, request.items.map { SimpleAddItem.fromProto(it) })

            AddItemsToCartResponse()
        }
    }

    override fun AddOrIncrementCartItems(): GrpcCall<AddOrIncrementCartItemsRequest, AddOrIncrementCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            requestRecorder.recordRequestAndThrowIfSet(CartsServiceClient::AddOrIncrementCartItems, request)
            carts[request.cartToken!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")

            AddOrIncrementCartItemsResponse(
                updateCartResponse = UpdateCartResponseV2(),
            )
        }
    }

    override fun SessionlessAddOrIncrementCartItems():
        GrpcCall<SessionlessAddOrIncrementCartItemsRequest, AddOrIncrementCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            requestRecorder.recordRequestAndThrowIfSet(CartsServiceClient::SessionlessAddOrIncrementCartItems, request)
            val cart = carts[request.cartToken!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")

            // Like the real action, add or increment individual items on the retailer's behalf. Prepack (collection)
            // items are only recorded: the emulator cannot destructure collections into cart items. The emulator
            // also needs an action scope (for the locale), so tests that invoke a job handler directly, outside any
            // request, get the historical record-only behaviour.
            val individualItems = request.items
                .filter { it.productCollectionToken == null }
                .map { SimpleAddItem(productOptionToken = it.productOptionToken!!.toToken(), quantity = it.quantityIncrease!!) }
            if (individualItems.isNotEmpty() && actionScope.inScope()) {
                updateCartActionEmulator.addItems(cart, individualItems)
            }

            AddOrIncrementCartItemsResponse(
                updateCartResponse = UpdateCartResponseV2(token = cart.token.id),
            )
        }
    }

    override fun GetBrandInvoiceOrPurchaseOrderCarts():
        GrpcCall<GetBrandInvoiceOrPurchaseOrderCartsRequest, GetBrandInvoiceOrPurchaseOrderCartsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartProtos = request.tokens.associateWith { token ->
                val cart = carts[token.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
                testCartItemAugmentor.augmentWithProductFields(cart.toCartProto())
            }
            GetBrandInvoiceOrPurchaseOrderCartsResponse(
                carts = cartProtos,
            )
        }
    }

    override fun UpdateBrandInvoiceOrPurchaseOrderCart():
        GrpcCall<UpdateBrandInvoiceOrPurchaseOrderCartRequest, UpdateBrandInvoiceOrPurchaseOrderCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.token!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
            updateCartActionEmulator.update(cart, request)

            // At the time of writing, the response isn't used anywhere in backend, so we can leave it empty.
            UpdateBrandInvoiceOrPurchaseOrderCartResponse()
        }
    }

    override fun ShouldUpdateBrandInvoiceCart():
        GrpcCall<ShouldUpdateBrandInvoiceCartRequest, ShouldUpdateBrandInvoiceCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.token!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
            val result = shouldUpdateBrandInvoiceActionEmulator.shouldUpdate(cart, request)
            ShouldUpdateBrandInvoiceCartResponse(
                shouldUpdate = result,
            )
        }
    }

    override fun CreateNewBrandInvoiceCartItems():
        GrpcCall<CreateNewBrandInvoiceCartItemsRequest, CreateNewBrandInvoiceCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.token!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
            updateCartActionEmulator.createItems(cart, request)

            // At the time of writing, the response isn't used in backend so we can leave this empty.
            CreateNewBrandInvoiceCartItemsResponse()
        }
    }

    override fun GetTaxDetailsForBrandCarts():
        GrpcCall<GetTaxDetailsForBrandCartsRequest, GetTaxDetailsForBrandCartsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartToken = request.cartToken?.toToken<CART>() ?: throw ApiException.badRequest("Missing cart token")
            val brandTokens = request.brandTokens.mapToSet { it.toToken<BRAND>() }

            val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "cart not found")
            val brandCartTaxDetails = cart.brandCarts
                .filter { brandTokens.contains(it.brandToken) }
                .map { brandCart ->
                    val taxDetails = brandCart.cartItems
                        .filter { it.quantity > 0 }
                        .flatMap { it.taxDetails }
                    BrandCartTaxDetails(
                        brandToken = brandCart.brandToken.id,
                        taxDetails = taxDetails,
                    )
                }

            return@makeGrpcCall GetTaxDetailsForBrandCartsResponse(brandCartTaxDetails = brandCartTaxDetails)
        }
    }

    override fun SetTaxDetails(): GrpcCall<SetTaxDetailsRequest, SetTaxDetailsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cartItemTokens = request.cartItemTaxDetails.mapToSet { it.cartItemToken!!.toToken<CART_ITEM>() }
            // This is inefficient but is probably fine for testing purposes
            val cartItems = carts.values
                .flatMap { cart -> cart.brandCarts.flatMap { it.cartItems } }
                .filter { it.token in cartItemTokens }
                .associateBy { it.token }

            for (cartItemTaxDetails in request.cartItemTaxDetails) {
                val cartItem = cartItems.getValue(cartItemTaxDetails.cartItemToken!!.toToken())
                cartItem.setTaxDetails(cartItemTaxDetails.taxDetails)
            }

            SetTaxDetailsResponse()
        }
    }

    // Fake GRPC that only exists for backend tests
    // TODO: Remove this and replace with a non grpc helper
    //       https://fairewholesale.atlassian.net/browse/FD-284330
    fun UpdateCart(): GrpcCall<UpdateCartShadowRequest, UpdateCartResponseV2> {
        return TestGrpcCall.makeGrpcCall { request ->
            val cart = carts[request.cartToken!!.toToken()] ?: throw CartClientExceptions.notFound(message = "cart not found")
            updateCartActionEmulator.update(cart, request)
        }
    }

    override fun UpdateAutoMovedBrandCarts():
        GrpcCall<UpdateAutoMovedBrandCartsRequest, UpdateAutoMovedBrandCartsResponse> {
        return TestGrpcCall.makeGrpcCall {
            UpdateAutoMovedBrandCartsResponse()
        }
    }

    override fun CheckReplicatedEntities(): GrpcCall<CheckReplicatedEntitiesRequest, CheckReplicatedEntitiesResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            val entityToken = request.entityTokens.singleOrNull() ?: throw CartClientExceptions.badRequest("Missing retailer token")
            val response = overrideEntityReplicatedCheck?.let { mock ->
                if (mock.currentAttempts > mock.returnAfterXAttempts) {
                    CheckReplicatedEntitiesResponse(
                        entitiesResponse = if (mock.found) {
                            listOf(ReplicatedEntityResponse(entityToken, mock.sourceVersion))
                        } else {
                            listOf()
                        },
                    )
                } else {
                    mock.currentAttempts++
                    CheckReplicatedEntitiesResponse(entitiesResponse = listOf())
                }
            } ?: CheckReplicatedEntitiesResponse(
                entitiesResponse = listOf(ReplicatedEntityResponse(entityToken = entityToken)),
            )

            val retailerChecks = checkEntitiesRequests.getOrElse(entityToken) {
                mutableListOf()
            }
            retailerChecks.add(response)
            checkEntitiesRequests[entityToken] = retailerChecks

            response
        }
    }

    // todo(felipe.oliveira): implement this method when adding tests to monolith
    override fun GetCartShippingCostEstimate():
        GrpcCall<GetCartShippingCostEstimateRequest, GetCartShippingCostEstimateResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            overrideGetCartShippingCostEstimateResponses[request.cartToken!!.toToken()]
                ?: GetCartShippingCostEstimateResponse()
        }
    }

    override fun SetBrokerageFeeEstimates():
        GrpcCall<SetBrokerageFeeEstimatesRequest, SetBrokerageFeeEstimatesResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetBrokerageFeeEstimatesResponse()
        }
    }

    override fun SetBrokerageFeeForBrandCart():
        GrpcCall<SetBrokerageFeeForBrandCartRequest, SetBrokerageFeeForBrandCartResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            requestRecorder.recordRequestAndThrowIfSet(CartsServiceClient::SetBrokerageFeeForBrandCart, request)
            SetBrokerageFeeForBrandCartResponse(
                isSuccess = true,
            )
        }
    }

    override fun SetImportFees():
        GrpcCall<SetImportFeesRequest, SetImportFeesResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetImportFeesResponse()
        }
    }

    override fun GetUnlistedProductCount(): GrpcCall<GetUnlistedProductCountRequest, GetUnlistedProductCountResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetUnlistedProductCountResponse(
                unlistedProductCountByBrandOrderToken = nextGetUnlistedProductCountResponses.removeFirstOrNull()
                    ?: mapOf(),
            )
        }
    }

    override fun AssociateUnlistedProducts():
        GrpcCall<AssociateUnlistedProductsRequest, AssociateUnlistedProductsResponse> {
        return TestGrpcCall.makeGrpcCall {
            AssociateUnlistedProductsResponse()
        }
    }

    override fun GetUnlistedProducts(): GrpcCall<GetUnlistedProductsRequest, GetUnlistedProductsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetUnlistedProductsResponse(
                unlistedProductsByBrandToken = nextGetUnlistedProductsResponses.removeFirstOrNull()
                    ?: mapOf(),
            )
        }
    }

    override fun GetRecentlyPurchasableCartItem():
        GrpcCall<GetRecentlyPurchasableCartItemRequest, GetRecentlyPurchasableCartItemResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            if (request.retailerToken == null) {
                throw CartClientExceptions.badRequest("retailerToken is required")
            }
            GetRecentlyPurchasableCartItemResponse()
        }
    }

    fun addNextGetUnlistedProductCountResponse(response: Map<String, Long>) {
        nextGetUnlistedProductCountResponses.add(response)
    }

    fun addNextGetUnlistedProductsResponse(response: Map<String, List<UnlistedProduct>>) {
        nextGetUnlistedProductsResponses.add(response.mapValues { UnlistedProducts(it.value) })
    }

    fun overrideGetLeanCartResponse(cartToken: Token<CART>, leanCartResponse: GetLeanCartResponse) {
        overrideGetLeanCartResponses[cartToken] = leanCartResponse
    }

    fun overrideValidationResponse(cartToken: Token<CART>, response: ValidateCartItemsForOrderResponse) {
        overrideValidateItemForOrderResponses[cartToken] = response
    }

    fun overrideValidationResponseForItem(
        cartItemToken: Token<CART_ITEM>,
        response: ValidateCartItemsForOrderResponse,
    ) {
        overrideValidationResponseForItem[cartItemToken] = response
    }

    fun overrideCartShippingCostEstimateResponse(
        cartToken: Token<CART>,
        response: GetCartShippingCostEstimateResponse,
    ) {
        overrideGetCartShippingCostEstimateResponses[cartToken] = response
    }

    fun getCheckoutRequestForRetailerCart(retailerCart: Token<CART>): CheckoutCartRequest {
        return checkoutRequests.getValue(retailerCart)
    }

    fun unselectCartItemsForProducts(cartToken: Token<CART>, productTokens: Set<Token<PRODUCT>>) {
        val items = carts.getValue(cartToken).brandCarts
            .flatMap { it.cartItems }
            .filter { it.productToken in productTokens }
        check(items.isNotEmpty()) { "No cart items found in $cartToken for products $productTokens" }
        for (item in items) {
            item.selected = false
        }
    }

    fun overrideFetchBrandCartWithItemsResponseForCart(cartToken: Token<CART>, response: FetchBrandCartWithItemsResponse) {
        overrideFetchBrandWithCartItemsResponses[cartToken] = response
    }

    fun overrideGetCartTotalResponseForCart(cartToken: Token<CART>, response: GetCartTotalResponse) {
        overrideGetCartTotalResponses[cartToken] = response
    }

    private fun publishBrandCart(event: CartsBrandCartEvent) {
        try {
            eventBus.simulatePublish(event)
        } catch (e: Exception) {
            // Since we don't publish carts and cart_items from simulator, the syncAssociations will fail.
        }
    }

    override fun captureState(): State {
        return State(
            carts = carts,
            overrideGetCartResponses = overrideGetCartResponses,
            overrideValidateItemForOrderResponses = overrideValidateItemForOrderResponses,
            overrideValidationResponseForItem = overrideValidationResponseForItem,
            overrideRetailerReplicatedCheck = overrideEntityReplicatedCheck,
            productEvents = cartProductDb.getState(),
            productOptionEvents = cartProductOptionDb.getState(),
            productCollectionEvents = cartProductCollectionDb.getState(),
            retailerEvents = cartRetailerDb.getState(),
            userEvents = cartUserDb.getState(),
            brandEvents = cartBrandDb.getState(),
            brandInvoiceEvents = brandInvoiceDb.getState(),
            overrideGetCartShippingCostEstimateResponses = overrideGetCartShippingCostEstimateResponses,
            overrideFetchBrandWithCartItemsResponses = overrideFetchBrandWithCartItemsResponses,
            overrideGetCartTotalResponses = overrideGetCartTotalResponses,
            overrideGetLeanCartResponses = overrideGetLeanCartResponses,
        )
    }

    override fun restoreState(state: State) {
        carts = state.carts
        overrideGetCartResponses = state.overrideGetCartResponses
        overrideValidateItemForOrderResponses = state.overrideValidateItemForOrderResponses
        overrideValidationResponseForItem = state.overrideValidationResponseForItem
        overrideEntityReplicatedCheck = state.overrideRetailerReplicatedCheck
        cartProductDb.setState(state.productEvents)
        cartProductOptionDb.setState(state.productOptionEvents)
        cartProductCollectionDb.setState(state.productCollectionEvents)
        cartRetailerDb.setState(state.retailerEvents)
        cartUserDb.setState(state.userEvents)
        cartBrandDb.setState(state.brandEvents)
        brandInvoiceDb.setState(state.brandInvoiceEvents)
    }

    private fun getCartTotal(request: GetCartTotalRequest): GetCartTotalResponse {
        if (overrideGetCartTotalResponses.containsKey(request.token!!.toToken())) {
            return overrideGetCartTotalResponses.getValue(request.token!!.toToken())
        }

        val cart = carts[request.token!!.toToken()] ?: throw CartClientExceptions.notFound(message = "Cart not found")

        val currency = request.currency?.toJodaCurrencyUnit()
            ?: throw ApiException.badRequest("Missing or invalid currency")

        val brandTokens = request.brandTokens.map { it.toToken<BRAND>() }
        val cartItems = cart.brandCarts
            .filterIf(brandTokens.isNotEmpty()) { brandTokens.contains(it.brandToken) }
            .flatMap { it.cartItems }

        val totalAmount = cartItems
            .map { it.totalPrice }
            .sumByFaireMoney(currency) { itemTotal ->
                moneyChanger.convert(itemTotal, currency)
            }

        val maxAmount = cartItems
            .map { moneyChanger.convert(it.singleItemPrice, currency) }
            .maxByOrNull { it.amountCents!! }
            ?: moneyOf(0, currency)

        return GetCartTotalResponse(amount = totalAmount, maxItemAmount = maxAmount)
    }

    private fun getLeanCart(token: Token<CART>, includeOnlySelectedItems: Boolean = false): LeanCart {
        if (overrideGetLeanCartResponses.containsKey(token)) {
            return overrideGetLeanCartResponses.getValue(token).cart!!
        }

        val overriddenCart = overrideGetCartResponses.remove(token)
        val cart = carts[token]
        return overriddenCart?.toLeanCartProto(includeOnlySelectedItems)
            ?: (
                cart?.toLeanCartProto(includeOnlySelectedItems)
                    ?: throw GrpcException(GrpcStatus.Companion.NOT_FOUND, "Cart not found")
                )
    }

    private fun fetchCartItemsForBrands(
        cartToken: Token<CART>,
        brandTokens: List<Token<BRAND>>,
        includeDeleted: Boolean = false,
        includeOnlySelectedItems: Boolean = false,
    ): List<CartItemWithoutProductFields> {
        val cart = carts[cartToken] ?: throw CartClientExceptions.notFound(message = "Cart not found")
        return cart.brandCarts.asSequence()
            .filterIf(brandTokens.isNotEmpty()) { it.brandToken in brandTokens }
            .flatMap { it.cartItems.asSequence() }
            .filterIf(!includeDeleted) { it.quantity > 0 }
            .filterIf(includeOnlySelectedItems) { it.selected }
            .map { it.toCartItemWithoutProductFields() }
            .toList()
    }

    private fun getValidateCartItemsForOrderResponse(
        cartToken: Token<CART>,
        itemsToVerify: List<Token<CART_ITEM>>,
    ): ValidateCartItemsForOrderResponse {
        if (cartToken in overrideValidateItemForOrderResponses) {
            return overrideValidateItemForOrderResponses.getValue(cartToken)
        }

        return overrideValidationResponseForItem.entries
            .firstOrNull { it.key in itemsToVerify }
            ?.value
            ?: ValidateCartItemsForOrderResponse()
    }
}

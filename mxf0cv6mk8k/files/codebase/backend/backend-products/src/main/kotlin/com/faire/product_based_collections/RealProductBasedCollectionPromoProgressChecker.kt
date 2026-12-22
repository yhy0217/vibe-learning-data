package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.CartClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrandsWithTokens
import com.faire.core.cache.getRetailer
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.AccountDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.core.session.buildFromSession
import com.faire.money.MoneyChanger
import com.faire.orders.CheckoutOptions
import com.faire.orders.CheckoutOrderCalculator
import com.faire.persistence.Transactor
import com.faire.product_based_collections.ProductBasedCollectionPromoProgressChecker.OrderAmountProgress
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.QUALIFICATION_TYPE_UNKNOWN
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import com.faire.users.UserQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

@Singleton
internal class RealProductBasedCollectionPromoProgressChecker @Inject constructor(
    private val transactor: Transactor,
    private val cartClient: CartClient,
    private val sessionDataProvider: SessionDataProvider,
    private val accountDataProviderFactory: AccountDataProvider.Factory,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val orderCalculator: CheckoutOrderCalculator,
    private val moneyChanger: MoneyChanger,
    private val wireCache: WireCache,
    private val wireAdapter: WireAdapter,
    private val insiderBenefitService: CoreInsiderBenefitService,
) : ProductBasedCollectionPromoProgressChecker {

    override fun getRetailerCollectionPromoProgress(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        promoToken: Token<PRODUCT_BASED_COLLECTION_PROMO>,
    ): OrderAmountProgress {
        val brandPbcMetadata = transactor.callReplicaReadOnly { session ->
            // The query enforces the IDOR-safety conditions (matching collection token, collection
            // PUBLISHED, promo active) so that a mismatched / draft / inactive token is
            // indistinguishable from one that doesn't exist. See FD-342077.
            val dbPromo = ProductBasedCollectionPromoQueries.findActivePromoInPublishedCollection(
                session = session,
                productBasedCollectionToken = productBasedCollectionToken,
                promoToken = promoToken,
            ) ?: throw notFound()
            val dbProductBasedCollection = dbPromo.productBasedCollection

            val brandToken = checkNotNull(dbProductBasedCollection.brand.token) {
                "ProductBasedCollectionPromo ${dbPromo.token} does not have a brand."
            }
            val minimumOrderAmount = checkNotNull(dbPromo.minOrderAmount) {
                "ProductBasedCollectionPromo ${dbPromo.token} does not have a minimum order amount."
            }

            BrandPbcMetadata(
                brandToken = brandToken,
                minimumOrderAmount = minimumOrderAmount,
                qualificationType = dbPromo.qualificationType,
                productTokens = dbProductBasedCollection.getActiveItems().mapToSet { it.product.token },
            )
        }

        return when (brandPbcMetadata.qualificationType) {
            MINIMUM_AMOUNT -> {
                calculateOrderAmountProgressForRetailerInSession(
                    brandToken = brandPbcMetadata.brandToken,
                    collectionProductTokens = brandPbcMetadata.productTokens,
                    minimumOrderAmount = brandPbcMetadata.minimumOrderAmount,
                )
            }
            MINIMUM_QUANTITY -> {
                throw NotImplementedError("MINIMUM_QUANTITY is not implemented yet.")
            }
            QUALIFICATION_TYPE_UNKNOWN -> {
                throw IllegalStateException("Unknown qualification type: ${brandPbcMetadata.qualificationType}")
            }
        }
    }

    private fun calculateOrderAmountProgressForRetailerInSession(
        brandToken: Token<BRAND>,
        collectionProductTokens: Set<Token<PRODUCT>>,
        minimumOrderAmount: FaireMoney,
    ): OrderAmountProgress {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailer = accountDataProviderFactory.buildFromSession(sessionData).retailer

        val userToken = sessionData.userToken
        checkNotNull(userToken) {
            "No user token in session data"
        }

        val retailerToken = sessionData.retailerToken
        checkNotNull(retailerToken) {
            "Must be retailer in session to fetch and check against cart"
        }

        val retailerCartToken = retailer?.activeCartToken?.toToken<CART>()
        checkNotNull(retailerCartToken) {
            "Retailer does not have active cart"
        }

        val retailerCurrency = userSessionCurrencyProvider.get()
        val zeroProgressResponse = OrderAmountProgress(
            minimumOrderAmount = moneyChanger.convert(minimumOrderAmount, retailerCurrency),
            currentOrderAmount = moneyOf(0L, retailerCurrency),
        )

        val collectionProductCartItems = cartClient.fetchByToken(
            token = retailerCartToken,
            brandTokensFilter = listOf(brandToken),
        ).items.filter { it.productToken in collectionProductTokens }

        // No cart items, no progress
        if (collectionProductCartItems.isEmpty()) return zeroProgressResponse

        val retailerWithFallback = retailer ?: wireCache.getRetailer(retailerToken)
        val brandTokens = collectionProductCartItems.mapToSet { it.brandToken }
        val brands = wireCache.getBrandsWithTokens(brandTokens).values
        val insiderBenefitsByBrand = insiderBenefitService.getBenefitsByBrandExtended(
            retailer = retailerWithFallback,
            brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = false,
        )
        val paymentInstrument = transactor.callReplicaReadOnly { session ->
            val dbPaymentInstrument = UserQueries.findByToken(session, userToken).defaultInstrumentLink
            dbPaymentInstrument?.let { wireAdapter.toWire(it) }
        }

        // TODO(PD): This is doing way too much work just to get the post-PSP item prices, this should be reworked
        //           to be more tactical.
        val calculatedOrder = orderCalculator.fromCartItems(
            retailer = retailerWithFallback,
            mainCartItems = collectionProductCartItems,
            insiderBenefitsByBrand = insiderBenefitsByBrand,
            options = CheckoutOptions(
                requestedShipDates = mapOf(),
                promoCodeDiscounts = listOf(),
            ),
            shippingAddressToken = null,
            paymentInstrument = paymentInstrument,
        ).mainOrder

        val brandOrderGroupForBrand = calculatedOrder.brandOrdersGroups[brandToken]
        if (brandOrderGroupForBrand == null) {
            logger.warn("Could not find brand order group for brand $brandToken when checking progress for $retailerToken")
            return zeroProgressResponse
        }

        val currentOrderAmount = brandOrderGroupForBrand.retailerItemsTotalAfterItemLevelDiscount()
        return zeroProgressResponse.copy(currentOrderAmount = currentOrderAmount)
    }

    private data class BrandPbcMetadata(
        val brandToken: Token<BRAND>,
        val minimumOrderAmount: FaireMoney,
        val qualificationType: ProductBasedCollectionPromo.QualificationType,
        val productTokens: Set<Token<PRODUCT>>,
    )
}

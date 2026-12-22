package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.PrepackCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolverPriceFetcher.CartItemPrices
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.v2.CartProductCollectionItem
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PREPACK
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class ChangeQuantityCartItemIssueResolver @Inject constructor(
    private val cartProductLoader: CartProductLoader,
    private val clock: Clock,
    private val dbCartItemFactory: DbCartItem.Factory,
    private val wireAdapter: WireAdapter,
    private val cartItemIssueResolverPriceFetcher: CartItemIssueResolverPriceFetcher,
) : SingleCartItemIssueResolver, PrepackCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        val suggestedQuantity = getSuggestedQuantity(session, dbCartItemIssue) ?: return null
        val originalQuantity = dbCartItemIssue.cartItem.quantity
        dbCartItemIssue.cartItem.updateQuantity(suggestedQuantity)

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.QUANTITY_UPDATED,
            metadata = CartItemIssueMetadata(originalQuantity = originalQuantity),
        )
    }

    /**
     * Updates [dbCartItem] to [suggestedQuantity]. Used by the synchronous fix-cart-issues endpoint
     * to bypass [AutoResolutionEngine] (which is async and ticket-backed) and apply quantity-class
     * fixes directly inside the request's transaction.
     */
    fun resolve(session: WriteSession, dbCartItem: DbCartItem, suggestedQuantity: Long) {
        require(suggestedQuantity >= 0) { "Suggested quantity must not be negative" }
        if (dbCartItem.quantity == suggestedQuantity) return
        dbCartItem.updateQuantity(suggestedQuantity)
        session.update(dbCartItem)
    }

    override fun tryResolvePrepack(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
        prepackToken: Token<PREPACK>,
        dbPrepackCartItems: List<DbCartItem>,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        val suggestedQuantity = getSuggestedQuantity(session, dbCartItemIssue) ?: return null

        val validatedPrepackUpdateData = getValidatedPrepackUpdateData(
            session = session,
            prepackToken = prepackToken,
            representativeDbCartItem = dbCartItemIssue.cartItem,
            dbPrepackCartItems = dbPrepackCartItems,
        ) ?: return null

        val prepackSavedForLater = suggestedQuantity > 0 &&
            (dbPrepackCartItems.filter { it.quantity > 0 }.minByOrNull { it.token } ?: dbCartItemIssue.cartItem)
                .savedForLater

        updateOrRemoveCartItemsForPrepack(
            session = session,
            dbPrepackCartItems = dbPrepackCartItems,
            prepackItems = validatedPrepackUpdateData.prepackItems,
            prepackQuantity = suggestedQuantity,
            savedForLater = prepackSavedForLater,
        )

        createNewCartItemsForPrepack(
            session = session,
            prepackToken = prepackToken,
            representativeDbCartItem = dbCartItemIssue.cartItem,
            savedForLater = prepackSavedForLater,
            prepackQuantity = suggestedQuantity,
            newPrepackItems = validatedPrepackUpdateData.newPrepackItems,
            pricesByProductOptionToken = validatedPrepackUpdateData.newPricesByProductOptionTokens,
        )

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.QUANTITY_UPDATED,
            metadata = CartItemIssueMetadata(originalPrepackRatio = validatedPrepackUpdateData.prepackStructure),
        )
    }

    private fun getSuggestedQuantity(session: ReadSession, dbCartItemIssue: DbCartItemIssue): Long? {
        val suggestedQuantity = dbCartItemIssue.suggestedQuantity
        if (suggestedQuantity == null) {
            logger.error("No suggested quantity for cart item issue ${dbCartItemIssue.id}")
            return null
        }

        if (suggestedQuantity < 0) {
            val metadata = mapOf(
                LogMetadataKeys.CART_ITEM_TOKEN to dbCartItemIssue.cartItem.token.id,
                LogMetadataKeys.BRAND_TOKEN to dbCartItemIssue.cartItem.brandToken.id,
                LogMetadataKeys.PRODUCT_TOKEN to dbCartItemIssue.cartItem.productToken.id,
                LogMetadataKeys.QUANTITY to suggestedQuantity,
            )
            logger.error("Invalid negative quantity for cart item issue resolution", metadata)
            return null
        }

        if (suggestedQuantity == 0L) {
            val metadata = mapOf(
                LogMetadataKeys.CART_ITEM_TOKEN to dbCartItemIssue.cartItem.token.id,
                LogMetadataKeys.BRAND_TOKEN to dbCartItemIssue.cartItem.brandToken.id,
                LogMetadataKeys.PRODUCT_TOKEN to dbCartItemIssue.cartItem.productToken.id,
                LogMetadataKeys.QUANTITY to suggestedQuantity,
            )
            logger.error("Zero quantity for cart item issue resolution", metadata)
        }

        return suggestedQuantity
    }

    private fun getValidatedPrepackUpdateData(
        session: ReadSession,
        prepackToken: Token<PREPACK>,
        representativeDbCartItem: DbCartItem,
        dbPrepackCartItems: List<DbCartItem>,
    ): PrepackUpdateData? {
        val logMetadata = mapOf(
            LogMetadataKeys.CART_ITEM_TOKEN to representativeDbCartItem.token.id,
            LogMetadataKeys.BRAND_TOKEN to representativeDbCartItem.brandToken.id,
            LogMetadataKeys.PRODUCT_TOKEN to representativeDbCartItem.productToken.id,
            LogMetadataKeys.PREPACK_TOKEN to prepackToken.id,
        )

        val prepack = cartProductLoader.loadCartProductCollections(listOf(prepackToken))[prepackToken]
        if (prepack == null) {
            logger.error("Unable to load prepack $prepackToken for cart item issue resolution", logMetadata)
            return null
        }

        val prepackItems = prepack.allItems
        val existingProductOptionTokens = dbPrepackCartItems.mapNotNullToSet { it.productOptionToken }
        val newPrepackItems = prepackItems.filter { item ->
            item.productOptionToken !in existingProductOptionTokens && item.productOptionToken != null
        }

        val dbCart = representativeDbCartItem.cart
        if (newPrepackItems.isNotEmpty() && representativeDbCartItem.brandCart.cartToken != dbCart.token) {
            logger.warn(
                "Skipping prepack resolution because the cart item's brand cart is in another cart",
                logMetadata + mapOf(
                    LogMetadataKeys.CART_TOKEN to dbCart.token.id,
                    LogMetadataKeys.BRAND_CART_TOKEN to representativeDbCartItem.brandCartToken.id,
                ),
            )
            return null
        }

        val newProductOptionTokens = newPrepackItems.mapNotNull { it.productOptionToken }
        val newProductOptionsForPriceProviderByToken = getProductOptionsForPriceProviderByToken(
            session = session,
            productOptionTokens = newProductOptionTokens,
        )

        val newPricesByProductOptionTokens = cartItemIssueResolverPriceFetcher.fetchOptionPrices(
            session = session,
            dbCart = dbCart,
            productOptions = newProductOptionsForPriceProviderByToken.values.toList(),
        )

        if (!newPricesByProductOptionTokens.keys.containsAll(newProductOptionTokens)) {
            logger.error("Unable to fetch prices for all product options in prepack $prepackToken", logMetadata)
            return null
        }

        return PrepackUpdateData(
            prepackItems = prepackItems,
            newPrepackItems = newPrepackItems,
            newPricesByProductOptionTokens = newPricesByProductOptionTokens,
            prepackStructure = prepack.prepackStructure,
        )
    }

    private fun updateOrRemoveCartItemsForPrepack(
        session: WriteSession,
        dbPrepackCartItems: List<DbCartItem>,
        prepackItems: List<CartProductCollectionItem>,
        prepackQuantity: Long,
        savedForLater: Boolean,
    ) {
        // delete items that are no longer in the prepack and update modified items
        for (dbPrepackCartItem in dbPrepackCartItems) {
            val prepackItem = prepackItems.firstOrNull { it.productOptionToken == dbPrepackCartItem.productOptionToken }

            if (prepackItem == null) {
                dbPrepackCartItem.updateQuantity(0)
            } else {
                dbPrepackCartItem.updateQuantity(prepackItem.quantity * prepackQuantity)
                dbPrepackCartItem.savedForLater = savedForLater
            }
        }
    }

    private fun createNewCartItemsForPrepack(
        session: WriteSession,
        prepackToken: Token<PREPACK>,
        representativeDbCartItem: DbCartItem,
        savedForLater: Boolean,
        prepackQuantity: Long,
        newPrepackItems: List<CartProductCollectionItem>,
        pricesByProductOptionToken: Map<Token<TokenType.PRODUCT_OPTION>, CartItemPrices>,
    ) {
        if (newPrepackItems.isEmpty()) return

        val dbCart = representativeDbCartItem.cart

        for (prepackItem in newPrepackItems) {
            val productOptionToken = prepackItem.productOptionToken!!
            val price = pricesByProductOptionToken.getValue(productOptionToken)

            dbCartItemFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCart,
                dbBrandCart = representativeDbCartItem.brandCart,
                isCustomProduct = false,
                brandToken = representativeDbCartItem.brandToken,
                productToken = representativeDbCartItem.productToken,
                productOptionToken = productOptionToken,
                price = price.wholesalePrice,
                retailPrice = price.retailPrice,
                quantity = prepackItem.quantity * prepackQuantity,
                includesTester = false,
                testerPriceCents = null,
                addedToCartAt = clock.currentDateTime(),
                productCollectionToken = prepackToken,
                savedForLater = savedForLater,
                selected = representativeDbCartItem.selected,
            )
        }
    }

    private fun getProductOptionsForPriceProviderByToken(
        session: ReadSession,
        productOptionTokens: Collection<Token<TokenType.PRODUCT_OPTION>>,
    ): Map<Token<TokenType.PRODUCT_OPTION>, ProductOptionForPriceProvider> {
        return productOptionTokens
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .asSequence()
            .flatMap { ProductOptionQueries.findByTokens(session, it).asSequence() }
            .map { it.toProductOptionForPriceProvider(wireAdapter) }
            .associateBy { it.token }
    }

    data class PrepackUpdateData(
        val prepackItems: List<CartProductCollectionItem>,
        val newPrepackItems: List<CartProductCollectionItem>,
        val newPricesByProductOptionTokens: Map<Token<TokenType.PRODUCT_OPTION>, CartItemPrices>,
        val prepackStructure: String,
    )
}

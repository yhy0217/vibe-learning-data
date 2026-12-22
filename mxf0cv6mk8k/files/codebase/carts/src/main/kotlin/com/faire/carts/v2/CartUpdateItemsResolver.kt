package com.faire.carts.v2

import com.faire.api.ApiException
import com.faire.carts.UpdateCartClientLoggingData
import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.client.CartItemUpdateIdentity
import com.faire.carts.client.TokenOnlyCartItemUpdate
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartItemTokens
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbItemCustomizationTable
import com.faire.carts.producers.CartUpdateRequestedPrepacks
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2.BrandCartForUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class CartUpdateItemsResolver @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val cartProductLoader: CartProductLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun resolve(
        session: ReadSession,
        dbCart: DbCart,
        requestItems: List<CartItemForUpdate>,
        requestedPrepacks: CartUpdateRequestedPrepacks,
    ): List<UpdateRequestCartItem> {
        val populatedCartItemsForUpdate = populateCartItemsForUpdate(
            session = session,
            cartToken = dbCart.token,
            cartItemsForUpdate = requestItems,
        )
        val destructedCartItemsForUpdate = destructCollectionToCartItemsForUpdate(
            session = session,
            dbCart = dbCart,
            cartItemsForUpdate = populatedCartItemsForUpdate,
            requestedPrepacks = requestedPrepacks,
        )
        return toUpdateRequestCartItem(destructedCartItemsForUpdate)
    }

    private fun populateCartItemsForUpdate(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemsForUpdate: List<CartItemForUpdate>,
    ): List<CartItemForUpdate> {
        val (cartItemsToResolve, otherCartItems) = cartItemsForUpdate.partition {
            TokenOnlyCartItemUpdate.needsStoredLine(it.token, it.updateIdentity(), it.customizations.isNotEmpty())
        }
        if (cartItemsToResolve.isEmpty()) {
            return cartItemsForUpdate
        }

        val storedCartItems = CartItemQueries.findCartItemIdentitiesInCart(
            session = session,
            cartToken = cartToken,
            cartItemTokens = cartItemsToResolve.map { it.token!!.toToken<CART_ITEM>() },
        )

        // Retrieving customizations as well, since the request may or may not have them.
        val cartItemsCustomizations = storedCartItems.keys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbItemCustomizationTable) { itemCustomizations ->
                    addIn(itemCustomizations.cartItemToken, chunk)
                }.list()
            }
            .groupBy { it.cartItemToken }

        val resolvedCartItems = cartItemsToResolve.map { cartItemForUpdate ->
            val requestedIdentity = cartItemForUpdate.updateIdentity()
            val identityOmitted = TokenOnlyCartItemUpdate.isIdentityOmitted(requestedIdentity)
            val storedCartItem = storedCartItems[cartItemForUpdate.token!!.toToken()]
                ?: if (identityOmitted) {
                    throw ApiException.notFound(cartItemForUpdate.token)
                } else {
                    return@map cartItemForUpdate
                }

            if (!identityOmitted && !TokenOnlyCartItemUpdate.isSameLine(requestedIdentity, storedCartItem.updateIdentity())) {
                return@map cartItemForUpdate
            }

            val customizations = cartItemsCustomizations[storedCartItem.token]
            cartItemForUpdate.copy(
                productToken = storedCartItem.productToken.id,
                productOptionToken = storedCartItem.productOptionToken.id,
                productCollectionToken = storedCartItem.productCollectionToken?.id,
                brandToken = storedCartItem.brandToken.id,
                customizations = customizations?.map { wireAdapter.toWire(it) } ?: listOf(),
            )
        }

        return resolvedCartItems + otherCartItems
    }

    private fun destructCollectionToCartItemsForUpdate(
        session: ReadSession,
        dbCart: DbCart,
        cartItemsForUpdate: List<CartItemForUpdate>,
        requestedPrepacks: CartUpdateRequestedPrepacks,
    ): List<CartItemForUpdate> {
        // regularCartItems can have items with null productOptionToken - will be detected in fromCartItemsForUpdate
        val (collectionCartItems, regularCartItems) = cartItemsForUpdate.partition {
            it.productOptionToken != null && it.productOptionToken!!.isFakeProductOptionToken()
        }

        val collectionByToken = requestedPrepacks.prepackByToken

        val collectionProductOptionTokens = collectionCartItems.flatMap { cartItemForUpdate ->
            val collection = collectionByToken[cartItemForUpdate.productOptionToken!!.toToken()]
            collection?.allItems?.map { it.productOptionToken!! } ?: listOf()
        }

        val dbCartItemProductOptionTokens by lazy {
            CartQueries.getCartItemProductOptionTokensByProductOptions(
                session,
                dbCart,
                collectionProductOptionTokens.toSet(),
            )
        }

        val destructedCollectionCartItems = collectionCartItems.flatMap { cartItemForUpdate ->
            val collection = collectionByToken[cartItemForUpdate.productOptionToken!!.toToken()]
                ?: throw ApiException.badRequest(
                    """
                  Collection Cart item with productOptionToken ${cartItemForUpdate.productOptionToken}
                  doesn't have an associated collection
                    """.trimIndent(),
                )

            val quantity = cartItemForUpdate.quantity
            if (!collection.isActive && quantity != null && quantity > 0) {
                throw ApiException.badRequest("Collection ${collection.token} is inactive")
            }

            val activeItems = collection.activeItems.mapToSet { it.token }
            val filteredCollectionItems = collection.allItems
                .filter { item ->
                    activeItems.contains(item.token) || dbCartItemProductOptionTokens.contains(item.productOptionToken!!)
                }
            val productsByProductOption = cartProductLoader.loadCartProductOptionsForUpdate(
                filteredCollectionItems.map { it.productOptionToken!! },
                localeKeyProvider.get(),
            )
            filteredCollectionItems
                .map { item ->
                    val cartItemQuantity = cartItemForUpdate.quantity
                    CartItemForUpdate(
                        productToken = productsByProductOption.getValue(item.productOptionToken!!).productToken.id,
                        productOptionToken = item.productOptionToken.id,
                        productCollectionToken = collection.token.id,
                        brandToken = collection.brandToken?.id,
                        quantity = if (cartItemQuantity == null) {
                            null
                        } else if (activeItems.contains(item.token)) {
                            cartItemQuantity * item.quantity
                        } else {
                            0L
                        },
                        savedForLater = cartItemForUpdate.savedForLater,
                        includesTester = false,
                        dataFetchId = cartItemForUpdate.dataFetchId,
                        dataFetchCandidateId = cartItemForUpdate.dataFetchCandidateId,
                        surfaceViewId = cartItemForUpdate.surfaceViewId,
                        surface = cartItemForUpdate.surface,
                        surfaceVariant = cartItemForUpdate.surfaceVariant,
                        productContainerDefinition = cartItemForUpdate.productContainerDefinition,
                    )
                }
        }

        return regularCartItems + destructedCollectionCartItems
    }

    private fun toUpdateRequestCartItem(
        cartItems: List<CartItemForUpdate>,
    ): List<UpdateRequestCartItem> {
        return cartItems.map { cartItem ->
            val productOptionToken = cartItem.productOptionToken?.takeUnless { it.isBlank() }?.toToken<PRODUCT_OPTION>()
                ?: throw ApiException.badRequest("Must supply a product option token")
            val quantity = cartItem.quantity
                ?: throw ApiException.badRequest("Must supply a quantity")
            UpdateRequestCartItem(
                token = cartItem.token?.toToken(),
                productToken = cartItem.productToken?.toToken(),
                productOptionToken = productOptionToken,
                productCollectionToken = cartItem.productCollectionToken?.toToken(),
                brandToken = cartItem.brandToken?.toToken(),
                quantity = quantity,
                customizations = cartItem.customizations,
                includesTester = cartItem.includesTester,
                savedForLater = cartItem.savedForLater,
                loggingData = UpdateCartClientLoggingData(
                    surface = cartItem.surface,
                    surfaceVariant = cartItem.surfaceVariant,
                    productContainerDefinition = cartItem.productContainerDefinition,
                    surfaceViewId = cartItem.surfaceViewId,
                    dataFetchIds = cartItem.dataFetchId,
                    dataFetchCandidateId = cartItem.dataFetchCandidateId,
                ),
            )
        }
    }
}

private fun CartItemForUpdate.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken,
        productOptionToken = productOptionToken,
        productCollectionToken = productCollectionToken,
        brandToken = brandToken,
    )
}

private fun CartItemTokens.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        productCollectionToken = productCollectionToken?.id,
        brandToken = brandToken.id,
    )
}

internal fun List<BrandCartForUpdate>.toUpdateRequestBrandCarts(): List<UpdateRequestBrandCart> {
    return map { brandCart ->
        UpdateRequestBrandCart(
            brandToken = brandCart.brandToken?.toToken(),
            savedForLater = brandCart.savedForLater,
            requestedShipDate = brandCart.requestedShipDate,
        )
    }
}

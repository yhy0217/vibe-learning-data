package com.faire.carts

import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.issues.auto_resolution.MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.persistence.TaxDetailQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.protos.brandToken
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithItems
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartsService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val checkoutBrandCartSortPolicy: CheckoutBrandCartSortPolicy,
    private val availabilityResolver: CartItemAvailabilityResolver,
) {
    fun getBrandCartsWithFollowerReadsForTaxDetails(
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
        state: BrandCart.State?,
        isFaireSourceEligibleRetailer: Boolean?,
        includeAutoRemovedBrandCarts: Boolean?,
    ): List<BrandCartWithItems> {
        val sortBrandCartsBy = checkoutBrandCartSortPolicy.sortKeys()
        // First pass: load brand carts and cart items, resolve the retailer, and build the
        // availability graph's input list. We close the transaction before invoking the graph
        // so its own read transactions don't pile up on top of an open outer connection.
        //
        // retailerToken is nullable: cart may not exist (stale token) or may have an unset
        // retailer_token (guest carts). Live OOS filtering is skipped only when the retailer is
        // unknown; otherwise the resolver runs and the per-arm gate is applied inside the
        // producer where exposure is recorded (`UnavailableCartItemsDetectorProducer`).
        val (brandCartsWithoutItems, allCartItems, retailerToken) = transactor.callPrimaryReadOnly { session ->
            val brandCartsWithoutItems = CartQueries.getWiredBrandCarts(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
                state = state,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer ?: false,
                includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts ?: false,
                sortBrandCartsBy = sortBrandCartsBy,
            )
            val brandCartBrandTokens = brandCartsWithoutItems.map { it.brandCart!!.brandToken!!.toToken<BRAND>() }
            val allCartItems = CartItemQueries.getCartItemsDataForProto(
                session = session,
                cartToken = cartToken,
                brandTokens = brandCartBrandTokens,
            )
            val retailerToken = CartQueries.getRetailerTokenFromCartOrNull(session, cartToken)
            Triple(brandCartsWithoutItems, allCartItems, retailerToken)
        }

        val cartItems = retailerToken?.let { cartRetailerToken ->
            availabilityResolver.resolveForLoadedItems(
                cartToken = cartToken,
                retailerToken = cartRetailerToken,
                filterInputs = allCartItems,
            ).apply(allCartItems)
        } ?: allCartItems
        val cartItemTokens = cartItems.mapToSet { it.cartItemToken }

        // Second pass: load item customizations for the surviving items.
        val customizationsByCartItemToken = transactor.callPrimaryReadOnly { session ->
            cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).map { chunk ->
                ItemCustomizationQueries.findWiredByCartItemTokens(session, chunk)
            }.asSequence().flatMap { it.entries }.associate { it.key to it.value }
        }

        val (taxDetailsByCartItemToken, retailerCurrency) = transactor.callFollowerReadOnly { session ->
            val taxDetails = TaxDetailQueries.findWiredByCartItemTokens(session, cartToken, cartItemTokens)
            val retailerCurrency = CartQueries.getRetailerCurrency(session, cartToken)
            Pair(taxDetails, retailerCurrency)
        }

        val cartItemsByBrandToken = cartItems
            .map { cartItem ->
                cartItem.toCartItemWithoutProductFields(
                    customizations = customizationsByCartItemToken[cartItem.cartItemToken] ?: listOf(),
                    taxDetails = taxDetailsByCartItemToken[cartItem.cartItemToken] ?: listOf(),
                    retailerCurrency = retailerCurrency,
                )
            }
            .groupBy { it.brandToken }

        return brandCartsWithoutItems.map { brandCartWithoutItems ->
            BrandCartWithItems(
                brandCart = brandCartWithoutItems.brandCart,
                items = cartItemsByBrandToken.getOrElse(brandCartWithoutItems.brandCart!!.brandToken!!.toToken()) { listOf() },
            )
        }
    }

    fun removeBrandsFromCart(cartToken: Token<CART>, brandTokens: Set<Token<BRAND>>) {
        transactor.callPrimary { session ->
            val dbBrandCarts = brandTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.cartToken, cartToken)
                    addIn(brandCarts.brandToken, chunk)
                    addIsNull(brandCarts.checkedOutAt)
                }.list()
            }
            val brandTokensWithItemsInCart = dbBrandCarts.map { it.brandToken }

            val dbCartItems = brandTokensWithItemsInCart.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                CartItemQueries.getCartItemsForBrands(
                    session = session,
                    cartToken = cartToken,
                    brandTokens = chunk.toSet(),
                    onlyPositiveQuantityItems = true,
                )
            }

            for (dbCartItem in dbCartItems) {
                dbCartItem.updateQuantity(0L)
                session.update(dbCartItem)
            }

            for (dbBrandCart in dbBrandCarts) {
                dbBrandCart.updateState(savedForLater = false)
                dbBrandCart.lastUpdatedByRetailerAt = clock.currentDateTime()
                session.update(dbBrandCart)
            }

            jobPublisher.publishInBatch(dbBrandCarts.map { MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob(it.token) })
        }
    }
}

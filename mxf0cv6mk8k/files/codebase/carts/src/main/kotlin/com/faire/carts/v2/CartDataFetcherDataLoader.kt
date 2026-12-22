package com.faire.carts.v2

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.producers.CartBrandsProducer
import com.faire.carts.producers.CartItemIssuesProducer
import com.faire.carts.producers.CartItemsWithoutProductFieldsProducer
import com.faire.carts.producers.CartProductOptionsProducer
import com.faire.carts.producers.CartProductsProducer
import com.faire.carts.producers.CartStatsProducer
import com.faire.carts.producers.PaginatedBrandCartsProducer
import com.faire.carts.producers.RequestedShipDatesProducer
import com.faire.carts.v2.item_inventory.CartItemForInventoryDataProjection
import com.faire.carts.v2.item_inventory.CartItemForInventoryWithCustomizations
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.CartV2.CartStats
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService

@Singleton
internal class CartDataFetcherDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    @ForCartsDataLoaders private val executorService: ExecutorService,
    private val paginatedBrandCartsProducer: PaginatedBrandCartsProducer,
    private val cartStatsProducer: CartStatsProducer,
    private val cartItemsWithoutProductFieldsProducer: CartItemsWithoutProductFieldsProducer,
    private val cartBrandsProducer: CartBrandsProducer,
    private val cartProductsProducer: CartProductsProducer,
    private val cartProductOptionsProducer: CartProductOptionsProducer,
    private val cartItemIssuesProducer: CartItemIssuesProducer,
    private val requestedShipDatesProducer: RequestedShipDatesProducer,
    private val localeKeyProducer: LocaleKeyProducer,
) {
    fun getCartData(
        filterArguments: FilterArguments,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): CartData {
        lateinit var cartItemsWithoutProductFields: List<CartItemWithoutProductFields>
        lateinit var requestedShipDates: Map<String, Long>
        lateinit var paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData
        var cartStats: CartStats? = null
        lateinit var cartItemIssues: Map<String, Set<CartItemIssue>>

        // opening a transaction here so the producers below can use the same session
        transactor.callPrimaryReadOnly {
            paginatedBrandCartsData = paginatedBrandCartsProducer.produces(
                validatedGetCartRequest = validatedGetCartRequest,
                filterArguments = filterArguments,
            )
            requestedShipDates = requestedShipDatesProducer.produces(paginatedBrandCartsData)
            cartStats = cartStatsProducer.produces(validatedGetCartRequest, filterArguments)

            cartItemsWithoutProductFields = cartItemsWithoutProductFieldsProducer.produces(
                paginatedBrandCartsData = paginatedBrandCartsData,
                validatedGetCartRequest = validatedGetCartRequest,
            )

            cartItemIssues = cartItemIssuesProducer.produces(
                validatedGetCartRequest = validatedGetCartRequest,
                cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            )
        }

        val localeKey = localeKeyProducer.produces()
        val brands = executorService.submit(
            Callable {
                cartBrandsProducer.produces(paginatedBrandCartsData)
            },
        )
        val products = executorService.submit(
            Callable {
                cartProductsProducer.produces(localeKey, cartItemsWithoutProductFields)
            },
        )
        val productOptions = executorService.submit(
            Callable {
                cartProductOptionsProducer.produces(localeKey, cartItemsWithoutProductFields)
            },
        )

        return CartData(
            requestedShipDates = requestedShipDates,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            paginatedBrandCartsData = paginatedBrandCartsData,
            brands = brands.get(),
            products = products.get(),
            productOptions = productOptions.get(),
            cartItemIssues = cartItemIssues,
            cartStats = cartStats,
        )
    }

    fun getBrandsInCart(cartToken: Token<CART>): List<BrandTokenAndName> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                val brands = join(cartItems.brand)
                addEq(cartItems.cartToken, cartToken)
                addEq(cartItems.hasPositiveQuantity, true)
                addEq(cartItems.savedForLater, false)
                project(
                    BrandTokenAndNameProjection.create(
                        brandToken = YawnProjections.groupBy(cartItems.brandToken),
                        name = YawnProjections.max(brands.name),
                    ),
                )
            }.list()
        }
    }

    fun getCartItemsForInventoryOptimized(
        cartToken: Token<CART>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<CartItemForInventoryWithCustomizations> {
        return transactor.callPrimaryReadOnly { session ->
            val cartItemProjections = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                addEq(cartItems.hasPositiveQuantity, true)
                if (brandTokens.isNotEmpty()) {
                    addIn(cartItems.brandToken, brandTokens)
                }
                project(
                    CartItemForInventoryDataProjection.create(
                        token = cartItems.token,
                        brandToken = cartItems.brandToken,
                        productToken = cartItems.productToken,
                        productOptionToken = cartItems.productOptionToken,
                        productCollectionToken = cartItems.productCollectionToken,
                        quantity = cartItems.quantity,
                        includesTester = cartItems.includesTester,
                    ),
                )
            }.list()

            val cartItemTokens = cartItemProjections.mapToSet { it.token }
            val customizationsByCartItemToken = cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).map { chunk ->
                ItemCustomizationQueries.findWiredByCartItemTokens(session, chunk)
            }.asSequence().flatMap { it.entries }.associate { it.key to it.value }

            cartItemProjections.map { projection ->
                projection.toCartItemForInventoryWithCustomizations(
                    customizations = customizationsByCartItemToken[projection.token] ?: listOf(),
                )
            }
        }
    }

    fun isCartEmpty(cartToken: Token<CART>, excludeItemSavedForLater: Boolean = false): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                if (excludeItemSavedForLater) {
                    addEq(cartItems.hasPositiveQuantity, true)
                    addEq(cartItems.savedForLater, false)
                }
            }.exists() == false
        }
    }

    fun getActiveBrandCartsCount(cartToken: Token<CART>): Long {
        return transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.getActiveBrandCartsCount(session, cartToken)
        }
    }

    fun getActiveCartItemsCount(cartToken: Token<CART>): Long {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.getActiveCartItemsCount(session, cartToken)
        }
    }
}

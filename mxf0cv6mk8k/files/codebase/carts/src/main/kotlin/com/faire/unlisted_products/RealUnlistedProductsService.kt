package com.faire.unlisted_products

import com.faire.address.toGeoConstraint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.serverError
import com.faire.api.ExternalException
import com.faire.api.requireRequest
import com.faire.carts.persistence.BrandOrderQueries
import com.faire.carts.proto.AssociateUnlistedProductsRequest.BrandOrderTokenCartTokenPair
import com.faire.carts.proto.UnlistedProduct
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.UNLISTED_PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.GeoCurrencyMapConstants.PRICE_GEO_CURRENCY_MAP
import com.faire.core.money.times
import com.faire.orders.InternalCustomProductBrandOrderClient
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.CustomMerchandisingTypeProductBuilder
import com.faire.product.CustomProductCreateData
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedBy.BRAND
import com.faire.proto.data.Product.CreatedWith.UNLISTED_PRODUCTS
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.retailers.internal_service.InternalAddOrderItemsToBrandOrderRequest.InternalNewOrderItem
import com.faire.unlisted_products.UnlistedProductsService.Companion.DEFAULT_RETAILER_PRICE_MULTIPLIER
import com.faire.unlisted_products.UnlistedProductsService.Companion.MAX_BRAND_ORDER_TOKEN_FOR_COUNT
import com.faire.unlisted_products.persistence.DbUnlistedProduct
import com.faire.unlisted_products.persistence.UnlistedProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class RealUnlistedProductsService @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val unlistedProductFactory: DbUnlistedProduct.Factory,
    private val customMerchandisingTypeProductBuilder: CustomMerchandisingTypeProductBuilder,
    private val internalCustomProductBrandOrderClient: InternalCustomProductBrandOrderClient,
) : UnlistedProductsService {

    /**
     * Creates or updates all existing unlisted products associated with a cart_token and brand_token with the given
     * For each provided unlisted product:
     * if it is not in db             -> insert
     * if it is already in db         -> update
     * other existing ones in db      -> delete
     *
     * @return the list of unlisted products that were created or updated
     */
    override fun createOrUpdateUnlistedProducts(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct> {
        transactor.callPrimary { session ->
            val existingUnlistedProducts = UnlistedProductQueries
                .findByBrandTokenOrCartTokenAndState(
                    session = session,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    states = listOf(UnlistedProduct.State.CREATED),
                )

            val existingUnlistedProductsTokens = existingUnlistedProducts
                .mapToSet { it.token.id }

            val unlistedProductsGroupedByToken = unlistedProducts
                .groupBy { it.token }
                .mapValues { it.value.first() }

            val unlistedProductsTokens = unlistedProductsGroupedByToken.keys

            // Only create those unlisted products that don't have a token
            createUnlistedProducts(
                session = session,
                unlistedProducts = unlistedProducts.filter { it.token == null },
            )

            // Update existing unlisted products
            val tokensToUpdate = existingUnlistedProductsTokens.intersect(unlistedProductsTokens)
            updateUnlistedProducts(
                session = session,
                existingUnlistedProducts = existingUnlistedProducts.filter { it.token.id in tokensToUpdate },
                unlistedProductsGroupedByToken = unlistedProductsGroupedByToken,
            )

            // Delete existing unlisted products
            val tokensToDelete = existingUnlistedProductsTokens.subtract(unlistedProductsTokens)
            deleteUnlistedProducts(
                session = session,
                existingUnlistedProducts = existingUnlistedProducts.filter { it.token.id in tokensToDelete },
            )
        }

        return transactor.callPrimaryReadOnly { session ->
            UnlistedProductQueries.findByBrandTokenOrCartTokenAndState(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
                states = listOf(UnlistedProduct.State.CREATED),
            )
                .sortedBy { it.createdAt }
        }.map { wireAdapter.toWire(it) }
    }

    /**
     * Retrieves created unlisted products associated with the given cart_token and when a brand_token is provided, it
     * retrieves the unlisted products that are in the ORDERED state if the retailer is requesting the unlisted products
     * or the non-deleted unlisted products if the brand is requesting the unlisted products.
     *
     * @return the list of unlisted products that were found
     */
    override fun getUnlistedProducts(
        cartToken: Token<CART>?,
        brandOrderToken: Token<BRAND_ORDER>?,
        retailerToken: Token<RETAILER>?,
    ): Map<Token<BRAND>, List<UnlistedProduct>> {
        return transactor.callPrimaryReadOnly { session ->
            if (cartToken != null) {
                return@callPrimaryReadOnly UnlistedProductQueries.findByBrandTokenOrCartTokenAndState(
                    session = session,
                    cartToken = cartToken,
                    states = listOf(UnlistedProduct.State.CREATED),
                )
            }

            getUnlistedProductByBrandOrderToken(
                session = session,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
            )
        }
            .groupBy { it.brandToken }
            .mapValues { it.value.map { unlistedProduct -> wireAdapter.toWire(unlistedProduct) } }
    }

    override fun acceptUnlistedProducts(
        brandToken: Token<BRAND>,
        brandOrderToken: Token<BRAND_ORDER>,
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct> {
        val unlistedProductToProduct = unlistedProducts.associateWith { unlistedProduct -> createProduct(unlistedProduct) }

        val unlistedProductTokenToProductToken = unlistedProductToProduct
            .mapKeys { it.key.token!!.toToken<UNLISTED_PRODUCT>() }
            .mapValues { it.value.token!!.toToken<PRODUCT>() }

        val productOptionTokenToUnlistedProduct = unlistedProductToProduct
            .map { (unlistedProduct, product) ->
                product.options.single().token!!.toToken<PRODUCT_OPTION>() to unlistedProduct
            }
            .toMap()

        addOrderItemsToBrandOrder(
            brandToken = brandToken,
            brandOrderToken = brandOrderToken,
            productOptionTokenToUnlistedProduct = productOptionTokenToUnlistedProduct,
        )

        return transactor.callPrimary { session ->
            val dbUnlistedProducts = UnlistedProductQueries.findByTokens(
                session = session,
                tokens = unlistedProducts.map { it.token!!.toToken() },
            )

            dbUnlistedProducts.map { dbUnlistedProduct ->
                dbUnlistedProduct.accept(unlistedProductTokenToProductToken.getValue(dbUnlistedProduct.token))
                session.update(dbUnlistedProduct)
                wireAdapter.toWire(dbUnlistedProduct)
            }
        }
    }

    /**
     * Rejects all unlisted products in the ORDERED state.
     */
    override fun rejectUnlistedProducts(
        unlistedProducts: List<UnlistedProduct>,
    ): List<UnlistedProduct> {
        return transactor.callPrimary { session ->
            val dbUnlistedProducts = UnlistedProductQueries.findByTokens(
                session = session,
                tokens = unlistedProducts.map { it.token!!.toToken() },
            )

            dbUnlistedProducts.map { dbPendingRejectionUnlistedProduct ->
                dbPendingRejectionUnlistedProduct.reject()
                session.update(dbPendingRejectionUnlistedProduct)
                wireAdapter.toWire(dbPendingRejectionUnlistedProduct)
            }
        }
    }

    /**
     * Rejects all unlisted products in the ORDERED state for the given brand order.
     *
     * This should be used after the brand adds the products to the order and leaves the unlisted products in the order
     * after accepting the order.
     *
     * @return the list of unlisted products that were rejected
     */
    override fun rejectUnlistedProductsByOrderToken(
        session: WriteSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<UnlistedProduct> {
        val dbPendingRejectionUnlistedProducts = UnlistedProductQueries.findByBrandOrderTokenAndState(
            session = session,
            brandOrderToken = brandOrderToken,
            state = UnlistedProduct.State.ORDERED,
        )

        return dbPendingRejectionUnlistedProducts.map { dbPendingRejectionUnlistedProduct ->
            dbPendingRejectionUnlistedProduct.reject()
            session.update(dbPendingRejectionUnlistedProduct)
            wireAdapter.toWire(dbPendingRejectionUnlistedProduct)
        }
    }

    /**
     * Associates the unlisted products in the CREATED state with the given brand order.
     *
     * This should be used after the retailer places an order with unlisted products and the brand accepts the unlisted
     *
     * @return the list of unlisted products that were associated
     */
    override fun associateUnlistedProducts(
        session: WriteSession,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<UnlistedProduct> {
        val dbUnlistedProducts = UnlistedProductQueries.findByBrandTokenAndState(
            session = session,
            brandToken = brandToken,
            retailerToken = retailerToken,
            state = UnlistedProduct.State.CREATED,
        )

        return dbUnlistedProducts.map { dbUnlistedProduct ->
            dbUnlistedProduct.order(brandOrderToken)
            session.update(dbUnlistedProduct)
            wireAdapter.toWire(dbUnlistedProduct)
        }
    }

    /**
     * Associates the unlisted products in the CREATED and ORDERED states with the given brand orders.
     *
     * This is used by the RPC endpoint to associate unlisted products with brand orders explicitly.
     * That's the reason it also associates the unlisted products in the ORDERED state.
     */
    override fun associateUnlistedProducts(
        associations: List<BrandOrderTokenCartTokenPair>,
    ) {
        transactor.callPrimary { session ->
            for (association in associations) {
                val dbUnlistedProducts = UnlistedProductQueries.findByBrandTokenOrCartTokenAndState(
                    session = session,
                    brandToken = association.brandToken!!.toToken(),
                    cartToken = association.cartToken!!.toToken(),
                    states = listOf(UnlistedProduct.State.CREATED, UnlistedProduct.State.ORDERED),
                )

                for (dbUnlistedProduct in dbUnlistedProducts) {
                    dbUnlistedProduct.associate(association.brandOrderToken!!.toToken())
                    session.update(dbUnlistedProduct)
                }
            }
        }
    }

    override fun getUnlistedProductCount(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        states: List<UnlistedProduct.State>,
    ): Map<Token<BRAND_ORDER>, Long> {
        requireRequest(brandOrderTokens.size <= MAX_BRAND_ORDER_TOKEN_FOR_COUNT) {
            "brandOrderTokens must be less than or equal to $MAX_BRAND_ORDER_TOKEN_FOR_COUNT"
        }

        return transactor.callPrimaryReadOnly { session ->
            UnlistedProductQueries.countByBrandTokenCartTokenAndState(
                session = session,
                brandOrderTokens = brandOrderTokens,
                states = states,
            )
                .filter { it.brandOrderToken != null }
                .associate { it.brandOrderToken!! to it.count }
        }
    }

    private fun createUnlistedProducts(
        session: WriteSession,
        unlistedProducts: List<UnlistedProduct>,
    ) {
        for (unlistedProduct in unlistedProducts) {
            unlistedProductFactory.create(
                session = session,
                cartToken = unlistedProduct.cartToken!!.toToken(),
                brandToken = unlistedProduct.brandToken!!.toToken(),
                retailerToken = unlistedProduct.retailerToken!!.toToken(),
                name = unlistedProduct.name!!,
                quantity = unlistedProduct.quantity!!,
                wholesalePrice = unlistedProduct.wholesalePrice,
                url = unlistedProduct.url!!,
            )
        }
    }

    private fun updateUnlistedProducts(
        session: WriteSession,
        existingUnlistedProducts: List<DbUnlistedProduct>,
        unlistedProductsGroupedByToken: Map<String?, UnlistedProduct>,
    ) {
        for (existing in existingUnlistedProducts) {
            val updatedUnlistedProduct = unlistedProductsGroupedByToken.getValue(existing.token.id)
            existing.update(
                name = updatedUnlistedProduct.name!!,
                quantity = updatedUnlistedProduct.quantity!!,
                url = updatedUnlistedProduct.url!!,
                wholesalePrice = updatedUnlistedProduct.wholesalePrice,
            )
            session.update(existing)
        }
    }

    private fun deleteUnlistedProducts(
        session: WriteSession,
        existingUnlistedProducts: List<DbUnlistedProduct>,
    ) {
        for (existing in existingUnlistedProducts) {
            existing.delete()
            session.update(existing)
        }
    }

    private fun getUnlistedProductByBrandOrderToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>?,
        brandOrderToken: Token<BRAND_ORDER>?,
    ): Set<DbUnlistedProduct> {
        return UnlistedProductQueries.findByBrandOrderToken(
            session = session,
            brandOrderToken = brandOrderToken!!,
            states = listOf(UnlistedProduct.State.ORDERED).takeIf { retailerToken != null } ?: listOf(),
        )
    }

    private fun createProduct(unlistedProduct: UnlistedProduct): Product {
        val productCreationSource = ProductCreationSource(
            createdBy = BRAND,
            createdWith = UNLISTED_PRODUCTS,
            createdByUserToken = null,
        )

        val isBrandOrderPreorder = transactor.callPrimaryReadOnly { session ->
            val brandOrder = BrandOrderQueries.findByToken(session, unlistedProduct.brandOrderToken!!.toToken())

            // There is a small chance that the brand order replication might not have occurred yet, but this method
            // is typically called well after the brand order is created, so the likelihood is minimal.
            // If the brand order is not found, we assume it is not a preorder, which is the most common scenario.
            // If the brand order is not found and it is actually a preorder, a non-preorder product will be created,
            // but adding it to the brand order will fail, requiring the user to retry.
            brandOrder?.isPreorder ?: false
        }

        val brandProductUpdate = customMerchandisingTypeProductBuilder.build(
            createData = CustomProductCreateData(
                name = unlistedProduct.name!!,
                brandToken = unlistedProduct.brandToken!!,
                price = ProductOption.Price(
                    wholesalePrice = unlistedProduct.wholesalePrice,
                    retailPrice = unlistedProduct.wholesalePrice?.times(DEFAULT_RETAILER_PRICE_MULTIPLIER),
                    geoConstraint = getPriceGeoConstraintFromCurrency(unlistedProduct.wholesalePrice?.currency),
                ),
                sku = null,
                image = null,
                preorder = isBrandOrderPreorder,
            ),
        )

        return callInternalService("createCustomProduct") {
            internalCustomProductBrandOrderClient.createCustomProduct(
                product = brandProductUpdate,
                source = productCreationSource,
            ).product!!
        }
    }

    private fun getPriceGeoConstraintFromCurrency(currency: String?): GeoConstraint {
        val currencyUnit = CurrencyUnit.of(currency)
        return PRICE_GEO_CURRENCY_MAP
            .toList()
            .first { (_, currency) -> currency == currencyUnit }
            .first
            .toGeoConstraint()
    }

    private fun addOrderItemsToBrandOrder(
        brandToken: Token<BRAND>,
        brandOrderToken: Token<BRAND_ORDER>,
        productOptionTokenToUnlistedProduct: Map<Token<PRODUCT_OPTION>, UnlistedProduct>,
    ): List<Token<ORDER_ITEM>> {
        // Create new order items for the product options created and add them to the brand order
        return callInternalService("addOrderItemsToBrandOrder") {
            internalCustomProductBrandOrderClient.addOrderItemsToBrandOrder(
                brandToken = brandToken,
                brandOrderToken = brandOrderToken,
                newOrderItems = productOptionTokenToUnlistedProduct.map { (productOptionToken, unlistedProduct) ->
                    InternalNewOrderItem(
                        brandToken = brandToken.id,
                        brandOrderToken = brandOrderToken.id,
                        productOptionToken = productOptionToken.id,
                        quantity = unlistedProduct.quantity,
                    )
                },
            ).orderItemTokens.map { it.toToken() }
        }
    }

    private fun <T> callInternalService(method: String, block: () -> T): T {
        try {
            return block()
        } catch (e: ExternalException) {
            val message = "Failed to $method for unlisted products: ${e.message}"
            if (e.statusCode == 400) {
                throw badRequest(message)
            } else {
                throw serverError(message)
            }
        }
    }
}

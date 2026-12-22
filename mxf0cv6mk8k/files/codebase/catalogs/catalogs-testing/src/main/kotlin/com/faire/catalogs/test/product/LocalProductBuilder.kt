package com.faire.catalogs.test.product

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.session.RequestInformation
import com.faire.core.session.seedMap
import com.faire.localization.CurrentUserEntity
import com.faire.persistence.Transactor
import com.faire.product.CustomMerchandisingTypeProductBuilder
import com.faire.product.ProductBuilder
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.augmentProductOptionsWithAvailableUnits
import com.faire.proto.data.Product
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.Product.NonResellableReason
import com.google.inject.Key
import jakarta.inject.Inject
import java.util.Optional

private val baseSeedMap: Map<Key<*>, Any?> = mapOf(
    seedMapEntry(Optional.empty<RequestInformation>()),
    seedMapEntry(Optional.of(CurrentUserEntity.NoEntity)),
)

/**
 * [ProductBuilder] is a convenience tool for generating well-formed products with predetermined
 * properties for tests which do not care about most of the details of those products.
 *
 * **IT SHOULD NOT BE USED TO TEST CREATING PRODUCTS**
 * **ALWAYS ASSERT THE STARTING STATE WHEN TESTING EDITING PRODUCTS**
 *
 * The helper functions it provides to auto-filling values make any test asserting things about a Product
 * potentially incorrect. If you want to test Products, construct the entire product manually.
 *
 * Extra Note: This class needs to be injected via a [com.google.inject.Provider].
 */
@TagProductArea(ProductArea.PRODUCTS_API)
class LocalProductBuilder @Inject internal constructor(
    private val customMerchandisingTypeProductBuilder: CustomMerchandisingTypeProductBuilder,
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
    private val productFetcher: CatalogProductFetcher,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val actionScoper: ActionScoper,
    private val fulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory,
) : ProductBuilder() {
    private var dirtyInstance = false

    // Set's both wholesale and retail price based on the provided wholesale price.
    // The retail price is double the wholesale price for easy math.
    // Note: This replaces any prices set previously by another function
    @Deprecated("This sets the prices on any options which otherwise lack pricing. Setting prices directly is safer")
    fun setPriceByWholesale(
        wholesalePriceCents: Long?,
    ): ProductBuilder {
        this.wholesalePriceCents = wholesalePriceCents
        return setPricesByWholesale(
            wholesalePriceCents,
        )
    }

    // Note: This replaces any prices set previously by another function
    @Deprecated("This sets the prices on any options which otherwise lack pricing. Setting prices directly is safer")
    fun setRetailPriceCents(retailPriceCents: Long?): ProductBuilder {
        this.retailPriceCents = retailPriceCents
        return setProductAndOptionPrice(
            wholesalePriceUsdCents = wholesalePriceCents ?: DEFAULT_WHOLESALE_PRICE,
            retailPriceUsdCents = retailPriceCents ?: DEFAULT_RETAIL_PRICE,
        )
    }

    override fun setNonReturnableReason(nonReturnableReason: Product.NonReturnableReason?): ProductBuilder {
        error("Let the ProductManager calculate the nonReturnableReason")
    }

    override fun setNonResellableReason(nonResellableReason: NonResellableReason?): ProductBuilder {
        error("Let the ProductManager calculate the nonResellableReason")
    }

    override fun build(brandToken: Token<BRAND>): Product {
        check(!dirtyInstance) { "This class needs to be injected via a provider!" }

        dirtyInstance = true

        if (this.preorderable) {
            maybeEditOptionsPreorderable()
        }

        val product = setupAndValidateDraftProduct(brandToken)

        // Catalogs needs an owner token to resolve images in createProduct
        val ownerToken = transactor.callPrimaryReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).ownerUserToken
        }

        // Open a request scope seeded with the localeKey so the LocaleKey providers are initialized inside the block.
        return actionScoper.with(baseSeedMap + localeKey.seedMap()) {
            val source = creationSource.copy(createdByUserToken = ownerToken)

            val brandProductUpdate = if (merchandisingType == CUSTOM) {
                customMerchandisingTypeProductBuilder.build(product.toBrandProductUpdate())
            } else {
                product.toBrandProductUpdate()
            }

            val createdProduct = catalogsCRUDApiHelper.createProduct(
                CreateProductRequest(
                    product = brandProductUpdate,
                    source = source.toProto(),
                ),
            ).product
            checkNotNull(createdProduct) { "Product creation failed" }

            // Doing this final toWire ensures the created product ends up in the wire-cache, which some
            // tests expect, and is consistent with what would happen when creating a product through the API.
            val resultProduct = transactor.callPrimaryReadOnly { session ->
                val dbProduct = productFetcher.findByToken(session, createdProduct.token!!.toToken())
                wireAdapter.toWire(dbProduct)
            }

            val augmentedProduct = productOptionAvailableInventoryFetcher
                .augmentProductOptionsWithAvailableUnits(listOf(resultProduct))
                .single()

            if (fulfillmentStrategy != null) {
                transactor.callPrimary { session ->
                    for (option in augmentedProduct.options) {
                        val optionToken = option.token!!.toToken<PRODUCT_OPTION>()
                        val dbExistingStrategy = ProductOptionFulfillmentStrategyQueries
                            .findByOptionTokens(session, listOf(optionToken)).singleOrNull()
                        if (dbExistingStrategy != null) {
                            dbExistingStrategy.updateFulfillmentStrategy(fulfillmentStrategy!!)
                            session.update(dbExistingStrategy)
                        } else {
                            fulfillmentStrategyFactory.create(
                                session = session,
                                productOptionToken = optionToken,
                                productToken = augmentedProduct.token!!.toToken<PRODUCT>(),
                                fulfillmentStrategy = fulfillmentStrategy!!,
                            )
                        }
                    }
                }
            }

            augmentedProduct
        }
    }
}

package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the core data of an indexed product.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductCoreDataCalculator @Inject constructor(
    private val fulfillmentStrategyReader: ProductOptionFulfillmentStrategyReader,
) : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): CoreIndexableUpdateProduct {
        val nonDeletedOptions = dbProduct.getNonDeletedOptions()
        return CoreIndexableUpdateProduct(
            token = dbProduct.token.id,
            lifecycleState = dbProduct.states.lifecycleState,
            state = dbProduct.states.state,
            brandToken = dbProduct.brand.token.id,
            productCreatedAt = dbProduct.createdAt.millis,
            productUpdatedAt = dbProduct.updatedAt.millis,
            name = dbProduct.getUntranslatedName(),
            preorderable = dbProduct.orderability.isPreorderable,
            hasPreorderOption = nonDeletedOptions.any { it.orderability.isPreorder() },
            backorderable = (dbProduct.states.backorderedUntilDate != null),
            allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
            expectedShipDate = dbProduct.orderability.expectedShipDate?.millis,
            taxonomyTypeToken = dbProduct.taxonomyTypeToken?.id,
            hasActiveCustomizations = dbProduct.getActiveCustomizations().isNotEmpty(),
            perStyleMinOrderQuantity = dbProduct.orderability.perStyleMinOrderQuantity.quantity,
            options = nonDeletedOptions.let { options ->
                val fulfillmentStrategyByOptionToken = fulfillmentStrategyReader
                    .findStrategyByOptionTokens(session, options.map { it.token })
                options.map { option ->
                    IndexedProductOption(
                        token = option.token.id,
                        name = option.getUntranslatedName(),
                        sku = option.brandCode,
                        expectedShipDate = option.orderability.expectedShipDate?.millis,
                        expectedShipWindowDays = option.orderability.expectedShipWindowDays,
                        fulfillmentStrategy = fulfillmentStrategyByOptionToken.getValue(option.token).name,
                    )
                }
            },
        )
    }
}

/**
 * Represents the core data of an indexed product.
 */
internal data class CoreIndexableUpdateProduct(
    override val token: String,
    val lifecycleState: Product.LifecycleState,
    val state: Product.State,
    val brandToken: String,
    val productCreatedAt: Long,
    val productUpdatedAt: Long,
    val name: String,
    val preorderable: Boolean,
    val hasPreorderOption: Boolean = false,
    val backorderable: Boolean,
    val allowSalesWhenOutOfStock: Boolean = false,
    val expectedShipDate: Long? = null,
    val taxonomyTypeToken: String? = null,
    val hasActiveCustomizations: Boolean = false,
    val perStyleMinOrderQuantity: Long? = null,
    val options: List<IndexedProductOption> = listOf(),
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::lifecycleState.name to lifecycleState,
        IndexedProduct::state.name to state,
        IndexedProduct::brandToken.name to brandToken,
        IndexedProduct::productCreatedAt.name to productCreatedAt,
        IndexedProduct::productUpdatedAt.name to productUpdatedAt,
        IndexedProduct::name.name to name,
        IndexedProduct::preorderable.name to preorderable,
        IndexedProduct::hasPreorderOption.name to hasPreorderOption,
        IndexedProduct::backorderable.name to backorderable,
        IndexedProduct::allowSalesWhenOutOfStock.name to allowSalesWhenOutOfStock,
        IndexedProduct::expectedShipDate.name to expectedShipDate,
        IndexedProduct::taxonomyTypeToken.name to taxonomyTypeToken,
        IndexedProduct::hasActiveCustomizations.name to hasActiveCustomizations,
        IndexedProduct::perStyleMinOrderQuantityV2.name to perStyleMinOrderQuantity,
        IndexedProduct::options.name to options,
    )
}

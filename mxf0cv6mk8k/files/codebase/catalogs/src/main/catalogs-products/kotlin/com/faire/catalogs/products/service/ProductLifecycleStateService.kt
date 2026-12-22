package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ApiError
import com.faire.proto.data.Product

internal interface ProductLifecycleStateService {
    fun updateProductStatesByToken(
        productTokens: List<Token<PRODUCT>>,
        state: Product.LifecycleState,
        source: ProductCreationSource?,
    ): Map<Token<PRODUCT>, String>

    fun bulkUpdateProductsStatesByToken(
        updates: Map<Product.LifecycleState, List<Token<PRODUCT>>>,
        source: ProductCreationSource?,
    ): Map<Token<PRODUCT>, String>

    /**
     * Create products as inactive by default
     */
    fun setCreatedProductLifecycleState(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        state: Product.LifecycleState?,
        source: ProductCreationSource?,
    )

    /**
     * Call this after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependant on them.
     */
    fun updateProductLifecycleState(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        state: Product.LifecycleState,
        shouldNotifyBackInStock: Boolean,
        productCreationSource: ProductCreationSource?,
    ): ProductUpdateStatus

    /**
     * Call this after all changes to the product and option properties have been done,
     * since the state of the option is dependant on them.
     */
    fun updateOptionLifecycleState(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
        lifecycleState: Product.LifecycleState?,
        availableQuantity: InventoryQuantity? = null,
    ): ProductOptionUpdateStatus

    /**
     * One method that handles all the side effects
     */
    fun deleteProductOption(session: WriteSession, dbOption: DbCatalogProductOption): DbCatalogProductOption

    fun deleteProduct(productToken: Token<PRODUCT>, source: ProductCreationSource?)

    fun deleteProduct(session: WriteSession, dbProduct: DbCatalogProduct)

    fun deleteProductsByToken(
        productTokens: Collection<Token<PRODUCT>>,
        productCreationSource: ProductCreationSource,
    ): Map<Token<PRODUCT>, ApiError>
}

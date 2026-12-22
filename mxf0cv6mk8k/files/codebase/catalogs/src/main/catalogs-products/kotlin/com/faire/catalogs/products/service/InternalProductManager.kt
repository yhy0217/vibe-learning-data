package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DataUpdateStrategy
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.api.InSessionProductUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Only to be used internally, not by API endpoints directly
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
@OpenForTesting
internal class InternalProductManager @Inject constructor(
    private val productManager: ProductManager,
    private val productValidator: ProductValidator,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val productChangeSourceContext: ProductChangeSourceContext,
    /**
     * Don't use localeKeyProvider.get() directly in this file. Instead, use [brandCatalogLocaleKeyProvider].
     * When a maker editor edits a product, localeKeyProvider.get() can return a language different than the brand's.
     * This causes the backend to treat product names and descriptions in the brand's language (e.g. French) as if they
     * were in the maker editor's language (probably English).
     * [brandCatalogLocaleKeyProvider] takes this into account, returning the brand owner's locale if the brand has an
     * owner.
     */
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) : InSessionProductUpdater {

    override fun updateProductInSessionInternal(
        session: WriteSession,
        updateProductRequest: ProductUpdate,
        source: ProductCreationSource,
    ): Product {
        requireNotNull(updateProductRequest.product.lifecycleState) {
            "Internal requests must provide LifecycleState!"
        }
        require(updateProductRequest.optionsToUpdate.all { it.lifecycleState != null }) {
            "Internal requests must provide LifecycleState!"
        }
        val brandToken = updateProductRequest.product.brandToken!!.toToken<BRAND>()

        val catalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
        val dbProduct = ProductQueries.findByToken(session, updateProductRequest.product.token!!.toToken())

        // This conversion takes care of the "merge" step where we merge the input with the existing data
        val productUpdate = updateProductRequest.convertToProductUpdate(
            session = session,
            dbProduct = dbProduct,
            currentDbOptionsMap = dbProduct.optionsIncludingDeleted.associateBy { it.token },
            catalogLocaleKey = catalogLocaleKey,
        )

        val validatedProduct = productValidator.validateInputProductForUpdate(
            product = productUpdate,
            productCreationSource = null,
        )

        productChangeSourceContext.withChangeSource(source) {
            productManager.applyProductUpdateInSession(
                session = session,
                validatedProduct = validatedProduct.data,
                dbProduct = dbProduct,
                pricesStrategy = DataUpdateStrategy.MERGE,
                brandToken = brandToken,
                catalogLocaleKey = catalogLocaleKey,
                updateMask = validatedProduct.updateMask,
                source = source,
                requestedExistingOptionTokens = updateProductRequest.optionsToUpdate
                    .mapToSet { it.token!!.toToken<PRODUCT_OPTION>() },
                requiresProductStateRecomputation = ProductUpdateRecomputationClassifier
                    .requiresProductStateRecomputation(productUpdate),
            )

            // Product Change History reads changeSource during flush, so keep this flush inside the explicit
            // attribution boundary while still preserving transaction rollback.
            session.flush()
        }

        // Do final validation inside the transaction in case we need to roll back
        // Converting it to another proto which is a filter on the main product proto is jank
        val wireResult = dynamoLocalizableWireAdapterFactory.create(catalogLocaleKey).toWireResult(dbProduct)
        productValidator.validateProductPostUpdate(
            product = ProductPostUpdateValidation.toBrandProductUpdate(wireResult),
            productCreationSource = null,
        )

        return wireResult.message
    }

    /**
     * Converts the [ProductUpdate] into [BrandProductUpdate], merging all the existing [DbProductOption] into
     * the returned [BrandProductUpdate.options].
     */
    private fun ProductUpdate.convertToProductUpdate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        currentDbOptionsMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
        catalogLocaleKey: LocaleKey,
    ): BrandProductUpdate {
        val dbOptionsToNotModifyByToken = currentDbOptionsMap.toMutableMap()
        for (option in optionsToUpdate) {
            val optionToken = option.token!!.toToken<PRODUCT_OPTION>()
            if (!currentDbOptionsMap.containsKey(optionToken)) {
                throw badRequest("${option.token} is not an option of product ${product.token}")
            }
            dbOptionsToNotModifyByToken.remove(optionToken)

            // TODO: this shouldn't care about state in the future since there are multiple criteria for SALES_PAUSED
            if (option.state != Product.State.SALES_PAUSED && option.backorderedUntilDate != null) {
                throw badRequest("Attempting to set a backorder date for a product not in a backordered state")
            }
        }

        val optionsToNotModify = wireOptions(
            session = session,
            catalogLocaleKey = catalogLocaleKey,
            dbProductOptions = dbOptionsToNotModifyByToken.values,
        )

        // Validation will require the entire product so add in all the existing options
        return product.copy(
            expectedShipDate = getNewFieldValue(
                clearValue = clearExpectedShipDate,
                currentValue = dbProduct.orderability.expectedShipDate?.millis,
                newValue = product.expectedShipDate,
            ),
            orderByDate = getNewFieldValue(
                clearValue = clearOrderByDate,
                currentValue = dbProduct.brandAvailability.orderByDate?.millis,
                newValue = product.orderByDate,
            ),
            options = optionsToCreate + optionsToUpdate + optionsToNotModify,
        )
    }

    private fun wireOptions(
        session: ReadSession,
        catalogLocaleKey: LocaleKey,
        dbProductOptions: Collection<DbCatalogProductOption>,
    ): List<BrandProductOptionUpdate> {
        if (dbProductOptions.isEmpty()) return listOf()

        // This function could be called from the context of an Internal API, which does not know about
        // the user session thus it will not know about the user's locale.
        // Since toWire(dbProductOption) populates the proto with localized strings, we need to specify
        // the user's locale.
        val wiredOptions = dynamoLocalizableWireAdapterFactory.create(catalogLocaleKey)
            .toWire(dbProductOptions.toList())

        return wiredOptions.map { it.toBrandProductOptionUpdate() }
    }
}

private fun <T> getNewFieldValue(clearValue: Boolean, currentValue: T?, newValue: T?): T? {
    return if (clearValue) null else newValue ?: currentValue
}

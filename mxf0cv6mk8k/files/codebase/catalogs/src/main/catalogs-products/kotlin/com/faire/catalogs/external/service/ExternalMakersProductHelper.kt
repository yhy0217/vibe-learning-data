package com.faire.catalogs.external.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.service.ProductVariationManager
import com.faire.catalogs.products.service.ProductVariationValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.toSemiValidatedProductData
import com.faire.catalogs.products.validation.service.toValidatedProductDataBuilder
import com.faire.catalogs.products.validation.service.wrapInValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.estimateFromName
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductVariationHelper
import com.faire.product.validation.ProductVariantsValidatorForExternalV2
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Helper class for sharing logic between backend and catalogs during the catalogs migration
 * This particular helper supports product operations from the external api
 */
@Singleton
internal class ExternalMakersProductHelper @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val variationManager: ProductVariationManager,
    private val variationHelper: ProductVariationHelper,
    private val productValidator: ProductVariantsValidatorForExternalV2,
    private val productVariationValidator: ProductVariationValidator,
) {
    fun patchProductVariantOptionSets(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        brandCatalogCurrency: CurrencyUnit,
        newProductVariationMap: ProductVariationMap,
        localeKey: LocaleKey,
    ) {
        transactor.callPrimary { session ->
            val dbProduct = productFetcher.findByTokenForBrand(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                includeDeleted = false,
            ) ?: throw notFound(productToken)

            if (dbProduct.states.lifecycleState == Product.LifecycleState.SOFT_DELETED) {
                throw badRequest("cannot update variant option sets for a deleted product")
            }

            // validate size variation updates if product is sold in prepacks.
            if (dbProduct.getNonDeletedOptions().any { it.orderability.soldInPrePacks }) {
                val sizeVariationUpdates = newProductVariationMap.entries.singleOrNull {
                    // TODO(shawn): put variation type on this proto?
                    it.name != null && ProductVariationType.estimateFromName(it.name!!) == ProductVariationType.SIZE
                } ?: throw badRequest("cannot remove 'size' variant option for product sold in prepacks")

                validateVariationMapSizeUpdates(session, sizeVariationUpdates, dbProduct)
            }

            val product = wireAdapter.toWire(dbProduct)
            val productWithNewVariantOptionSets = product.copy(
                variationMap = newProductVariationMap,
            )

            val validationFailReason =
                productValidator.getProductVariantsValidationFailReason(
                    productWithNewVariantOptionSets,
                    brandCatalogCurrency,
                )
            if (validationFailReason != null) {
                throw badRequest(validationFailReason)
            }

            // TODO(jackmw): This method should be able to merge into validateAndUpdateProductVariationMap later
            val patchedVariationMap = variationHelper.patchProductVariationMapEntryImages(
                existingProductVariationMap = product.variationMap!!,
                newProductVariationMap = productWithNewVariantOptionSets.variationMap!!,
            )

            val brandProductUpdate = productWithNewVariantOptionSets
                .copy(variationMap = patchedVariationMap)
                .toBrandProductUpdate()

            val validationContext = BrandProductUpdateValidator.ValidationContext(
                productUpdate = brandProductUpdate,
                updateMask = FieldMaskTree.create(brandProductUpdate.updateMask),
                validationFor = ProductValidator.ValidationFor.PRE_UPDATE,
                productCreationSource = null,
                validatedProductDataBuilder = brandProductUpdate.toValidatedProductDataBuilder(),
            )
            productVariationValidator.validate(validationContext).throwIfErrors()
            variationManager.validateAndUpdateProductVariationMap(
                session = session,
                dbProduct = dbProduct,
                product = brandProductUpdate.toSemiValidatedProductData(
                    validatedOptions = brandProductUpdate.options.wrapInValidatedProductOptionData(),
                ),
                localeKey = localeKey,
                updateMask = FieldMaskTree.allFields(),
            )
        }
    }

    private fun validateVariationMapSizeUpdates(
        session: ReadSession,
        sizeVariationEntryToUpdate: ProductVariationMap.Entry,
        dbProduct: DbCatalogProduct,
    ) {
        val dbCurrentSizeVariationMapEntry = dbProduct.variationMap.entries.single {
            it.type == ProductVariationType.SIZE
        }
        val newSizeIndexMap = sizeVariationEntryToUpdate.values.withIndex().associate { it.value to it.index }
        // Map each size value to its order_index in new size values
        val currentSizeValueInNewMapIndexes = dbCurrentSizeVariationMapEntry.values.map {
            newSizeIndexMap[it] ?: throw badRequest("Invalid size options update, cannot remove existing option $it")
        }
        if (currentSizeValueInNewMapIndexes
                // If there are no gaps in the sizes, orderIndex will be strictly incrementing
                // so orderIndex - i should be the same for each element in the list
                .mapIndexed { i, orderIndex -> orderIndex - i }
                .toSet()
                .size > 1
        ) {
            throw badRequest("Invalid size options update, cannot insert new values into current size options")
        }
    }
}

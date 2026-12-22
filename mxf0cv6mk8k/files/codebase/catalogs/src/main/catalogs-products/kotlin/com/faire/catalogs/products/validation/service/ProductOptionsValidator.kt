package com.faire.catalogs.products.validation.service

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ExistingProductOptionDetails
import com.faire.catalogs.products.option_validation.service.toProductUpdateDetails
import com.faire.catalogs.products.validation.service.BaseBrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This class runs the product option level validators on the product options.
 */
@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductOptionsValidator @Inject constructor(
    private val productFetcher: CatalogProductFetcher,
    private val productOptionValidators: Set<BrandProductOptionUpdateValidator>,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    stringTranslator: StringTranslator,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidator.BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val result = validateAndCollect(validationContext, validatedProductDataBuilder)
        if (result.badRequestExceptions.isNotEmpty()) {
            result.throwIfErrors()
        }
        for (error in result.validationErrors) {
            errorsBuilder.add(error)
        }
    }

    internal fun validateAndCollect(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        validatedProductDataBuilder: ValidatedProductData.Builder = validationContext.validatedProductDataBuilder,
    ): ProductValidationResult {
        if (!validationContext.updateMask.contains(BrandProductUpdate::options)) {
            return ProductValidationResult.EMPTY
        }
        if (validationContext.productUpdate.options.isEmpty()) {
            validatedProductDataBuilder.validatedOptions(listOf())
            return ProductValidationResult.EMPTY
        }

        val (validatedOptions, optionValidationResult) = transactor.callPrimaryReadOnly { session ->
            getValidatedOptions(session, validationContext)
        }
        validatedProductDataBuilder.validatedOptions(validatedOptions)
        return optionValidationResult
    }

    private fun getValidatedOptions(
        session: ReadSession,
        validationContext: BrandProductUpdateValidator.ValidationContext,
    ): Pair<List<ValidatedProductOptionData>, ProductValidationResult> {
        val collector = ProductValidationCollector()
        val validatedOptions = buildList {
            val existingProductOptionDetailsByToken = getExistingProductOptionDetails(
                session = session,
                productUpdate = validationContext.productUpdate,
            )
            for (productOption in validationContext.productUpdate.options) {
                val validatedProductOptionDataBuilder = ValidatedProductOptionData.Builder(
                    option = productOption,
                    updateMask = productOption.getMask(),
                )
                val optionValidationContext = BrandProductOptionUpdateValidator.ValidationContext(
                    productOptionUpdate = productOption,
                    productUpdateDetails = validationContext.productUpdate.toProductUpdateDetails(),
                    productOptionUpdateMask = productOption.getMask(),
                    productUpdateMask = validationContext.updateMask,
                    existingProductOptionDetails =
                    productOption.token?.let { existingProductOptionDetailsByToken?.get(it.toToken()) },
                    validationFor = validationContext.validationFor,
                    validatedProductOptionDataBuilder = validatedProductOptionDataBuilder,
                    validatesExpiredOrderabilityDates = validationContext.validatesExpiredOrderabilityDates,
                )
                for (validator in productOptionValidators) {
                    collector.collectErrors { validator.validate(optionValidationContext) }
                }
                add(validatedProductOptionDataBuilder.build())
            }
        }
        return validatedOptions to collector.build()
    }

    private fun getExistingProductOptionDetails(
        session: ReadSession,
        productUpdate: BrandProductUpdate,
    ): Map<Token<PRODUCT_OPTION>, ExistingProductOptionDetails>? {
        val dbProduct = productUpdate.token?.let { productFetcher.findByToken(session, it.toToken()) }
        val dbOptionByTokenMap = dbProduct?.getNonDeletedOptions()?.associateBy { it.token }
        return dbOptionByTokenMap?.mapValues { (_, dbOption) ->
            ExistingProductOptionDetails(
                // TODO(mehul): Consider fetching variations in batch to avoid N+1
                variations = dbOption.getOrderedVariations().map { wireAdapter.toWire(it) },
                soldInPrePacks = dbOption.orderability.soldInPrePacks,
            )
        }
    }
}

package com.faire.catalogs.products.service

import com.faire.catalogs.products.customization.service.NewTextCustomizationFieldNamer
import com.faire.catalogs.products.service.ProductValidator.ValidationFor.POST_UPDATE
import com.faire.catalogs.products.service.ProductValidator.ValidationFor.PRE_CREATE
import com.faire.catalogs.products.service.ProductValidator.ValidationFor.PRE_UPDATE
import com.faire.catalogs.products.service.ProductVariationValidator
import com.faire.catalogs.products.service.ValidatePriceContents.No
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.DisplayProductValidator
import com.faire.catalogs.products.validation.service.ProductAttributeValuesValidator
import com.faire.catalogs.products.validation.service.ProductCustomizationsValidator
import com.faire.catalogs.products.validation.service.ProductImagesValidator
import com.faire.catalogs.products.validation.service.ProductInformationValidator
import com.faire.catalogs.products.validation.service.ProductMinimumOrderQuantityValidator
import com.faire.catalogs.products.validation.service.ProductNameValidator
import com.faire.catalogs.products.validation.service.ProductOptionsCountValidator
import com.faire.catalogs.products.validation.service.ProductOptionsValidator
import com.faire.catalogs.products.validation.service.ProductProhibitedValidator
import com.faire.catalogs.products.validation.service.ProductTaxonomyTypeValidator
import com.faire.catalogs.products.validation.service.ProductTesterPricesValidator
import com.faire.catalogs.products.validation.service.ProductValidationCollector
import com.faire.catalogs.products.validation.service.ProductValidationOutcome
import com.faire.catalogs.products.validation.service.ProductValidationResult
import com.faire.catalogs.products.validation.service.ValidatedProductCreate
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.catalogs.products.validation.service.ValidatedProductUpdate
import com.faire.catalogs.products.validation.service.getMaskForOption
import com.faire.catalogs.products.validation.service.toValidatedProductDataBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY
import com.faire.proto.data.Product.CreatedWith.EXTERNAL_API
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)
private val EXCLUDED_CREATED_WITH_SOURCES_FOR_PRODUCT_LEVEL_PREORDER_VALIDATION =
    listOf(EXTERNAL_API, BRAND_PORTAL_IMPORT_FROM_SHOPIFY)

@Singleton
internal class ProductValidator @Inject constructor(
    private val variationValidator: ProductVariationValidator,
    private val brandProductPriceValidator: BrandProductPriceValidator,
    private val stringTranslator: StringTranslator,
    private val productNameValidator: ProductNameValidator,
    private val productOptionsCountValidator: ProductOptionsCountValidator,
    private val productImagesValidator: ProductImagesValidator,
    private val productTaxonomyTypeValidator: ProductTaxonomyTypeValidator,
    private val productProhibitedValidator: ProductProhibitedValidator,
    private val productMinimumOrderQuantityValidator: ProductMinimumOrderQuantityValidator,
    private val productAttributeValuesValidator: ProductAttributeValuesValidator,
    private val productCustomizationsValidator: ProductCustomizationsValidator,
    private val displayProductValidator: DisplayProductValidator,
    private val productInformationValidator: ProductInformationValidator,
    private val productTesterPricesValidator: ProductTesterPricesValidator,
    private val productOptionsValidator: ProductOptionsValidator,
    private val newTextCustomizationFieldNamer: NewTextCustomizationFieldNamer,
) {

    /**
     * @param productCreationSource is used to provide temporary exceptions to validation from legacy sources.
     *
     * @return a structured and validated [ValidatedProductCreate]
     */
    fun validateInputProductForCreate(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource,
    ): ValidatedProductCreate {
        val outcome = validateInputProductForCreateWithResult(
            product = product,
            productCreationSource = productCreationSource,
        )
        outcome.validationResult.throwIfErrors()
        return outcome.value
    }

    internal fun validateInputProductForCreateWithResult(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource,
    ): ProductValidationOutcome<ValidatedProductCreate> {
        require(product.token == null) { "`token` is present, not a new product!" }
        val namedProduct = newTextCustomizationFieldNamer.nameNewTextFields(product)
        val merchandisingType = if (namedProduct.custom == true) CUSTOM else namedProduct.merchandisingType
        val updateMask = FieldMaskTree.allFields<BrandProductUpdate>()
        validatePreorderableBeforeUpdate(namedProduct, updateMask, productCreationSource)
        val outcome = validateProduct(
            product = namedProduct.copy(merchandisingType = merchandisingType),
            productCreationSource = productCreationSource,
            updateMask = FieldMaskTree.allFields(),
            validationFor = PRE_CREATE,
        )
        return ProductValidationOutcome(
            value = ValidatedProductCreate(data = outcome.value),
            validationResult = outcome.validationResult,
        )
    }

    /**
     * @param productCreationSource is used to provide temporary exceptions to validation from legacy sources.
     *
     * @return a structured and validated [ValidatedProductUpdate]
     */
    fun validateInputProductForUpdate(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource?,
    ): ValidatedProductUpdate {
        val outcome = validateInputProductForUpdateWithResult(
            product = product,
            productCreationSource = productCreationSource,
        )
        outcome.validationResult.throwIfErrors()
        return outcome.value
    }

    internal fun validateInputProductForUpdateWithResult(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource?,
    ): ProductValidationOutcome<ValidatedProductUpdate> {
        requireNotNull(product.token) { "`token` is null, not an existing product!" }
        val namedProduct = newTextCustomizationFieldNamer.nameNewTextFields(product)
        val updateMask = FieldMaskTree.create<BrandProductUpdate>(namedProduct.updateMask)
        val optionUpdateMaskByToken = namedProduct.options.asSequence()
            // entries with no token are to be created, so we leave them out of the fieldmask
            .filter { it.token != null }
            .associate {
                it.token!!.toToken<PRODUCT_OPTION>() to FieldMaskTree.create<BrandProductOptionUpdate>(it.updateMask)
            }

        validatePreorderableBeforeUpdate(namedProduct, updateMask, productCreationSource)

        return if (namedProduct.lifecycleState == PUBLISHED) {
            val outcome = validateProduct(
                product = namedProduct,
                productCreationSource = productCreationSource,
                updateMask = updateMask,
                validationFor = PRE_UPDATE,
            )
            ProductValidationOutcome(
                value = ValidatedProductUpdate(
                    token = namedProduct.token,
                    data = outcome.value,
                    updateMask = updateMask,
                ),
                validationResult = outcome.validationResult,
            )
        } else {
            validateNonPublishedProductForUpdate(
                namedProduct = namedProduct,
                updateMask = updateMask,
                optionUpdateMaskByToken = optionUpdateMaskByToken,
            )
        }
    }

    /**
     * Validation may take place before the current product is updated, but it must take place after the product is
     * updated to ensure the state is sane before the transaction commits and the DbProduct is persisted.
     *
     * @param productCreationSource is used to provide temporary exceptions to validation from legacy sources.
     *   For example, publishing products without a taxonomy type is not allowed, except through External API v1.
     */
    fun validateProductPostUpdate(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource?,
        validatesExpiredOrderabilityDates: Boolean = true,
    ) {
        validateProductPostUpdateWithResult(
            product = product,
            productCreationSource = productCreationSource,
            validatesExpiredOrderabilityDates = validatesExpiredOrderabilityDates,
        ).throwIfErrors()
    }

    internal fun validateProductPostUpdateWithResult(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource?,
        validatesExpiredOrderabilityDates: Boolean = true,
    ): ProductValidationResult {
        return validateProduct(
            product = product,
            productCreationSource = productCreationSource,
            updateMask = FieldMaskTree.allFields(),
            validationFor = POST_UPDATE,
            validatesExpiredOrderabilityDates = validatesExpiredOrderabilityDates,
        ).validationResult
    }

    private fun validateNonPublishedProductForUpdate(
        namedProduct: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        optionUpdateMaskByToken: Map<Token<PRODUCT_OPTION>, FieldMaskTree<BrandProductOptionUpdate>>,
    ): ProductValidationOutcome<ValidatedProductUpdate> {
        val collector = ProductValidationCollector()
        val validatedOptions = namedProduct.options.map { optionUpdate ->
            val optionUpdateMask = optionUpdateMaskByToken.getMaskForOption(optionUpdate)
            val prices = if (optionUpdateMask.contains(BrandProductOptionUpdate::prices)) {
                collector.collectValue {
                    brandProductPriceValidator.validatePrices(optionUpdate.prices, validatePriceContents = No)
                }.orEmpty()
            } else {
                mapOf()
            }
            val globalTradeItemNumber = if (optionUpdateMask.contains(BrandProductOptionUpdate::gtin)) {
                collector.collectValue {
                    validateProductOptionGTIN(optionUpdate)
                }
            } else {
                null
            }
            ValidatedProductOptionData(
                option = optionUpdate,
                prices = prices,
                globalTradeItemNumber = globalTradeItemNumber,
                updateMask = optionUpdateMask,
            )
        }
        val validatedProductData = namedProduct.toValidatedProductDataBuilder()
            .validatedOptions(validatedOptions)
            .build()
        return ProductValidationOutcome(
            value = ValidatedProductUpdate(
                token = namedProduct.token,
                data = validatedProductData,
                updateMask = updateMask,
            ),
            validationResult = collector.build(),
        )
    }

    private fun validateProduct(
        product: BrandProductUpdate,
        productCreationSource: ProductCreationSource?,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        validationFor: ValidationFor,
        validatesExpiredOrderabilityDates: Boolean = true,
    ): ProductValidationOutcome<ValidatedProductData> {
        val validatedProductDataBuilder = product.toValidatedProductDataBuilder()
        val validationContext = BrandProductUpdateValidator.ValidationContext(
            productUpdate = product,
            updateMask = updateMask,
            validationFor = validationFor,
            productCreationSource = productCreationSource,
            validatedProductDataBuilder = validatedProductDataBuilder,
            validatesExpiredOrderabilityDates = validatesExpiredOrderabilityDates,
        )

        val collector = ProductValidationCollector()
        collector.collectErrors { productNameValidator.validate(validationContext) }
        collector.collectErrors { productOptionsCountValidator.validate(validationContext) }
        collector.collectErrors { productProhibitedValidator.validate(validationContext) }

        // TODO: Validate that a PUBLISHED product has at least one PUBLISHED option
        // JIRA: https://fairewholesale.atlassian.net/browse/FD-256426

        collector.collectErrors { productImagesValidator.validate(validationContext) }
        collector.collectErrors { productTaxonomyTypeValidator.validate(validationContext) }
        collector.collectErrors { productMinimumOrderQuantityValidator.validate(validationContext) }
        collector.collectErrors { variationValidator.validate(validationContext) }
        collector.collectErrors { productAttributeValuesValidator.validate(validationContext) }
        collector.collectErrors { productInformationValidator.validate(validationContext) }
        collector.collectErrors { displayProductValidator.validate(validationContext) }
        collector.collectErrors { productCustomizationsValidator.validate(validationContext) }
        collector.collectErrors { productTesterPricesValidator.validate(validationContext) }
        collector.addAll(productOptionsValidator.validateAndCollect(validationContext))

        return ProductValidationOutcome(
            value = validatedProductDataBuilder.build(),
            validationResult = collector.build(),
        )
    }

    private fun validatePreorderableBeforeUpdate(
        product: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        productCreationSource: ProductCreationSource?,
    ) {
        if (productCreationSource?.createdWith in EXCLUDED_CREATED_WITH_SOURCES_FOR_PRODUCT_LEVEL_PREORDER_VALIDATION) {
            return
        }
        if (!(
                updateMask.contains(BrandProductUpdate::preorderable)
                    || updateMask.contains(BrandProductUpdate::expectedShipDate)
                    || updateMask.contains(BrandProductUpdate::expectedShipWindowDays)
                )
        ) {
            return
        }

        if (product.preorderable != null ||
            product.expectedShipDate != null ||
            product.expectedShipWindowDays != null
        ) {
            // TODO(maxwell.barltrop@faire.com) we should be throwing here once product-level fields are deprecated
            logger.warn(
                "Product: [${product.token}] has product level preorderable fields set, " +
                    "updated via ${productCreationSource?.createdWith}",
            )
        }
    }

    private fun validateProductOptionGTIN(
        productOption: BrandProductOptionUpdate,
    ): GlobalTradeItemNumber? {
        val gtinCode = productOption.gtin?.nullIfEmpty() ?: return null
        when (val creationResult = GlobalTradeItemNumber.create(gtinCode)) {
            is GlobalTradeItemNumber -> return creationResult
            GlobalTradeItemNumber.ValidationError.INCORRECT_LENGTH -> throw ProductValidationException(
                fieldName = "options.gtin",
                type = ProductValidationException.Type.GTIN_INCORRECT_LENGTH,
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    ProductValidationException.Type.GTIN_INCORRECT_LENGTH.localizationKey,
                ),
            )
            GlobalTradeItemNumber.ValidationError.NON_NUMERIC -> throw ProductValidationException(
                fieldName = "options.gtin",
                type = ProductValidationException.Type.GTIN_NON_NUMERIC,
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    ProductValidationException.Type.GTIN_NON_NUMERIC.localizationKey,
                ),
            )
            GlobalTradeItemNumber.ValidationError.INVALID_CHECK_DIGIT -> throw ProductValidationException(
                fieldName = "options.gtin",
                type = ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT,
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT.localizationKey,
                ),
            )
        }
    }

    /**
     * An enum that represents the stage of the product creation or update process that the validation is being run for.
     */
    enum class ValidationFor {
        /**
         * Validation that should be run on the input to the create product API request.
         */
        PRE_CREATE,

        /**
         * Validation that should be run on the input to the update product API request.
         */
        PRE_UPDATE,

        /**
         * Validation that should be run on the product after the product has been created or updated..
         */
        POST_UPDATE,
    }
}

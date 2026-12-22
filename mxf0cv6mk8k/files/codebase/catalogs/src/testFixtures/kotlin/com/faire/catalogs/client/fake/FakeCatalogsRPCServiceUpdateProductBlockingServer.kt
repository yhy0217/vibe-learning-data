package com.faire.catalogs.client.fake

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.client.RequestProtosConversionExtensions.customizationsToWrite
import com.faire.catalogs.client.RequestProtosConversionExtensions.toMinimalProductProto
import com.faire.catalogs.client.fake.taxonomy.TaxonomyAttributeValueProvider
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent.ActionUserContext
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOrderabilityConstants.PREORDER_FROM_OPTIONS_EXCLUDED_SOURCES
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.createProductOptionCreationSource
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.getProductCustomizationsByProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.products.maybeTriggerProductFirstPurchasableAt
import com.faire.catalogs.products.sanitizeOptionStates
import com.faire.catalogs.products.sanitizeProductState
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.singleProductTranslationOrNull
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.products.softDeleteProductLeadTimeIfPresent
import com.faire.catalogs.products.taxonomy.createProductInformation
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.taxonomy.getProductInformationForProduct
import com.faire.catalogs.products.taxonomy.getProductTaxonomyAttributeValueForProduct
import com.faire.catalogs.products.taxonomy.updateProductInformation
import com.faire.catalogs.products.taxonomy.updateProductTaxonomyAttributeValue
import com.faire.catalogs.products.triggerProductLifecycleChange
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductCustomization
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.updateProductTranslation
import com.faire.catalogs.products.updateProductVariationMap
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.test.ReplicationBasedProductOptionCreator
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.catalogs.test.toAdditionalChargeAmount
import com.faire.catalogs.test.toAllowedValueEvents
import com.faire.catalogs.test.toProductCustomization
import com.faire.catalogs.test.toProductEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.associateFilterNotNullValues
import com.faire.common.flatMapToSet
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.runIf
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.combine
import com.faire.core.protos.estimateFromName
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.core.protos.isPreorderableFromPreorderableOptions
import com.faire.core.time.Clock
import com.faire.images.selectPrimaryImage
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource.GPT4O_2408
import com.faire.localization.TranslationSource.OVERRIDE
import com.faire.localization.getLanguageCodeForAmazonTranslate
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.setTimeForPreorderDates
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.joda.time.Days

@Singleton
internal class FakeCatalogsRPCServiceUpdateProductBlockingServer @Inject constructor(
    private val clock: Clock,
    private val serviceEventFixture: ServiceEventFixture,
    private val productOptionCreator: ReplicationBasedProductOptionCreator,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val testProductImageCreator: TestProductImageCreator,
    private val taxonomyAttributeValueProvider: TaxonomyAttributeValueProvider,
) : CatalogsRPCServiceUpdateProductBlockingServer {
    override fun UpdateProduct(request: UpdateProductRequest): UpdateProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::UpdateProduct, request)

        val product = request.product!!

        val productToken = product.token!!.toToken<PRODUCT>()
        val brandToken = product.brandToken!!.toToken<BRAND>()

        val updateMask = FieldMaskTree.Companion.create<BrandProductUpdate>(product.updateMask)
        val updatedProduct = updateExistingProduct(product, updateMask, request.source)

        if (updateMask.contains(BrandProductUpdate::options)) {
            val existingOptions = product.options.mapNotNull { it.token }

            for (option in product.options) {
                if (option.token in existingOptions) {
                    updateExistingProductOption(brandToken, productToken, option, updatedProduct)
                } else {
                    val option = productOptionCreator.createProductOption(brandToken, productToken, option)

                    if (request.source != null) {
                        serviceEventFixture.createProductOptionCreationSource(
                            productOptionToken = option.token,
                            createdBy = request.source!!.createdBy,
                            createdByUserToken = request.source!!.createdByUserToken?.toToken(),
                            createdWith = request.source!!.createdWith!!,
                            createdWithApiPartnerToken = request.source!!.createdWithApiPartnerToken?.toToken(),
                            brandToken = brandToken,
                        )
                    }
                }
            }
        }

        if (updateMask.contains(BrandProductUpdate::variationMap)) {
            updateVariationMap(productToken, product.variationMap!!)
        }

        if (updateMask.contains(BrandProductUpdate::attributeValues)) {
            updateAttributes(productToken, brandToken, product.attributeValues)
        }

        if (updateMask.contains(BrandProductUpdate::productInformation)) {
            updateProductInformation(productToken, brandToken, product.productInformation)
        }

        val productEvent = serviceEventFixture.singleProductOrNull(productToken)!!
        val variationMapEvent = serviceEventFixture.singleVariationMap(productToken)
        val optionEvents = serviceEventFixture.getProductOptionsByProduct(productToken)
        val customizationEvents = serviceEventFixture.getProductCustomizationsByProduct(productToken)
        val attributeValues = hydrateAttributeValues(
            events = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productToken),
            taxonomyAttributeValueProvider = taxonomyAttributeValueProvider,
        )

        return UpdateProductResponse(
            product = productEvent.toMinimalProductProto(
                now = clock.currentDateTime(),
                options = optionEvents,
                variationMap = variationMapEvent,
                customizations = customizationEvents.map { it.toProductCustomization() },
                attributeValues = attributeValues,
            ),
        )
    }

    private fun updateExistingProduct(
        product: BrandProductUpdate,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        source: ProductCreationSource?,
    ): ProductEvent {
        val productToken = product.token!!.toValidatedToken<PRODUCT>()
        val brandToken = product.brandToken!!.toValidatedToken<BRAND>()

        val existingProduct = serviceEventFixture.singleProductOrNull(productToken)
            ?: error("Product $productToken does not exist")

        if (updateMask.contains(BrandProductUpdate::lifecycleState) &&
            existingProduct.lifecycleState == Product.LifecycleState.SOFT_DELETED &&
            product.lifecycleState != Product.LifecycleState.SOFT_DELETED
        ) {
            throw badRequest("Cannot make a SOFT_DELETED product ${product.lifecycleState}")
        }

        val updatedProduct = serviceEventFixture.updateProduct(productToken) { ev ->
            ev
                .runIf(updateMask.contains(BrandProductUpdate::name) && product.name != null) {
                    copy(name = product.name!!)
                }
                .runIf(updateMask.contains(BrandProductUpdate::lifecycleState) && product.lifecycleState != null) {
                    copy(lifecycleState = product.lifecycleState!!)
                }
                .runIf(updateMask.contains(BrandProductUpdate::state)) {
                    copy(state = product.state ?: Product.State.FOR_SALE)
                }
                .runIf(updateMask.contains(BrandProductUpdate::makerBestSeller)) {
                    copy(makerBestSeller = product.makerBestSeller == true)
                }
                .runIf(updateMask.contains(BrandProductUpdate::description) && product.description != null) {
                    copy(description = product.description)
                }
                .runIf(updateMask.contains(BrandProductUpdate::shortDescription) && product.shortDescription != null) {
                    copy(
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: ProductEvent.ExtraDataForCatalogSync())
                            .copy(shortDescription = product.shortDescription),
                    )
                }
                .runIf(updateMask.contains(BrandProductUpdate::madeInCountry)) {
                    copy(madeInCountry = product.madeInCountry?.let { Country.Companion.fromIsoCode(it) })
                }
                .runIf(updateMask.contains(BrandProductUpdate::backorderedUntilDate)) {
                    copy(backorderedUntilDate = product.backorderedUntilDate?.toDateTime())
                }
                .runIf(
                    updateMask.contains(BrandProductUpdate::orderByDate)
                        && product.orderByDate != null,
                ) {
                    copy(
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: ProductEvent.ExtraDataForCatalogSync())
                            .copy(orderByDate = product.orderByDate?.toDateTime()),
                    )
                }
                .runIf(
                    updateMask.contains(BrandProductUpdate::minOrderQuantity)
                        && product.minOrderQuantity != null,
                ) {
                    copy(minOrderQuantity = product.minOrderQuantity!!)
                }
                .runIf(
                    updateMask.contains(BrandProductUpdate::perStyleMinOrderQuantity)
                        && product.perStyleMinOrderQuantity != null,
                ) {
                    copy(perStyleMinOrderQuantity = product.perStyleMinOrderQuantity!!)
                }
                .runIf(
                    updateMask.contains(BrandProductUpdate::unitMultiplier) &&
                        product.unitMultiplier != null,
                ) {
                    copy(unitMultiplier = product.unitMultiplier!!)
                }
                .runIf(updateMask.contains(BrandProductUpdate::allowSalesWhenOutOfStock)) {
                    copy(allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock ?: false)
                }
                .runIf(updateMask.contains(BrandProductUpdate::merchandisingType)) {
                    copy(merchandisingType = product.merchandisingType ?: Product.MerchandisingType.REGULAR)
                }
                .runIf(updateMask.contains(BrandProductUpdate::taxonomyType)) {
                    // TODO Add proper upsert logic for product taxonomy type
                    copy(taxonomyTypeToken = product.taxonomyType?.token?.toValidatedToken())
                }
                .runIf(updateMask.contains(BrandProductUpdate::images) && product.images.isNotEmpty()) {
                    val (newImages, existingImages) = product.images.partition { it.token == null }
                    val createdImages = testProductImageCreator.createImagesForProduct(
                        brandToken = brandToken,
                        productToken = productToken,
                        images = newImages,
                    )
                    val updatedImages = testProductImageCreator.updateImages(existingImages)
                    val allImages = (createdImages + updatedImages).sortedBy { it.sequence }
                    copy(images = allImages, bestImage = allImages.selectPrimaryImage())
                }
                .runIf(updateMask.contains(BrandProductUpdate::customizations)) {
                    applyProductCustomizationUpdates(
                        productToken = productToken,
                        brandToken = brandToken,
                        customizations = product.customizationsToWrite(),
                    )
                    val refreshedCustomizations = serviceEventFixture
                        .getProductCustomizationsByProduct(productToken)
                        .map { it.toProductEvent() }
                    val hasActiveCustomizations = refreshedCustomizations.any { it.active }
                    if (!hasActiveCustomizations) {
                        serviceEventFixture.softDeleteProductLeadTimeIfPresent(productToken)
                    }
                    copy(
                        customizations = refreshedCustomizations,
                        hasActiveCustomizations = hasActiveCustomizations,
                    )
                }
                .runIf(updateMask.contains(BrandProductUpdate::testerPrices)) {
                    val updatedPriceMap = testerPrices.associateFilterNotNullValues { ep ->
                        ep to product.testerPrices.singleOrNull { np ->
                            np.geoConstraint?.country == ep.country?.iso3166alpha3 &&
                                np.geoConstraint?.countryGroup == ep.countryGroup
                        }
                    }

                    val updatedPrices = updatedPriceMap.map { (ep, np) ->
                        ep.copy(
                            version = ep.version + 1,
                            testerPrice = np.testerPrice ?: ep.testerPrice,
                        )
                    }

                    val newPrices = product.testerPrices.asSequence()
                        .filter { it !in updatedPriceMap.values }
                        .map { np ->
                            ProductEvent.TesterPrice(
                                testerPrice = np.testerPrice!!,
                                country = np.geoConstraint?.country?.name?.let { Country.Companion.from(it) },
                                countryGroup = np.geoConstraint?.countryGroup,
                                version = 0,
                            )
                        }

                    copy(testerPrices = updatedPrices + newPrices)
                }
                .runIf(source?.createdWith !in PREORDER_FROM_OPTIONS_EXCLUDED_SOURCES) {
                    // we only copy the preorder details from options if we're coming from an integration
                    // that supports option level preorders
                    val existingOptions = serviceEventFixture.getProductOptionsByProduct(productToken)
                        .associate { it.token to ShippingWindow.from(it.expectedShipDate, it.expectedShipWindowDays) }
                    val updatedShippingWindows = product.options.filter { it.token != null }
                        .associate { it.token!!.toToken<PRODUCT_OPTION>() to it.getExpectedShippingWindow() }
                    val newShippingWindows = product.options.filter { it.token == null }
                        .mapNotNull { it.getExpectedShippingWindow() }
                    val combinedShippingWindows =
                        (existingOptions + updatedShippingWindows).entries.mapNotNull { it.value } + newShippingWindows

                    val combinedShippingWindow = if (combinedShippingWindows.isNotEmpty()) {
                        combinedShippingWindows.combine()
                    } else {
                        null
                    }

                    copy(
                        preorderable = product.isPreorderableFromPreorderableOptions(),
                        expectedShipDate = combinedShippingWindow?.start?.setTimeForPreorderDates(),
                        expectedShipWindowDays = combinedShippingWindow?.let { window ->
                            Days.daysBetween(
                                window.start,
                                window.end,
                            ).days
                        },
                    )
                }
                .sanitizeProductState()
        }

        if (updateMask.contains(BrandProductUpdate::translationOverrides)) {
            for ((locale, overrides) in product.translationOverrides.groupBy { LocaleKey.fromProto(it.locale!!) }) {
                val existingTranslation = serviceEventFixture.singleProductTranslationOrNull(productToken, locale)
                val nameOverride = overrides.singleOrNull { it.fieldName == Product.TranslatableField.NAME.name }
                val descriptionOverride =
                    overrides.singleOrNull { it.fieldName == Product.TranslatableField.DESCRIPTION.name }
                val shortDescriptionOverride =
                    overrides.singleOrNull { it.fieldName == Product.TranslatableField.SHORT_DESCRIPTION.name }

                // a translation override is an all or nothing, so we create these before the event calls
                // in order to leverage the null state to default back to the entire existing translation
                // if these are not set
                val nameTranslation = when {
                    nameOverride != null && !nameOverride.fieldValue.isNullOrBlank() -> Translation(
                        text = nameOverride.fieldValue!!,
                        state = TRANSLATED,
                        source = OVERRIDE,
                    )
                    // removal of override, revert back to a machine translation
                    nameOverride != null
                        && nameOverride.fieldValue.isNullOrBlank()
                        && existingTranslation?.nameTranslation != null -> Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:${updatedProduct.name}",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                    existingTranslation?.nameTranslation != null
                        && existingTranslation.nameTranslation.source == OVERRIDE -> existingTranslation.nameTranslation
                    else -> Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:${updatedProduct.name}",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                }
                val descriptionTranslation = when {
                    descriptionOverride != null && !descriptionOverride.fieldValue.isNullOrBlank() -> Translation(
                        text = descriptionOverride.fieldValue!!,
                        state = TRANSLATED,
                        source = OVERRIDE,
                    )
                    // removal of override, reset to machine translation
                    descriptionOverride != null
                        && descriptionOverride.fieldValue.isNullOrBlank()
                        && existingTranslation?.descriptionTranslation != null -> Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:${updatedProduct.description}",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                    existingTranslation?.descriptionTranslation != null
                        && existingTranslation.descriptionTranslation?.source == OVERRIDE
                    -> existingTranslation.descriptionTranslation
                    else -> Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:${updatedProduct.description}",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                }
                val shortDescriptionTranslation = when {
                    shortDescriptionOverride != null &&
                        !shortDescriptionOverride.fieldValue.isNullOrBlank() -> Translation(
                        text = shortDescriptionOverride.fieldValue!!,
                        state = TRANSLATED,
                        source = OVERRIDE,
                    )
                    // removal of override, reset to machine translation
                    shortDescriptionOverride != null
                        && shortDescriptionOverride.fieldValue.isNullOrBlank()
                        && existingTranslation?.shortDescriptionTranslation != null -> {
                        val languageCode = locale.language.getLanguageCodeForAmazonTranslate()
                        val newText = "$languageCode:${updatedProduct.extraDataForCatalogSync?.shortDescription}"
                        Translation(
                            text = newText,
                            state = TRANSLATED,
                            source = GPT4O_2408,
                        )
                    }
                    existingTranslation?.shortDescriptionTranslation != null
                        && existingTranslation.shortDescriptionTranslation?.source == OVERRIDE
                    -> existingTranslation.shortDescriptionTranslation
                    else -> {
                        val languageCode = locale.language.getLanguageCodeForAmazonTranslate()
                        val newText = "$languageCode:${updatedProduct.extraDataForCatalogSync?.shortDescription}"
                        Translation(
                            text = newText,
                            state = TRANSLATED,
                            source = GPT4O_2408,
                        )
                    }
                }

                if (existingTranslation != null) {
                    serviceEventFixture.updateProductTranslation(productToken, locale) { ev ->
                        ev.copy(
                            nameTranslation = nameTranslation,
                            descriptionTranslation = descriptionTranslation,
                            shortDescriptionTranslation = shortDescriptionTranslation,
                        )
                    }
                } else {
                    serviceEventFixture.createProductTranslation(
                        productToken = productToken,
                        brandToken = brandToken,
                        localeKey = locale,
                        nameTranslation = nameTranslation,
                        descriptionTranslation = descriptionTranslation,
                        shortDescriptionTranslation = shortDescriptionTranslation,
                    )
                }
            }
        }

        if (updateMask.contains(BrandProductUpdate::lifecycleState) &&
            existingProduct.lifecycleState != updatedProduct.lifecycleState
        ) {
            serviceEventFixture.triggerProductLifecycleChange(
                brandToken = existingProduct.brandToken,
                productToken = productToken,
                isCustomProduct = updatedProduct.custom,
                lifecycleState = updatedProduct.lifecycleState,
                actionUserContext = ActionUserContext(
                    productCreatedSourceUserToken = source?.createdByUserToken?.toValidatedToken(),
                    currentSessionData = ActionUserContext.SessionData(
                        userToken = source?.createdByUserToken?.toValidatedToken(),
                        impersonatorUserToken = null,
                        editingAsBrandToken = null,
                    ),
                ),
            )
        }

        serviceEventFixture.maybeTriggerProductFirstPurchasableAt(productToken)

        return updatedProduct
    }

    private fun applyProductCustomizationUpdates(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        customizations: List<ProductCustomization>,
    ) {
        val submittedCustomizationTokens = customizations.mapNotNullTo(mutableSetOf()) { customization ->
            customization.token?.toToken<PRODUCT_CUSTOMIZATION>()
        }
        val existingCustomizations = serviceEventFixture.getProductCustomizationsByProduct(productToken)
        val shouldReorderCustomizations = existingCustomizations
            .filter { it.active }
            .all { it.token in submittedCustomizationTokens }
        var nextNewCustomizationOrderIndex = (existingCustomizations.mapNotNull { it.orderIndex }.maxOrNull() ?: -1) + 1
        val requestedTokensInOrder = mutableListOf<Token<PRODUCT_CUSTOMIZATION>>()

        for (submittedCustomization in customizations) {
            if (submittedCustomization.token != null) {
                val customizationToken = submittedCustomization.token!!.toToken<PRODUCT_CUSTOMIZATION>()
                requestedTokensInOrder.add(customizationToken)
                serviceEventFixture.updateProductCustomization(
                    token = customizationToken,
                ) { existingCustomization ->
                    val effectiveType = submittedCustomization.type ?: existingCustomization.type
                    val resolvedAllowedValues = when {
                        existingCustomization.type == CustomizationType.LIST &&
                            effectiveType != CustomizationType.LIST ->
                            existingCustomization.allowedValues.orEmpty().map { allowedValue ->
                                if (allowedValue.active) {
                                    allowedValue.copy(active = false)
                                } else {
                                    allowedValue
                                }
                            }
                        effectiveType == CustomizationType.LIST ||
                            existingCustomization.type == CustomizationType.LIST ->
                            submittedCustomization.allowedValues.toAllowedValueEvents(
                                existingAllowedValues = existingCustomization.allowedValues.orEmpty(),
                            )
                        else -> existingCustomization.allowedValues
                    }
                    existingCustomization.copy(
                        type = effectiveType,
                        required = submittedCustomization.required ?: existingCustomization.required,
                        minOrderQuantity = submittedCustomization.minOrderQuantity
                            ?.let { InventoryQuantity.Quantity(it) }
                            ?: existingCustomization.minOrderQuantity,
                        instructions = submittedCustomization.instructions
                            ?: existingCustomization.instructions,
                        retailerInputMaxChars = submittedCustomization.retailerInputMaxChars
                            ?: existingCustomization.retailerInputMaxChars,
                        active = submittedCustomization.active ?: existingCustomization.active,
                        additionalChargeAmount = replaceAdditionalChargeAmounts(
                            existingCustomization = existingCustomization,
                            submittedCharges = submittedCustomization.additionalCharges,
                        ),
                        fieldName = submittedCustomization.fieldName ?: existingCustomization.fieldName,
                        allowedValues = resolvedAllowedValues,
                        version = existingCustomization.version + 1,
                    )
                }
            } else {
                val createdCustomization = serviceEventFixture.createProductCustomization(
                    productToken = productToken,
                    brandToken = brandToken,
                    type = submittedCustomization.type ?: CustomizationType.TEXT,
                    required = submittedCustomization.required ?: false,
                    minOrderQuantity = submittedCustomization.minOrderQuantity
                        ?.let { InventoryQuantity.Quantity(it) }
                        ?: Quantity.Zero,
                    instructions = submittedCustomization.instructions ?: "",
                    retailerInputMaxChars = submittedCustomization.retailerInputMaxChars ?: 255L,
                    active = submittedCustomization.active ?: true,
                    localizedData = listOf(),
                    additionalChargeAmount = submittedCustomization.additionalCharges.map {
                        it.toAdditionalChargeAmount()
                    },
                    fieldName = submittedCustomization.fieldName,
                    allowedValues = submittedCustomization.allowedValues.toAllowedValueEvents(),
                    orderIndex = nextNewCustomizationOrderIndex++,
                )
                submittedCustomizationTokens.add(createdCustomization.token)
                requestedTokensInOrder.add(createdCustomization.token)
            }
        }
        if (shouldReorderCustomizations) {
            val requestedTokenSet = requestedTokensInOrder.toSet()
            val deactivatedCustomizationTokens = existingCustomizations.asSequence()
                .filter { it.token !in requestedTokenSet }
                .sortedWith(compareBy(nullsLast()) { it.orderIndex })
                .map { it.token }
                .toList()
            val customizationTokensInOrder = requestedTokensInOrder.distinct() + deactivatedCustomizationTokens
            val customizationsByToken = serviceEventFixture.getProductCustomizationsByProduct(productToken)
                .associateBy { it.token }
            for ((orderIndex, customizationToken) in customizationTokensInOrder.withIndex()) {
                val customization = customizationsByToken.getValue(customizationToken)
                if (customization.orderIndex != orderIndex) {
                    serviceEventFixture.updateProductCustomization(customizationToken) { existingCustomization ->
                        existingCustomization.copy(
                            orderIndex = orderIndex,
                            version = existingCustomization.version + 1,
                        )
                    }
                }
            }
        }
        for (existingCustomization in existingCustomizations) {
            if (
                existingCustomization.token !in submittedCustomizationTokens &&
                existingCustomization.active &&
                existingCustomization.type != CustomizationType.IMAGE
            ) {
                serviceEventFixture.updateProductCustomization(existingCustomization.token) { customization ->
                    customization.copy(
                        active = false,
                        version = customization.version + 1,
                    )
                }
            }
        }
    }

    private fun replaceAdditionalChargeAmounts(
        existingCustomization: ProductCustomizationEvent,
        submittedCharges: List<ProductCustomizationAdditionalCharge>,
    ): List<ProductCustomizationEvent.AdditionalChargeAmount> {
        val submittedChargeAmounts = submittedCharges.map { it.toAdditionalChargeAmount() }
        val submittedGeoConstraints = submittedChargeAmounts.mapToSet { chargeAmount ->
            Pair(chargeAmount.country, chargeAmount.countryGroup)
        }
        val softDeletedChargeAmounts = existingCustomization.additionalChargeAmount.asSequence()
            .filter { Pair(it.country, it.countryGroup) !in submittedGeoConstraints }
            .map { it.copy(deleted = true) }
            .toList()
        return submittedChargeAmounts + softDeletedChargeAmounts
    }

    private fun updateExistingProductOption(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        option: BrandProductOptionUpdate,
        updatedProduct: ProductEvent,
    ) {
        val optionUpdateMask = FieldMaskTree.Companion.create<BrandProductOptionUpdate>(option.updateMask)

        serviceEventFixture.updateProductOption(option.token!!.toValidatedToken()) { ev ->
            val optionToken = option.token!!.toValidatedToken<TokenType.PRODUCT_OPTION>()
            ev
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::brandCode)) {
                    copy(brandCode = option.brandCode)
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::gtin)) {
                    copy(globalTradeItemNumber = option.gtin?.let { GlobalTradeItemNumber.Companion.createOrThrow(it) })
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::lifecycleState)) {
                    copy(lifecycleState = option.lifecycleState ?: Product.LifecycleState.PUBLISHED)
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::state)) {
                    copy(state = option.state ?: Product.State.FOR_SALE)
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::expectedShipDate)) {
                    copy(expectedShipDate = option.expectedShipDate?.toDateTime()?.setTimeForPreorderDates())
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::expectedShipWindowDays)) {
                    copy(expectedShipWindowDays = option.expectedShipWindowDays?.toInt())
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::orderabilityType)) {
                    copy(orderabilityType = option.orderabilityType)
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::stopSellingAt)) {
                    copy(
                        physicalMeasurements = option.measurements ?: Measurements(),
                        caseMeasurements = option.caseMeasurements,
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: createProductOptionExtraData(option))
                            .copy(stopSellingAt = option.stopSellingAt?.toDateTime()?.setTimeForPreorderDates()),
                    )
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::tariffCode)) {
                    copy(tariffCode = option.tariffCode)
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::measurements) && option.measurements != null) {
                    copy(
                        physicalMeasurements = option.measurements,
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: createProductOptionExtraData(option))
                            .copy(physicalMeasurements = option.measurements!!),
                    )
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::backorderedUntilDate)) {
                    copy(
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: createProductOptionExtraData(option))
                            .copy(backorderedUntilDate = option.backorderedUntilDate?.toDateTime()),
                    )
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::caseMeasurements) && option.caseMeasurements != null) {
                    copy(
                        caseMeasurements = option.caseMeasurements,
                        extraDataForCatalogSync = (extraDataForCatalogSync ?: createProductOptionExtraData(option))
                            .copy(caseMeasurements = option.caseMeasurements),
                    )
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::prices)) {
                    val newPricesGeoConstraints = option.prices.mapNotNullToSet { it.getPriceGeoConstraint() }
                    val deletedPrices = prices.filter { it.getPriceGeoConstraint() !in newPricesGeoConstraints }

                    copy(
                        prices = option.prices.filter { it.getPriceGeoConstraint() in newPricesGeoConstraints },
                        deletedPrices = deletedPrices,
                    )
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::images)) {
                    val (newImages, existingImages) = option.images.partition { it.token == null }
                    val createdImages = testProductImageCreator.createImagesForProductOption(
                        brandToken = brandToken,
                        productOptionToken = optionToken,
                        images = newImages,
                    )
                    copy(images = (createdImages + existingImages).sortedBy { it.sequence })
                }
                .runIf(optionUpdateMask.contains(BrandProductOptionUpdate::variations)) {
                    copy(
                        productVariations = option.variations.map { v ->
                            ProductOptionEvent.ProductVariation(
                                name = v.name!!,
                                value = v.value_!!,
                            )
                        },
                    )
                }
                .copy(hasTesters = updatedProduct.testerPrices.isNotEmpty())
                .sanitizeOptionStates()
        }

        // Not strictly correct if there are committed units, but this should be close enough for 90% of tests.
        // Only updating if null means you can't ever set it to untracked. This is consistent with what ProductManager
        // does and presumably is part of why we have separate inventory APIs you're supposed to use instead.
        if (optionUpdateMask.contains(BrandProductOptionUpdate::availableUnits) &&
            option.availableUnits != null
        ) {
            serviceEventFixture.resetOnHandInventory(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = option.token!!.toValidatedToken<TokenType.PRODUCT_OPTION>(),
                onHandQuantity = InventoryQuantity.fromNullableLong(option.availableUnits),
            )
        }
    }

    private fun updateVariationMap(productToken: Token<PRODUCT>, variationMap: ProductVariationMap) {
        serviceEventFixture.updateProductVariationMap(productToken) { event ->
            event.copy(
                entries = variationMap.entries.map { entry ->
                    val sourceValues = entry.entryValues.ifEmpty {
                        entry.values.map { ProductVariationMap.Entry.Value(value_ = it) }
                    }
                    ProductVariationMapEvent.Entry(
                        name = entry.name!!,
                        type = entry.type ?: ProductVariationType.estimateFromName(entry.name!!),
                        values = sourceValues.withIndex().map { (valIdx, value) ->
                            ProductVariationMapEvent.Value(
                                value = value.value_!!,
                                orderIndex = valIdx,
                                images = value.image?.let { listOf(it) } ?: listOf(),
                            )
                        },
                    )
                },
            )
        }
    }

    private fun updateAttributes(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        attributes: List<ProductTaxonomyAttributeValues>,
    ) {
        val existingEvents = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productToken)
            .associateBy { ProductAttributeValueKey.fromEvent(it) }
        val flattenedAttributeValues = attributes.flatMapToSet { attr ->
            InternalProductTaxonomyAttributeValue.fromProto(attr)
        }.associateBy { ProductAttributeValueKey.fromInternalProductTaxonomyAttributeValue(it) }

        // Delete attributes not present in the new list
        deleteMissingAttributeValues(existingEvents, flattenedAttributeValues, productToken)

        // Create new attributes
        createAttributeValues(existingEvents, flattenedAttributeValues, productToken, brandToken)

        // TODO: Update existing attributes if needed
    }

    private fun updateProductInformation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        productInformation: List<ProductInformation>,
    ) {
        val existingEventsByFieldName = serviceEventFixture.getProductInformationForProduct(productToken)
            .associateBy { it.fieldName }
        productInformation
            .filter { it.fieldName != null }
            .forEach { info ->
                val fieldName = info.fieldName!!
                val fieldContent = info.fieldContent!!
                if (existingEventsByFieldName.containsKey(fieldName)) {
                    serviceEventFixture.updateProductInformation(
                        productToken = productToken,
                        fieldName = fieldName,
                    ) { event -> event.copy(fieldContent = fieldContent) }
                } else {
                    serviceEventFixture.createProductInformation(
                        productToken = productToken,
                        brandToken = brandToken,
                        fieldName = fieldName,
                        fieldContent = fieldContent,
                    )
                }
            }
    }

    private fun createProductOptionExtraData(
        option: BrandProductOptionUpdate,
    ):
        ProductOptionEvent.ExtraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
        createdAt = clock.currentDateTime(),
        brandAvailability = IN_STOCK,
        // todo(felipe.oliveira): remove this after the PR that adds these fields to the top-level ProductOptionEvent
        //  is deployed across all services.
        physicalMeasurements = option.measurements ?: Measurements(),
        caseMeasurements = option.caseMeasurements,
    )

    private fun deleteMissingAttributeValues(
        existingEvents: Map<ProductAttributeValueKey, ProductTaxonomyAttributeValueEvent>,
        attributeValues: Map<ProductAttributeValueKey, InternalProductTaxonomyAttributeValue>,
        productToken: Token<PRODUCT>,
    ) {
        existingEvents
            .filter { (key, _) -> key !in attributeValues }
            .forEach { (_, toDelete) ->
                serviceEventFixture.updateProductTaxonomyAttributeValue(
                    productToken = productToken,
                    taxonomyAttributeToken = toDelete.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = toDelete.taxonomyAttributeValueToken,
                ) {
                    it.copy(deleted = true)
                }
            }
    }

    private fun createAttributeValues(
        existingEvents: Map<ProductAttributeValueKey, ProductTaxonomyAttributeValueEvent>,
        attributeValues: Map<ProductAttributeValueKey, InternalProductTaxonomyAttributeValue>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ) {
        attributeValues
            .filter { (key, _) -> key !in existingEvents }
            .forEach { (_, productAttribute) ->
                serviceEventFixture.createProductTaxonomyAttributeValue(
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = productAttribute.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = productAttribute.taxonomyAttributeValueToken,
                    intValue = productAttribute.intValue,
                    strValue = productAttribute.strValue,
                )
            }
    }

    private data class InternalProductTaxonomyAttributeValue(
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        val intValue: Long?,
        val strValue: String?,
    ) {
        companion object {
            fun fromProto(
                proto: ProductTaxonomyAttributeValues,
            ): Set<InternalProductTaxonomyAttributeValue> {
                return proto.values.mapToSet { value ->
                    InternalProductTaxonomyAttributeValue(
                        taxonomyAttributeToken = proto.attribute!!.token!!.toToken(),
                        taxonomyAttributeValueToken = value.token?.toToken(),
                        intValue = value.intValue,
                        strValue = value.strValue,
                    )
                }
            }
        }
    }

    private data class ProductAttributeValueKey(
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    ) {
        companion object {
            fun fromEvent(event: ProductTaxonomyAttributeValueEvent): ProductAttributeValueKey {
                return ProductAttributeValueKey(
                    taxonomyAttributeToken = event.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
                )
            }

            fun fromInternalProductTaxonomyAttributeValue(
                proto: InternalProductTaxonomyAttributeValue,
            ): ProductAttributeValueKey {
                return ProductAttributeValueKey(
                    taxonomyAttributeToken = proto.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = proto.taxonomyAttributeValueToken,
                )
            }
        }
    }
}

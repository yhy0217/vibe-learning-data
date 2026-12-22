package com.faire.catalogs.test

import com.faire.address.Country
import com.faire.api.common.toValidatedToken
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.client.fake.MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductInformationEvent
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.calculatedSaleState
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCreation
import com.faire.catalogs.products.createProductCreationSource
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.createProductOptionCreationSource
import com.faire.catalogs.products.createProductOrderabilityCounts
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentStrategy
import com.faire.catalogs.products.maybeTriggerProductFirstPurchasableAt
import com.faire.catalogs.products.taxonomy.createProductInformation
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.triggerProductLifecycleChange
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.protos.combine
import com.faire.core.protos.estimateFromName
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.isPreorder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.Clock
import com.faire.images.selectPrimaryImage
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource.GPT4O_2408
import com.faire.localization.TranslationSource.OVERRIDE
import com.faire.localization.TranslationSource.USER
import com.faire.localization.getLanguageCodeForAmazonTranslate
import com.faire.product.CustomMerchandisingTypeProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.setTimeForPreorderDates
import com.faire.product.toProductPriceCountryGroup
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.NonResellableReason
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TranslationOverride
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import org.joda.time.Days

/**
 * Provides a [ProductBuilder] that creates products by replicating the data via service events through
 * [ServiceEventFixture].
 *
 * This class is intended to be a _bare-minimum_ 1:1 fake for real product creation logic. It will _not_ compute states,
 * it takes the provided values from the builder and places them 1:1 into events. Tests utilzing this builder are
 * expected to place the builder into a good terminal state _before_ calling [build].
 *
 * ## Updates for created products
 *
 * The recommended path for updating products in tests is to leverage [updateProduct] to update
 * products or other events. These events should map to the expected events from the `catalogs` service.
 */
class ReplicationBasedProductBuilder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val productLoader: ConstructedProductLoader,
    private val productImageCreator: TestProductImageCreator,
    private val mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer:
    MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer,
    private val tokenGenerator: StatefulFakeTokenGenerator,
    private val categoryTreeNodeProductEventEmitter: CategoryTreeNodeProductEventEmitter,
    private val customMerchandisingTypeProductBuilder: CustomMerchandisingTypeProductBuilder,
    private val clock: Clock,
    private val productOptionCreator: ReplicationBasedProductOptionCreator,
    private val settings: Settings,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) : ProductBuilder() {

    // This class needs to be used via a provider.
    private var dirtyInstance = false

    private var nonReturnableReason: NonReturnableReason? = null

    private var nonResellableReason: NonResellableReason? = null

    override fun setNonReturnableReason(nonReturnableReason: NonReturnableReason?): ProductBuilder {
        this.nonReturnableReason = nonReturnableReason
        return this
    }

    override fun setNonResellableReason(nonResellableReason: NonResellableReason?): ProductBuilder {
        this.nonResellableReason = nonResellableReason
        return this
    }

    override fun build(brandToken: Token<BRAND>): Product {
        check(!dirtyInstance) { "This class needs to be injected via a provider!" }
        dirtyInstance = true

        if (this.preorderable) {
            maybeEditOptionsPreorderable()
        }

        val productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT)

        val draftProduct = setupAndValidateDraftProduct(brandToken).run {
            if (merchandisingType == Product.MerchandisingType.CUSTOM) {
                customMerchandisingTypeProductBuilder.build(toBrandProductUpdate())
            } else {
                toBrandProductUpdate()
            }
        }

        val productEvent = createProduct(brandToken, productToken, draftProduct)

        serviceEventFixture.createProductCreation(
            productToken = productToken,
            brandToken = brandToken,
            createdAt = clock.currentDateTime(),
            source = ProductCreationSource(
                createdBy = creationSource.createdBy,
                createdByUserToken = creationSource.createdByUserToken,
                createdWith = creationSource.createdWith,
                createdWithApiPartnerToken = creationSource.createdWithApiPartnerToken,
            ),
        )

        serviceEventFixture.createProductCreationSource(
            brandToken = brandToken,
            productToken = productToken,
            createdBy = creationSource.createdBy,
            createdWith = creationSource.createdWith,
            createdByUserToken = creationSource.createdByUserToken,
            createdWithApiPartnerToken = creationSource.createdWithApiPartnerToken,
        )

        if (productVariationMap != null) {
            createProductVariationMap(brandToken, productToken, productVariationMap!!)
        }
        val productOptionEvents = createProductOptions(brandToken, productToken, draftProduct)
        if (fulfillmentStrategy != null) {
            for (option in productOptionEvents) {
                serviceEventFixture.createProductOptionFulfillmentStrategy(
                    productOptionToken = option.token,
                    fulfillmentStrategy = fulfillmentStrategy!!,
                )
            }
        }
        createCustomizations(brandToken, productToken, draftProduct)
        if (productInformation.isNotEmpty()) {
            createProductInformation(brandToken, productToken, draftProduct)
        }
        if (productAttributeValues.isNotEmpty()) {
            createProductAttributeValues(brandToken, productToken, draftProduct)
        }

        createNameAndDescriptionLocalizedData(brandToken, draftProduct, productEvent)

        // Must be called after creating the product and product options.
        triggerProductLifecycleChange(brandToken, productEvent)

        triggerCategoryTreeNodeProductEvents(productEvent)

        serviceEventFixture.maybeTriggerProductFirstPurchasableAt(productToken)

        triggerProductOrderabilityCountsEvent(productEvent, draftProduct)

        return productLoader.loadProduct(productToken)
    }

    private fun createProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        draftProduct: BrandProductUpdate,
    ): ProductEvent {
        // In creating a product, we create images _before_ creating the product.
        val images = productImageCreator.createImagesForProduct(brandToken, productToken, images)

        val optionShippingWindows = draftProduct.options.mapNotNull { it.getExpectedShippingWindow() }
        val combinedShippingWindow = if (optionShippingWindows.isNotEmpty()) {
            optionShippingWindows.combine()
        } else {
            null
        }

        val productEvent = serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            name = draftProduct.name ?: name,
            createdAt = clock.currentDateTime(),
            lifecycleState = lifecycleState ?: draftProduct.lifecycleState ?: PUBLISHED,
            saleState = draftProduct.state ?: draftProduct.calculatedSaleState(),
            isPreorderable = productOptions.any { it.isPreorder() },
            isCustom = draftProduct.custom ?: (draftProduct.merchandisingType == Product.MerchandisingType.CUSTOM),
            score = newScore ?: 0L,
            makerBestSeller = draftProduct.makerBestSeller == true,
            taxonomyTypeToken = draftProduct.taxonomyType?.token?.toToken(),
            shortDescription = draftProduct.shortDescription,
            description = draftProduct.description,
            madeInCountry = draftProduct.madeInCountry?.let { Country.fromIsoCode(it) },
            hasActiveCustomizations = draftProduct.customizations.any { it.active == true },
            backorderedUntilDate = draftProduct.backorderedUntilDate?.toDateTime(),
            expectedShipDate = combinedShippingWindow?.start?.setTimeForPreorderDates(),
            expectedShipWindowDays = combinedShippingWindow?.let { window ->
                Days.daysBetween(window.start, window.end).days
            },
            minOrderQuantity = draftProduct.getMinOrderQuantity(),
            perStyleMinOrderQuantity = draftProduct.perStyleMinOrderQuantity?.let { InventoryQuantity.Quantity(it) }
                ?: Quantity.Zero,
            unitMultiplier = draftProduct.unitMultiplier ?: 1,
            allowSalesWhenOutOfStock = draftProduct.allowSalesWhenOutOfStock == true,
            testerPrices = draftProduct.testerPrices.map { it.toTesterPrice() },
            testerPriceCents = draftProduct.testerPrices.singleOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
                ?.testerPrice
                ?.amountCents,

            orderByDate = draftProduct.orderByDate?.toDateTime(),

            images = images,
            bestImage = images.selectPrimaryImage(),

            idempotenceToken = draftProduct.idempotenceToken,
            merchandisingType = draftProduct.merchandisingType ?: Product.MerchandisingType.REGULAR,
            customizations = draftProduct.customizations.map { it.toProductEvent() },

            nonReturnableReason = nonReturnableReason,
            nonResellableReason = nonResellableReason,
        )

        return productEvent
    }

    private fun createProductVariationMap(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productVariationMap: ProductVariationMap,
    ): ProductVariationMapEvent {
        val productVersion = 0L

        val brandCatalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
        setupVariationMapLocalizedDataMock(brandCatalogLocaleKey, productToken, productVersion, productVariationMap)

        return serviceEventFixture.createProductVariationMap(
            productToken = productToken,
            brandToken = brandToken,
            version = productVersion,
            entries = productVariationMap.entries.map { entry ->
                ProductVariationMapEvent.Entry(
                    name = entry.name!!,
                    type = entry.type ?: ProductVariationType.estimateFromName(entry.name!!),
                    values = entry.entryValues.withIndex().map { (valIdx, value) ->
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

    private fun setupVariationMapLocalizedDataMock(
        brandCatalogLocaleKey: LocaleKey?,
        productToken: Token<PRODUCT>,
        productVersion: Long,
        productVariationMap: ProductVariationMap,
    ) {
        // Always ensure we have values for the brand's locale.
        val supportedLocales = settings.get(LocalizationSetting.SUPPORTED_LOCALES) + setOfNotNull(brandCatalogLocaleKey)

        // For the brand's catalog locale, there's no prefix as it's the 'value'. The prefix denotes it was
        // translated.
        fun LocaleKey.getLocalePrefix(): String = if (this == brandCatalogLocaleKey) {
            ""
        } else {
            "${language.getLanguageCodeForAmazonTranslate()}:"
        }

        // For the brand's catalog locale, we assume the user provided the values.
        fun LocaleKey.getTranslationSource(): InternalGetProductVariationLocalizedDataResponse.Translation.Source =
            if (this == brandCatalogLocaleKey) {
                InternalGetProductVariationLocalizedDataResponse.Translation.Source.USER
            } else {
                InternalGetProductVariationLocalizedDataResponse.Translation.Source.AMAZON
            }

        val localizedDataResponse = InternalGetProductVariationLocalizedDataResponse(
            productToken = productToken.id,
            version = productVersion,
            entries = productVariationMap.entries.map { entry ->
                InternalGetProductVariationLocalizedDataResponse.Entry(
                    name = entry.name,
                    translations = supportedLocales.map { locale ->
                        InternalGetProductVariationLocalizedDataResponse.Translation(
                            localeKey = locale.toProto(),
                            source = locale.getTranslationSource(),
                            state = InternalGetProductVariationLocalizedDataResponse.Translation.State.TRANSLATED,
                            text = "${locale.getLocalePrefix()}${entry.name}",
                        )
                    },
                    values = entry.entryValues.map { entryValue ->
                        InternalGetProductVariationLocalizedDataResponse.EntryValue(
                            value_ = entryValue.value_,
                            translations = supportedLocales.map { locale ->
                                InternalGetProductVariationLocalizedDataResponse.Translation(
                                    localeKey = locale.toProto(),
                                    source = locale.getTranslationSource(),
                                    state = InternalGetProductVariationLocalizedDataResponse.Translation.State.TRANSLATED,
                                    text = "${locale.getLocalePrefix()}${entryValue.value_}",
                                )
                            },
                        )
                    },
                )
            },
        )

        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
            .provideVariationMapLocalizedDataResponse(
                productToken = productToken,
                localizedData = localizedDataResponse,
                version = productVersion,
            )
    }

    private fun createProductOptions(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        draftProduct: BrandProductUpdate,
    ): List<ProductOptionEvent> {
        val options = draftProduct.options.map { option ->
            productOptionCreator.createProductOption(brandToken, productToken, option)
        }

        options.map { option ->
            serviceEventFixture.createProductOptionCreationSource(
                productOptionToken = option.token,
                createdBy = creationSource.createdBy,
                createdByUserToken = creationSource.createdByUserToken,
                createdWith = creationSource.createdWith,
                createdWithApiPartnerToken = creationSource.createdWithApiPartnerToken,
                brandToken = brandToken,
            )
        }

        return options
    }

    private fun triggerProductLifecycleChange(
        brandToken: Token<BRAND>,
        productEvent: ProductEvent,
    ) {
        serviceEventFixture.triggerProductLifecycleChange(
            brandToken = brandToken,
            productToken = productEvent.token,
            isCustomProduct = custom == true,
            lifecycleState = productEvent.lifecycleState,
            actionUserContext = ProductLifecycleStateChangeEvent.ActionUserContext(
                productCreatedSourceUserToken = creationSource.createdByUserToken,
                currentSessionData = ProductLifecycleStateChangeEvent.ActionUserContext.SessionData(
                    userToken = creationSource.createdByUserToken,
                    impersonatorUserToken = null,
                    editingAsBrandToken = null,
                ),
            ),
        )
    }

    private fun triggerCategoryTreeNodeProductEvents(
        productEvent: ProductEvent,
    ) {
        categoryTreeNodeProductEventEmitter.emitCategoryTreeNodeProductEventsForProduct(productEvent)
    }

    private fun triggerProductOrderabilityCountsEvent(
        productEvent: ProductEvent,
        draftProduct: BrandProductUpdate,
    ) {
        serviceEventFixture.createProductOrderabilityCounts(
            brandToken = productEvent.brandToken,
            productToken = productEvent.token,
            preorderableOptionsCount = draftProduct.options.count { it.isPreorder() }.toLong(),
            immediatelyOrderableOptionsCount = draftProduct.options.count { !it.isPreorder() }.toLong(),
        )
    }

    private fun createCustomizations(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        draftProduct: BrandProductUpdate,
    ): List<ProductCustomizationEvent> {
        val customizationEvents = draftProduct.customizations.mapIndexed { index, productCustomization ->
            val customizationToken = productCustomization.token?.toToken<PRODUCT_CUSTOMIZATION>()
                ?: tokenGenerator.generateToken(PRODUCT_CUSTOMIZATION)
            val customizationType = productCustomization.type ?: CustomizationType.TEXT
            val customizationRequired = productCustomization.required ?: false
            val minOrderQuantity = productCustomization.minOrderQuantity?.let { InventoryQuantity.Quantity(it) }
                ?: Quantity.Zero
            val customizationInstructions = productCustomization.instructions ?: ""
            val customizationRetailerInputMaxChars = productCustomization.retailerInputMaxChars ?: 255
            val customizationActive = productCustomization.active ?: true
            val customizationLocalizedData = listOf<ProductCustomizationEvent.LocalizedData>()
            val additionalCharges = productCustomization.additionalCharges.map { it.toAdditionalChargeAmount() }

            serviceEventFixture.createProductCustomization(
                token = customizationToken,
                productToken = productToken,
                brandToken = brandToken,
                type = customizationType,
                required = customizationRequired,
                minOrderQuantity = minOrderQuantity,
                instructions = customizationInstructions,
                retailerInputMaxChars = customizationRetailerInputMaxChars,
                active = customizationActive,
                localizedData = customizationLocalizedData,
                additionalChargeAmount = additionalCharges,
                fieldName = productCustomization.fieldName,
                acceptedFileTypes = productCustomization.acceptedFileTypes.ifEmpty { null },
                allowedValues = productCustomization.allowedValues.toAllowedValueEvents(),
                orderIndex = index,
            )
        }

        if (customizationEvents.isNotEmpty()) {
            // For some reason, we have customizations on the product event as well.
            serviceEventFixture.updateProduct(productToken = productToken) { event ->
                event.copy(
                    customizations = customizationEvents.map { it.toProductEvent() },
                )
            }
        }
        return customizationEvents
    }

    private fun createProductInformation(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        draftProduct: BrandProductUpdate,
    ): List<ProductInformationEvent> {
        return draftProduct.productInformation.map { information ->
            serviceEventFixture.createProductInformation(
                productToken = productToken,
                brandToken = brandToken,
                fieldName = information.fieldName!!,
                fieldContent = information.fieldContent!!,
                localizedData = listOf(),
            )
        }
    }

    private fun createNameAndDescriptionLocalizedData(
        brandToken: Token<BRAND>,
        draftProduct: BrandProductUpdate,
        productEvent: ProductEvent,
    ) {
        val (productLocaleOverride, remainingLocaleOverrides) =
            draftProduct.translationOverrides.partition { LocaleKey.fromProto(it.locale!!) == localeKey }
        val overridesByLocale = remainingLocaleOverrides.groupBy { LocaleKey.fromProto(it.locale!!) }
        createProductLocalizedData(brandToken, productEvent.token, productLocaleOverride)
        createOtherOverrides(brandToken, productEvent.token, overridesByLocale)
    }

    private fun createProductLocalizedData(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        translationOverrides: List<TranslationOverride>,
    ) {
        val nameOverride = translationOverrides.singleOrNull { it.fieldName == Product.TranslatableField.NAME.name }
        val descriptionOverride =
            translationOverrides.singleOrNull { it.fieldName == Product.TranslatableField.DESCRIPTION.name }
        val shortDescriptionOverride =
            translationOverrides.singleOrNull { it.fieldName == Product.TranslatableField.SHORT_DESCRIPTION.name }

        val nameTranslation = Translation(
            text = nameOverride?.fieldValue ?: name,
            state = TRANSLATED,
            source = if (nameOverride != null) OVERRIDE else USER,
        )

        val descriptionTranslation = when {
            descriptionOverride != null && !descriptionOverride.fieldValue.isNullOrBlank() ->
                Translation(
                    text = descriptionOverride.fieldValue!!,
                    state = TRANSLATED,
                    source = OVERRIDE,
                )
            description != null -> Translation(
                text = description!!,
                state = TRANSLATED,
                source = USER,
            )
            else -> null
        }
        val shortDescriptionTranslation = when {
            shortDescriptionOverride != null && !shortDescriptionOverride.fieldValue.isNullOrBlank() ->
                Translation(
                    text = shortDescriptionOverride.fieldValue!!,
                    state = TRANSLATED,
                    source = OVERRIDE,
                )
            shortDescription != null -> Translation(
                text = shortDescription!!,
                state = TRANSLATED,
                source = USER,
            )
            else -> null
        }

        serviceEventFixture.createProductTranslation(
            localeKey = localeKey,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = nameTranslation,
            descriptionTranslation = descriptionTranslation,
            shortDescriptionTranslation = shortDescriptionTranslation,
        )
    }

    private fun createOtherOverrides(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        translationOverrides: Map<LocaleKey, List<TranslationOverride>>,
    ) {
        for ((locale, overrides) in translationOverrides) {
            val nameOverride = overrides.singleOrNull { it.fieldName == Product.TranslatableField.NAME.name }
            val descriptionOverride =
                overrides.singleOrNull { it.fieldName == Product.TranslatableField.DESCRIPTION.name }
            val shortDescriptionOverride =
                overrides.singleOrNull { it.fieldName == Product.TranslatableField.SHORT_DESCRIPTION.name }

            val nameTranslation = when {
                nameOverride != null && !nameOverride.fieldValue.isNullOrBlank() -> Translation(
                    text = nameOverride.fieldValue!!,
                    state = TRANSLATED,
                    source = OVERRIDE,
                )
                else -> Translation(
                    text = "${locale.language.getLanguageCodeForAmazonTranslate()}:$name",
                    state = TRANSLATED,
                    source = GPT4O_2408,
                )
            }
            val descriptionTranslation = when {
                descriptionOverride != null && !descriptionOverride.fieldValue.isNullOrBlank() ->
                    Translation(
                        text = descriptionOverride.fieldValue!!,
                        state = TRANSLATED,
                        source = OVERRIDE,
                    )
                description != null ->
                    Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:$description",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                else -> null
            }
            val shortDescriptionTranslation = when {
                shortDescriptionOverride != null && !shortDescriptionOverride.fieldValue.isNullOrBlank() ->
                    Translation(
                        text = shortDescriptionOverride.fieldValue!!,
                        state = TRANSLATED,
                        source = OVERRIDE,
                    )
                shortDescription != null ->
                    Translation(
                        text = "${locale.language.getLanguageCodeForAmazonTranslate()}:$shortDescription",
                        state = TRANSLATED,
                        source = GPT4O_2408,
                    )
                else -> null
            }
            serviceEventFixture.createProductTranslation(
                localeKey = locale,
                productToken = productToken,
                brandToken = brandToken,
                nameTranslation = nameTranslation,
                descriptionTranslation = descriptionTranslation,
                shortDescriptionTranslation = shortDescriptionTranslation,
            )
        }
    }

    private fun createProductAttributeValues(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        draftProduct: BrandProductUpdate,
    ): List<ProductTaxonomyAttributeValueEvent> {
        return draftProduct.attributeValues.flatMap { productTaxonomyAttributeValues ->
            productTaxonomyAttributeValues.values.map { productTaxonomyAttributeValue ->
                serviceEventFixture.createProductTaxonomyAttributeValue(
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = productTaxonomyAttributeValues.attribute!!.token!!.toToken(),
                    taxonomyAttributeValueToken = productTaxonomyAttributeValue.token?.toToken(),
                    intValue = productTaxonomyAttributeValue.intValue,
                    strValue = productTaxonomyAttributeValue.strValue,
                )
            }
        }
    }

    /**
     * Provides a mechanism for loading db products to wire. Services that stores products can implement this interface
     * to return the entity from db, others can simply use the default implementation.
     */
    interface ConstructedProductLoader {
        fun loadProduct(productToken: Token<PRODUCT>): Product
    }

    /**
     * Individual services may choose to implement this if they need to join products to category tree nodes.
     *
     * If you don't need this, bind the default implementation in [NoopCategoryTreeNodeProductEventEmitter].
     */
    interface CategoryTreeNodeProductEventEmitter {
        fun emitCategoryTreeNodeProductEventsForProduct(
            product: ProductEvent,
        )
    }
}

fun ProductCustomizationAdditionalCharge.toAdditionalChargeAmount(): ProductCustomizationEvent.AdditionalChargeAmount {
    return ProductCustomizationEvent.AdditionalChargeAmount(
        country = geoConstraint!!.country?.let { Country.fromIsoCode(it) },
        countryGroup = geoConstraint!!.countryGroup?.toProductPriceCountryGroup(),
        chargeAmount = additionalCharge!!,
        deleted = false,
    )
}

fun ProductCustomizationEvent.AdditionalChargeAmount.toProductCustomizationAdditionalCharge():
    ProductCustomizationAdditionalCharge {
    return ProductCustomizationAdditionalCharge(
        geoConstraint = GeoConstraint(
            country = country?.iso3166alpha3,
            countryGroup = countryGroup?.toCountryGroup(),
        ),
        additionalCharge = chargeAmount,
    )
}

private fun ProductTesterPrice.toTesterPrice(): ProductEvent.TesterPrice {
    return ProductEvent.TesterPrice(
        country = geoConstraint?.country?.let { Country.fromIsoCode(it) },
        countryGroup = geoConstraint?.countryGroup,
        testerPrice = testerPrice!!,
        version = 0,
    )
}

private fun BrandProductUpdate.getMinOrderQuantity(): InventoryQuantity.Quantity {
    return if (minOrderQuantity != null && minOrderQuantity != 0L) {
        InventoryQuantity.Quantity(minOrderQuantity!!)
    } else {
        Quantity.Zero
    }
}

internal fun ProductCustomization.toProductEvent(): ProductEvent.Customization {
    return ProductEvent.Customization(
        token = token?.toValidatedToken()
            ?: Token.Companion.generate(),
        type = type ?: CustomizationType.TEXT,
        required = required == true,
        minOrderQuantity = minOrderQuantity ?: 0,
        additionalCharges = additionalCharges,
        active = active == true,
    )
}

internal fun ProductCustomizationEvent.toProductEvent(): ProductEvent.Customization {
    return ProductEvent.Customization(
        token = token,
        type = type,
        required = required,
        minOrderQuantity = minOrderQuantity.quantity,
        additionalCharges = additionalChargeAmount
            .filter { !it.deleted }
            .map { it.toProductCustomizationAdditionalCharge() },
        active = active,
    )
}

fun ProductCustomizationEvent.toProductCustomization(): ProductCustomization {
    return ProductCustomization(
        token = token.id,
        type = type,
        required = required,
        minOrderQuantity = minOrderQuantity.quantity,
        instructions = instructions,
        retailerInputMaxChars = retailerInputMaxChars,
        active = active,
        additionalCharges = additionalChargeAmount
            .filter { !it.deleted }
            .map { it.toProductCustomizationAdditionalCharge() },
        brandToken = brandToken.id,
        fieldName = fieldName,
        allowedValues = allowedValues.orEmpty()
            .filter { it.active }
            .sortedBy { it.orderIndex }
            .map { ProductCustomizationAllowedValue(token = it.token.id, value_ = it.value) },
    )
}

internal fun List<ProductCustomizationAllowedValue>.hasMeaningfulAllowedValueEntries(): Boolean =
    any { it.token != null || !it.value_.isNullOrBlank() }

internal fun List<ProductCustomizationAllowedValue>.toAllowedValueEvents(
    existingAllowedValues: List<ProductCustomizationEvent.AllowedValue> = listOf(),
): List<ProductCustomizationEvent.AllowedValue> {
    val meaningful = filter { allowedValue ->
        allowedValue.token != null || !allowedValue.value_.isNullOrBlank()
    }
    if (meaningful.isEmpty()) {
        return existingAllowedValues.map { existing ->
            if (existing.active) existing.copy(active = false) else existing
        }
    }

    val existingByToken = existingAllowedValues.associateBy { it.token }
    val processedTokens = mutableSetOf<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>()
    val updated = mutableListOf<ProductCustomizationEvent.AllowedValue>()

    for ((orderIndex, protoValue) in meaningful.withIndex()) {
        val tokenFromProto = protoValue.token?.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val existingByTokenMatch = tokenFromProto?.let { existingByToken[it] }

        if (existingByTokenMatch != null) {
            val valueText = protoValue.value_
            updated.add(
                existingByTokenMatch.copy(
                    value = valueText ?: existingByTokenMatch.value,
                    orderIndex = orderIndex,
                    active = true,
                ),
            )
            processedTokens.add(existingByTokenMatch.token)
            continue
        }

        val valueText = protoValue.value_
        if (valueText.isNullOrBlank()) {
            continue
        }

        val existingByValue = existingAllowedValues
            .asSequence()
            .filter { it.token !in processedTokens }
            .filter { it.value == valueText }
            .sortedByDescending { it.active }
            .firstOrNull()

        if (existingByValue != null) {
            updated.add(existingByValue.copy(orderIndex = orderIndex, active = true))
            processedTokens.add(existingByValue.token)
        } else {
            val newToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
            updated.add(
                ProductCustomizationEvent.AllowedValue(
                    token = newToken,
                    value = valueText,
                    orderIndex = orderIndex,
                    active = true,
                ),
            )
            processedTokens.add(newToken)
        }
    }

    val deactivated = existingAllowedValues
        .filter { it.token !in processedTokens }
        .map { existing -> if (existing.active) existing.copy(active = false) else existing }

    return updated + deactivated
}

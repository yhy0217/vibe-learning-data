@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.brand.updateBrand
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent.ActionUserContext
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.translator.TranslationCompletedEvent
import org.joda.time.DateTime

private val PRODUCT_EVENTS by eventIdentifier<Token<PRODUCT>, ProductEvent>()
private val PRODUCT_TRANSLATIONS by eventIdentifier<Pair<Token<PRODUCT>, LocaleKey>, ProductLocalizedDataEvent>()
private val PRODUCT_DYNAMO_TRANSLATION by eventIdentifier<Triple<String, LocalizableField, LocaleKey>, TranslationCompletedEvent>()
private val PRODUCT_LIFECYCLE_CHANGE_EVENTS by eventIdentifier<Token<PRODUCT>, ProductLifecycleStateChangeEvent>()

fun ServiceEventFixture.createProduct(
    brandToken: Token<BRAND> = tokenGenerator.generateToken(BRAND),
    productToken: Token<PRODUCT> = tokenGenerator.generateToken(PRODUCT),
    name: String = "Product $brandToken ${getEventCount(PRODUCT_EVENTS) + 1}",
    createdAt: DateTime = clock.currentDateTime(),
    lifecycleState: LifecycleState = LifecycleState.DRAFT,
    saleState: Product.State = Product.State.NOT_FOR_SALE,
    isPreorderable: Boolean = false,
    isCustom: Boolean = false,
    score: Long = 0L,
    makerBestSeller: Boolean = false,
    taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    shortDescription: String? = null,
    description: String? = null,
    machineTranslatedEnglishName: String? = name,
    machineTranslatedEnglishDescription: String? = description,
    madeInCountry: Country? = null,
    hasActiveCustomizations: Boolean = false,
    firstPurchasableAt: DateTime? = null,
    backorderedUntilDate: DateTime? = null,
    expectedShipDate: DateTime? = null,
    expectedShipWindowDays: Int? = null,
    minOrderQuantity: Quantity = Quantity.Zero,
    perStyleMinOrderQuantity: Quantity = Quantity.Zero,
    unitMultiplier: Long = 1,
    allowSalesWhenOutOfStock: Boolean = false,
    customizations: List<ProductEvent.Customization> = listOf(),
    testerPriceCents: Long? = null,
    testerPrices: List<ProductEvent.TesterPrice> = listOf(),

    nonReturnableReason: Product.NonReturnableReason? = null,
    ignoredNonReturnableReason: Product.NonReturnableReason? = null,
    nonResellableReason: Product.NonResellableReason? = null,

    keepActivePastOrderByDate: Boolean? = null,
    orderByDate: DateTime? = null,
    images: List<Image> = listOf(),
    bestImage: Image? = null,
    idempotenceToken: String? = productToken.id,
    merchandisingType: Product.MerchandisingType = Product.MerchandisingType.REGULAR,
): ProductEvent = createEvent(PRODUCT_EVENTS, productToken) {
    ProductEvent(
        token = productToken,
        version = 1L,
        lifecycleState = lifecycleState,
        state = saleState,
        createdAt = createdAt,
        brandToken = brandToken,
        preorderable = isPreorderable,
        bestImage = bestImage,
        score = score,
        makerBestSeller = makerBestSeller,
        taxonomyTypeToken = taxonomyTypeToken,
        name = name,
        nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        description = description,
        descriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
        machineTranslatedEnglishName = machineTranslatedEnglishName,
        machineTranslatedEnglishDescription = machineTranslatedEnglishDescription,
        madeInCountry = madeInCountry,
        hasActiveCustomizations = hasActiveCustomizations,
        firstPurchasableAt = firstPurchasableAt,
        backorderedUntilDate = backorderedUntilDate,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        minOrderQuantity = minOrderQuantity.quantity,
        perStyleMinOrderQuantity = perStyleMinOrderQuantity.quantity,
        unitMultiplier = unitMultiplier,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        customizations = customizations,
        testerPrices = testerPrices,
        nonReturnableReason = nonReturnableReason,
        custom = isCustom,
        merchandisingType = merchandisingType,
        images = images,
        extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(
            idempotenceToken = idempotenceToken,
            shortDescription = shortDescription,
            shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
            testerPriceCents = testerPriceCents,
            ignoredNonReturnableReason = ignoredNonReturnableReason,
            nonResellableReason = nonResellableReason,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
            orderByDate = orderByDate,
            deletedTesterPrices = listOf(),
        ),
    ).computeFields(clock.currentDateTime())
}

fun ServiceEventFixture.findProductEventByIdempotenceToken(
    brandToken: Token<BRAND>,
    idempotenceToken: String,
): ProductEvent? {
    return getEvents(PRODUCT_EVENTS).singleOrNull { event ->
        event.brandToken == brandToken &&
            event.extraDataForCatalogSync?.idempotenceToken == idempotenceToken
    }
}

fun ServiceEventFixture.createProduct(baseProductEvent: ProductEvent): ProductEvent {
    val productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT)
    val productEvent = baseProductEvent.copy(token = productToken)
    return createEvent(PRODUCT_EVENTS, productToken) { productEvent }
}

fun ServiceEventFixture.createProducts(
    productCreator0: (ProductEvent) -> ProductEvent,
    vararg productCreators: (ProductEvent) -> ProductEvent,
): List<ProductEvent> {
    val brandToken = tokenGenerator.generateToken<BRAND>(BRAND)

    val defaultEvent = ProductEvent(
        brandToken = brandToken,
        token = "p_dummy".toToken(),
        name = "dummy_name",
        nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        version = 0,
        createdAt = clock.currentDateTime(),
        lifecycleState = LifecycleState.DRAFT,
        state = Product.State.NOT_FOR_SALE,
        preorderable = false,
        custom = false,
        score = 0L,
        makerBestSeller = false,
        taxonomyTypeToken = null,
        description = null,
        descriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
        machineTranslatedEnglishName = "dummy_name",
        machineTranslatedEnglishDescription = null,
        madeInCountry = null,
        hasActiveCustomizations = false,
        firstPurchasableAt = null,
        backorderedUntilDate = null,
        expectedShipDate = null,
        expectedShipWindowDays = null,
        minOrderQuantity = Quantity.Zero.quantity,
        perStyleMinOrderQuantity = Quantity.Zero.quantity,
        unitMultiplier = 1,
        allowSalesWhenOutOfStock = false,
        customizations = listOf(),
        testerPrices = listOf(),
        nonReturnableReason = null,
        images = listOf(),
        bestImage = null,
        merchandisingType = Product.MerchandisingType.REGULAR,
        extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(
            idempotenceToken = null,
            shortDescription = null,
            shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
            testerPriceCents = null,
            ignoredNonReturnableReason = null,
            nonResellableReason = null,
            keepActivePastOrderByDate = null,
            orderByDate = null,
            deletedTesterPrices = listOf(),
        ),
    )

    fun withGenerateTokenAndName(providedFn: (ProductEvent) -> ProductEvent): (ProductEvent) -> ProductEvent {
        val productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT)
        val name = "Product $brandToken ${getEventCount(PRODUCT_EVENTS) + 1}"

        return { defaultEvent ->
            defaultEvent
                .copy(
                    token = productToken,
                    name = name,
                    machineTranslatedEnglishName = name,
                    extraDataForCatalogSync = defaultEvent.extraDataForCatalogSync!!.copy(
                        idempotenceToken = productToken.id,
                    ),
                )
                .run { providedFn(this) }
                .computeFields(clock.currentDateTime())
        }
    }

    val creators = listOf(productCreator0) + productCreators
    return createEvents(
        id = PRODUCT_EVENTS,
        defaultEvent = defaultEvent,
        keyExtractor = { token },
        eventProviders = creators.map { withGenerateTokenAndName(it) },
    )
}

fun ServiceEventFixture.updateProduct(
    productToken: Token<PRODUCT>,
    eventModifier: (productEvent: ProductEvent) -> ProductEvent,
): ProductEvent = updateEvent(PRODUCT_EVENTS, productToken) { ev ->
    eventModifier(ev).computeFields(clock.currentDateTime())
}

fun ServiceEventFixture.updateProductCountForBrand(
    productEvent: ProductEvent,
) {
    val productCount = getEvents(PRODUCT_EVENTS).count { event ->
        event.brandToken == productEvent.brandToken &&
            event.lifecycleState == PUBLISHED && event.state == FOR_SALE
    }

    updateBrand(productEvent.brandToken) {
        it.copy(activeProductsCount = productCount.toLong())
    }
}

fun ServiceEventFixture.getProductCount(): Int = getEventCount(PRODUCT_EVENTS)

fun ServiceEventFixture.singleProductOrNull(productToken: Token<PRODUCT>): ProductEvent? {
    return getEventOrNull(PRODUCT_EVENTS, productToken)?.copy(
        options = getProductOptionsByProduct(productToken),
    )
}

fun ServiceEventFixture.getProducts(brandToken: Token<BRAND>): List<ProductEvent> {
    return getEvents(PRODUCT_EVENTS)
        .filter { it.brandToken == brandToken }
        .toList()
}

fun ServiceEventFixture.getProductByName(brandToken: Token<BRAND>, productName: String): ProductEvent {
    return getProducts(brandToken).single { it.name == productName }
}

fun ServiceEventFixture.getOwningBrands(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, Token<BRAND>> {
    return getEvents(PRODUCT_EVENTS).asSequence()
        .filter { it.token in productTokens }
        .associate { it.token to it.brandToken }
}

fun ServiceEventFixture.singleProductTranslationOrNull(
    productToken: Token<PRODUCT>,
    localeKey: LocaleKey,
): ProductLocalizedDataEvent? {
    return getEventOrNull(PRODUCT_TRANSLATIONS, productToken to localeKey)
}

fun ServiceEventFixture.createProductTranslation(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    localeKey: LocaleKey = LocaleKey.ENGLISH,
    nameTranslation: Translation,
    descriptionTranslation: Translation? = null,
    shortDescriptionTranslation: Translation? = null,
): ProductLocalizedDataEvent = createEvent(PRODUCT_TRANSLATIONS, productToken to localeKey) {
    ProductLocalizedDataEvent(
        version = 0L,
        localeKey = localeKey,
        parentToken = productToken,
        brandToken = brandToken,
        nameTranslation = nameTranslation,
        descriptionTranslation = descriptionTranslation,
        shortDescriptionTranslation = shortDescriptionTranslation,
    )
}

fun ServiceEventFixture.createProductTranslations(
    vararg mappers: (event: ProductLocalizedDataEvent) -> ProductLocalizedDataEvent,
): List<ProductLocalizedDataEvent> {
    val events = mappers.map { mapper ->
        val event = ProductLocalizedDataEvent(
            version = 0L,
            localeKey = LocaleKey.ENGLISH,
            parentToken = "p_dummy".toToken(),
            brandToken = "b_dummy".toToken(),
            nameTranslation = Translation("foo", Translation.State.PENDING, TranslationSource.AMAZON),
            descriptionTranslation = null,
            shortDescriptionTranslation = null,
        )

        mapper(event)
    }

    return events.map { createEvent(PRODUCT_TRANSLATIONS, it.parentToken to it.localeKey) { it } }
}

/**
 * This replaces the TRANSLATIONS opt-in to @RunJobs for products when backend is not the source of truth for products.
 *
 * Call it directly from any test where otherwise you would have `@RunJobs(optInJobCategories = [TRANSLATIONS])` for
 * products.
 *
 * Either pass in the specific locale keys necessary, or pass in the results of
 * `settings.get(LocalizationSetting.SUPPORTED_LOCALES)`.
 */
fun ServiceEventFixture.translateAllProducts(localeKeys: Collection<LocaleKey>, brandCatalogLocale: LocaleKey? = null) {
    val products = getEvents(PRODUCT_EVENTS)
    for (product in products) {
        for (localeKey in localeKeys) {
            val brandToken = product.brandToken
            val productToken = product.token

            val localePrefix = localeKey.getLocalePrefix(brandCatalogLocale)
            createProductTranslation(
                productToken = productToken,
                brandToken = brandToken,
                localeKey = localeKey,
                nameTranslation = Translation(
                    text = product.name.let { "$localePrefix$it" },
                    state = Translation.State.TRANSLATED,
                    source = TranslationSource.GPT4O_2408,
                ),
                descriptionTranslation = product.description?.let { description ->
                    Translation(
                        text = "$localePrefix$description",
                        state = Translation.State.TRANSLATED,
                        source = TranslationSource.GPT4O_2408,
                    )
                },
                shortDescriptionTranslation = product.extraDataForCatalogSync?.shortDescription
                    ?.let { shortDescription ->
                        Translation(
                            text = "$localePrefix$shortDescription",
                            state = Translation.State.TRANSLATED,
                            source = TranslationSource.GPT4O_2408,
                        )
                    },
            )
        }
    }
}

fun ServiceEventFixture.updateProductTranslation(
    productToken: Token<PRODUCT>,
    localeKey: LocaleKey,
    eventModifier: (productEvent: ProductLocalizedDataEvent) -> ProductLocalizedDataEvent,
): ProductLocalizedDataEvent = updateEvent(PRODUCT_TRANSLATIONS, productToken to localeKey, eventModifier)

fun ServiceEventFixture.triggerProductLifecycleChange(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    isCustomProduct: Boolean,
    lifecycleState: LifecycleState = getEvent(PRODUCT_EVENTS, productToken).lifecycleState,
    actionUserContext: ActionUserContext = ActionUserContext(
        productCreatedSourceUserToken = null,
        currentSessionData = null,
    ),
): ProductLifecycleStateChangeEvent = createEvent(PRODUCT_LIFECYCLE_CHANGE_EVENTS, productToken) {
    ProductLifecycleStateChangeEvent(
        brandToken = brandToken,
        productToken = productToken,
        isCustomProduct = isCustomProduct,
        lifecycleState = lifecycleState,
        actionUserContext = actionUserContext,
    )
}

private fun ProductEvent.computeFields(now: DateTime): ProductEvent {
    return copy(
        firstPurchasableAt = firstPurchasableAt ?: if (state == FOR_SALE) now else null,
    )
}

fun ProductOptionEvent.addOrUpdatePrice(price: ProductOption.Price): ProductOptionEvent {
    val updatedPrices = prices.filter { it.getPriceGeoConstraint() != price.getPriceGeoConstraint() } + price

    return if (price.getPriceGeoConstraint() == USA_PRICE_GEOCONSTRAINT) {
        copy(
            prices = updatedPrices,
            wholesalePriceCents = price.wholesalePrice?.amountCents,
            retailPriceCents = price.retailPrice?.amountCents,
        )
    } else {
        copy(prices = updatedPrices)
    }
}

fun ServiceEventFixture.createDynamoProductNameTranslation(
    product: ProductEvent,
    locale: LocaleKey,
    text: String,
): TranslationCompletedEvent = createDynamoProductTranslation(
    product = product,
    field = LocalizableField.PRODUCTS__NAME,
    localizableStringIdentifier = product.nameLocalizableStringId!!,
    locale = locale,
    text = text,
)

fun ServiceEventFixture.createDynamoProductDescriptionTranslation(
    product: ProductEvent,
    locale: LocaleKey,
    text: String,
): TranslationCompletedEvent = createDynamoProductTranslation(
    product = product,
    field = LocalizableField.PRODUCTS__DESCRIPTION,
    localizableStringIdentifier = product.descriptionLocalizableStringId!!,
    locale = locale,
    text = text,
)

fun ServiceEventFixture.createDynamoProductShortDescriptionTranslation(
    product: ProductEvent,
    locale: LocaleKey,
    text: String,
): TranslationCompletedEvent = createDynamoProductTranslation(
    product = product,
    field = LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
    localizableStringIdentifier = product.extraDataForCatalogSync!!.shortDescriptionLocalizableStringId!!,
    locale = locale,
    text = text,
)

private fun ServiceEventFixture.createDynamoProductTranslation(
    product: ProductEvent,
    field: LocalizableField,
    localizableStringIdentifier: LocalizableStringIdentifier,
    locale: LocaleKey,
    text: String,
): TranslationCompletedEvent {
    return createEvent(PRODUCT_DYNAMO_TRANSLATION, Triple(product.token.id, field, locale)) {
        TranslationCompletedEvent(
            rootEntityId = product.token.id,
            field = field,
            locale = locale,
            translatedText = text,
            version = product.version,
            localizableStringId = localizableStringIdentifier,
        )
    }
}

fun ServiceEventFixture.updateProductDynamoTranslation(
    event: TranslationCompletedEvent,
    eventModifier: (translationEvent: TranslationCompletedEvent) -> TranslationCompletedEvent,
): TranslationCompletedEvent = updateEvent(PRODUCT_DYNAMO_TRANSLATION, Triple(event.rootEntityId, event.field, event.locale), eventModifier)

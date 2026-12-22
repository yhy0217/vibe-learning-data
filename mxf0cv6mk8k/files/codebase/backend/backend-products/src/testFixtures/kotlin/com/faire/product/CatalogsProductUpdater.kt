// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductUpdateSourceEvent
import com.faire.catalogs.products.createProductOptionTaxProfile
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.getProducts
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValues
import com.faire.catalogs.products.taxonomy.createProductTaxonomyChange
import com.faire.catalogs.products.taxonomy.createProductTaxonomyTypeSource
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.updateProductOptionTaxProfile
import com.faire.catalogs.products.updateProductVariationMap
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.RETAGGED_BY_BULK_IMPORT
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.data.ProductVariationType.COLOR
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val UPDATE_SOURCE_EVENTS by eventIdentifier<Token<PRODUCT>, ProductUpdateSourceEvent>()

/**
 * wraps interactions with catalogs for test in services that use the catalogs client
 */
@Singleton
class CatalogsProductUpdater @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun createProductTaxConfiguration(
        product: Product,
        reducedTaxRates: List<ReducedTaxRate>,
        countryTaxTreatment: ProductCountryTaxTreatment? = null,
    ) {
        val reducedTaxRateHash = ReducedTaxRate.hashReducedTaxRates(reducedTaxRates, countryTaxTreatment)
        transactor.callPrimary { session ->
            val existingDbProductTaxProfile = ProductTaxProfileQueries.singleOrNullByReducedRatesHash(
                session,
                reducedTaxRateHash,
            )
            if (existingDbProductTaxProfile == null) {
                DbProductTaxProfile.create(session, reducedTaxRates, countryTaxTreatment)
            }
        }
        for (option in product.options) {
            serviceEventFixture.createProductOptionTaxProfile(
                optionToken = option.token!!.toToken(),
                brandToken = product.brandToken!!.toToken(),
                reducedRatesHash = HashCode.fromBytes(reducedTaxRateHash).toString(),
            )
        }
    }

    /**
     * Updates a product by applying the given event modifier to the product event.
     * Also creates a ProductUpdateSourceEvent to track the source of the update.
     */
    fun updateProductBySource(
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
        eventModifier: (productEvent: ProductEvent) -> ProductEvent,
    ): ProductEvent {
        val productEvent = serviceEventFixture.updateProduct(productToken) { ev -> eventModifier(ev) }
        val updateEvent = ProductUpdateSourceEvent(
            productToken = productToken,
            source = source,
            updatedProductVersion = productEvent.version + 1,
            productUpdatedAt = clock.currentDateTime(),
            brandToken = productEvent.brandToken,
        )
        serviceEventFixture.createEvent(
            id = UPDATE_SOURCE_EVENTS,
            storeKey = productToken,
            eventProvider = { updateEvent },
        )
        return productEvent
    }

    fun clearTaxConfiguration(product: Product) {
        for (option in product.options) {
            serviceEventFixture.updateProductOptionTaxProfile(option.token!!.toToken()) { event ->
                event.copy(
                    reducedRatesSha256Hash = null,
                )
            }
        }
    }

    fun bulkUpdateProductTaxonomyType(
        brandToken: Token<BRAND>,
        products: Map<Token<PRODUCT>, Token<TAXONOMY_TYPE>>,
    ) {
        for ((productToken, newType) in products) {
            serviceEventFixture.createProductTaxonomyChange(
                brandToken = brandToken,
                productToken = productToken,
                oldTaxonomyTypeToken = serviceEventFixture.singleProductOrNull(productToken)?.taxonomyTypeToken,
                newTaxonomyTypeToken = newType,
                taxonomyTypeSourceStatus = RETAGGED_BY_BULK_IMPORT,
            )
            serviceEventFixture.createProductTaxonomyTypeSource(
                brandToken = brandToken,
                productToken = productToken,
                status = RETAGGED_BY_BULK_IMPORT,
            )
            serviceEventFixture.updateProduct(productToken) { event ->
                event.copy(
                    taxonomyTypeToken = newType,
                )
            }
        }
    }

    fun emitProductTaxonomyTypeChange(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        newType: Token<TAXONOMY_TYPE>?,
    ) {
        serviceEventFixture.createProductTaxonomyChange(
            brandToken = brandToken,
            productToken = productToken,
            oldTaxonomyTypeToken = null,
            newTaxonomyTypeToken = newType,
            taxonomyTypeSourceStatus = if (newType != null) {
                SPECIFIED_BY_BRAND
            } else {
                null
            },
        )
        if (newType != null) {
            serviceEventFixture.createProductTaxonomyTypeSource(
                brandToken = brandToken,
                productToken = productToken,
                status = SPECIFIED_BY_BRAND,
            )
        }
    }

    fun addImageToColorVariationValue(
        productToken: Token<PRODUCT>,
        colorValue: String,
        image: Image,
    ) {
        val previousMap = serviceEventFixture.singleVariationMap(productToken)
        val colorVariationEntry = previousMap.entries.single { it.type == COLOR }
        val entryValues = colorVariationEntry.values.map { entryValue ->
            val updatedImages = if (entryValue.value == colorValue) listOf(image) else entryValue.images
            entryValue.copy(images = updatedImages)
        }
        serviceEventFixture.updateProductVariationMap(
            productToken = productToken,
        ) { event ->
            event.copy(
                entries = event.entries.map { entry ->
                    if (entry.type == COLOR) {
                        entry.copy(values = entryValues)
                    } else {
                        entry
                    }
                },
            )
        }
    }

    fun clearAttributeValues(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ) {
        val events = attributeValues.map { productAttributeValues ->
            val taxonomyAttribute = productAttributeValues.attribute!!
            productAttributeValues.values.map { value ->
                ProductTaxonomyAttributeValueEvent(
                    version = 0L,
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = taxonomyAttribute.token!!.toToken(),
                    taxonomyAttributeValueToken = value.token?.toToken(),
                    intValue = value.intValue,
                    strValue = value.strValue,
                    deleted = true,
                    source = value.source ?: BRAND_TAG,
                )
            }
        }.flatten()
        serviceEventFixture.createProductTaxonomyAttributeValues(events)
    }

    /**
     * Updates product name and/or description and creates corresponding translations
     */
    fun updateProductTextFieldsAndCreateTranslations(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        newName: String = "",
        newDescription: String = "",
    ): ProductEvent {
        val updatedProductEvent = serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                name = newName.takeIf { it.isNotEmpty() } ?: event.name,
                description = newDescription.takeIf { it.isNotEmpty() } ?: event.description,
            )
        }
        serviceEventFixture.createProductTranslation(
            productToken = productToken,
            brandToken = updatedProductEvent.brandToken,
            localeKey = localeKey,
            nameTranslation = Translation(
                text = updatedProductEvent.name,
                state = Translation.State.TRANSLATED,
            ),
            descriptionTranslation = Translation(
                text = updatedProductEvent.description ?: "",
                state = Translation.State.TRANSLATED,
            ),
        )
        return updatedProductEvent
    }

    fun deleteAllProductsForBrand(brandToken: Token<BRAND>) {
        val products = serviceEventFixture.getProducts(brandToken)
        for (product in products) {
            serviceEventFixture.deleteProduct(
                brandToken = brandToken,
                productToken = product.token,
            )
        }
    }

    fun unpublishProductAndOptions(
        productToken: Token<PRODUCT>,
    ) {
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            )
        }
        val options = serviceEventFixture.getProductOptionsByProduct(productToken)
        for (option in options) {
            serviceEventFixture.updateProductOption(option.token) { event ->
                event.copy(
                    lifecycleState = Product.LifecycleState.UNPUBLISHED,
                )
            }
        }
    }
}

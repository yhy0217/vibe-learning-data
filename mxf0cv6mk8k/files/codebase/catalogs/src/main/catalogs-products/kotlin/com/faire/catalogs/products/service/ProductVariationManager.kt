package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.images.service.ImagesAccessor
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.products.service.VariationMapEntryValueAdditionClassifier
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap.Entry
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap.Entry.Value
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.containsDuplicates
import com.faire.common.encloseInQuotes
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.estimateFromName
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.normalized
import com.faire.core.protos.normalizedToSet
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.localization.TranslationSource
import com.faire.metrics.MetricsClient
import com.faire.metrics.simpleTrackExecutionTimeV2
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.EntryName
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.product.ProductVariationHelper
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.DefaultProductVariationMap
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Manager for product variations.
 */
@Singleton
internal class ProductVariationManager @Inject constructor(
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val stringTranslator: StringTranslator,
    private val productVariationMapFactory: DbCatalogProductVariationMap.Factory,
    private val productVariationMapEntryFactory: DbCatalogProductVariationMapEntry.Factory,
    private val metricsClient: MetricsClient,
    private val imagesAccessor: ImagesAccessor,
    private val wireAdapter: WireAdapter,
    private val productVariationHelper: ProductVariationHelper,
) {
    /**
     * The following three methods can be removed once product variation map supports updates in
     * less destructive ways.
     * TODO(jackmw): This method should be removed once ProductVariationMap is less destructive on changes
     */
    fun isUpdatingVariations(
        session: ReadSession,
        currentVariations: List<DbCatalogProductOptionVariation>,
        newVariations: List<ProductVariation>,
    ): Boolean {
        return productVariationHelper.isUpdatingVariations(
            currentVariations = currentVariations.map { wireAdapter.toWire(it) },
            newVariations = newVariations,
        )
    }

    private fun validateProductVariationMap(
        session: ReadSession,
        variationMap: ProductVariationMap,
    ): ValidatedProductVariationMap {
        // Use name shadowing here to prevent use of non-adapted variation map
        val variationMap = productVariationHelper.fillInEntryValues(variationMap)

        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        if (variationMap.entries.any { it.name?.trimToNull() == null }) {
            throw ProductValidationException(type = ProductValidationException.Type.BLANK_VARIATION_NAME)
        }
        if (variationMap.entries.normalizedToSet().size != variationMap.entries.size) {
            val variationEntryNames = variationMap.entries.map { it.name }
            throw ProductValidationException(
                type = ProductValidationException.Type.DUPLICATE_CASE_INSENSITIVE_VARIATIONS_NAME,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.variation_with_duplicate_case_insensitive_name",
                    variationEntryNames,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.variation_with_duplicate_case_insensitive_name",
                    variationEntryNames,
                ),
            )
        }
        if (variationMap.entries.any { productVariationOptionNames.hasReservedName(it) }) {
            val productVariationReservedOptionNames = productVariationOptionNames.reservedOptionNames.toString()
            throw ProductValidationException(
                type = ProductValidationException.Type.RESERVED_VARIATION_NAME_NOT_ALLOWED,
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.reserved_variation_name_not_allowed",
                    productVariationReservedOptionNames,
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.reserved_variation_name_not_allowed",
                    productVariationReservedOptionNames,
                ),
            )
        }

        variationMap.entries.forEach { entry ->
            if (entry.entryValues.isEmpty()) {
                throw ProductValidationException(
                    type = ProductValidationException.Type.VARIATION_HAS_NO_VALUES,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        "product.validation.variation_has_no_values",
                    ),
                )
            }
            // We do not use trimToNull() on values because empty values are valid for purchase orders
            if (entry.entryValues.any { it.value_ == null }) {
                throw badRequest("Cannot have a null variation value: ${entry.name}")
            }

            if (entry.entryValues.normalized().containsDuplicates { it }) {
                throw ProductValidationException(
                    type = ProductValidationException.Type.DUPLICATE_VARIATION_VALUES,
                    localizedMessage = LocalizedMessage(
                        localizationKey = "product.validation.duplicate_variation_values",
                        entry.name!!,
                    ),
                    debugMessage = stringTranslator.get(
                        localeKey = LocaleKey.ENGLISH,
                        key = "product.validation.duplicate_variation_values",
                        entry.name!!,
                    ),
                )
            }
            if (entry.entryValues.any { it.image != null && it.image!!.token == null }) {
                throw badRequest("Cannot set image for variation with null image token: ${entry.name}")
            }

            // Check that the image tokens actually belong to real images
            val entryValueImageTokens = entry.entryValues.mapNotNull { it.image?.token?.toToken<IMAGE>() }
            val existingImageTokens = imagesAccessor.filterExistingImages(session, entryValueImageTokens)
            requireRequest(existingImageTokens.size == entryValueImageTokens.size) {
                "Cannot set image for variation (name: ${entry.name}) with invalid image token."
            }

            for (value in entry.entryValues) {
                if (value.value_.orEmpty().length > VARIATION_VALUE_MAX_LENGTH) {
                    throw ProductValidationException(
                        type = ProductValidationException.Type.INVALID_PRODUCT_VARIATION_MAP_ENTRY_VALUE_SIZE,
                        localizedMessage = LocalizedMessage(
                            localizationKey = "product.validation.invalid_product_variation_map_entry_value_size",
                            entry.name!!,
                            VARIATION_VALUE_MAX_LENGTH,
                        ),
                        debugMessage = stringTranslator.get(
                            localeKey = LocaleKey.ENGLISH,
                            key = "product.validation.invalid_product_variation_map_entry_value_size",
                            entry.name!!,
                            VARIATION_VALUE_MAX_LENGTH,
                        ),
                    )
                }
            }
        }

        val validatedEntries = variationMap.entries.map { entry ->
            val entryName = entry.name!!.trim()
            Entry(
                name = EntryName(entryName),
                type = entry.type ?: ProductVariationType.estimateFromName(entryName),
                values = entry.entryValues.map { entryValue ->
                    Value(
                        value = entryValue.value_!!.trim(),
                        imageToken = entryValue.image?.token?.toToken(),
                    )
                },
            )
        }
        return ValidatedProductVariationMap(validatedEntries)
    }

    fun sanitizeVariationCasing(
        session: ReadSession,
        currentVariations: List<DbCatalogProductOptionVariation>,
        updatedVariations: List<ProductVariation>,
    ): List<ProductVariation> {
        val variations = mutableListOf<ProductVariation>()
        for (updatedVariation in updatedVariations) {
            val matchedVariation = currentVariations.firstBestMatchOrNull(
                entryNameToFind = updatedVariation.name?.let { EntryName(it) },
                getEntryName = { EntryName(it.name) },
            )
            if (matchedVariation == null) {
                variations.add(updatedVariation)
            } else {
                variations.add(
                    updatedVariation.copy(
                        name = matchedVariation.name,
                        value_ = if (matchedVariation.valueIsEqualToTrimmed(updatedVariation.value_)) {
                            matchedVariation.value
                        } else {
                            updatedVariation.value_
                        },
                    ),
                )
            }
        }

        return variations
    }

    fun validateAndCreateProductVariationMap(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        product: ValidatedProductData,
        localeKey: LocaleKey,
    ): DbCatalogProductVariationMap {
        return metricsClient.simpleTrackExecutionTimeV2("createProductVariationMap") {
            val validatedProductVariationMap = validateProductVariationMap(
                session = session,
                variationMap = product.variationMap!!,
            )
            productVariationMapFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                variationMap = validatedProductVariationMap,
                localeKey = localeKey,
            )
        }
    }

    /**
     * [ValidatedProductData] can likely be replaced with [ProductVariationData]
     * but it would currently create some bad module dependencies between catalogs-service and backend-products
     */
    fun validateAndUpdateProductVariationMap(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        product: ValidatedProductData,
        localeKey: LocaleKey,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ) {
        if (!updateMask.contains(BrandProductUpdate::variationMap)) return
        val variationMap = product.variationMap
            ?: throw badRequest("Internal Error: product update requests must include variation maps")

        return metricsClient.simpleTrackExecutionTimeV2("updateProductVariationMap") {
            // excess validation?
            val validatedProductVariationMap = validateProductVariationMap(
                session = session,
                variationMap = variationMap,
            )
            setProductVariationMap(session, dbProduct, validatedProductVariationMap, localeKey)
        }
    }

    private fun setProductVariationMap(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        inputProductVariationMap: ValidatedProductVariationMap,
        targetLocaleKey: LocaleKey,
    ) {
        val currentVariationMap = dbProduct.variationMap
        val sanitizedInputVariationMap = sanitizeProductVariationMapCasing(
            session,
            currentVariationMap,
            inputProductVariationMap,
        )

        val entriesToAddValuesTo = findCurrentEntriesOnlyGainingValues(
            session = session,
            currentVariationMap = currentVariationMap,
            inputProductVariationMap = sanitizedInputVariationMap,
            targetLocaleKey = targetLocaleKey,
        )
        val entriesToRemove = findCurrentEntriesToRemoveFromVariationMap(
            session = session,
            currentVariationMap = currentVariationMap,
            inputProductVariationMap = sanitizedInputVariationMap,
            targetLocaleKey = targetLocaleKey,
        ).filterNot { it in entriesToAddValuesTo.keys }

        val entriesRemoved = removeVariationMapEntries(session, dbProduct, entriesToRemove)
        // In order to trigger parent bumping, we need to delete all entries.
        for (entry in entriesToRemove) {
            session.delete(entry)
        }

        // flush so we do not run into uniqueness constraints when adding back an entry with the same name
        session.flush()

        for ((dbEntry, inputEntry) in entriesToAddValuesTo) {
            productVariationMapEntryFactory.addValues(
                session = session,
                dbEntry = dbEntry,
                entry = inputEntry,
                localeKey = targetLocaleKey,
            )
        }

        val entriesAdded = addNewVariationMapEntries(
            session = session,
            currentVariationMap = currentVariationMap,
            inputProductVariationMap = sanitizedInputVariationMap,
            targetLocaleKey = targetLocaleKey,
        )

        if (entriesAdded || entriesRemoved || entriesToAddValuesTo.isNotEmpty()) {
            session.update(currentVariationMap)
            // update the product here to bump its version
            // since DbProductVariationMap cannot access DbProduct as parent entity
            session.update(dbProduct)
        }
    }

    private fun sanitizeProductVariationMapCasing(
        session: ReadSession,
        currentVariationMap: DbCatalogProductVariationMap,
        updatedVariationMap: ValidatedProductVariationMap,
    ): ValidatedProductVariationMap {
        val currentVariationEntries = currentVariationMap.entries
        val sanitizedVariationEntries = mutableListOf<Entry>()

        for (updatedVariationEntry in updatedVariationMap.entries) {
            val matchedVariation = currentVariationEntries.firstBestMatchOrNull(
                entryNameToFind = updatedVariationEntry.name,
                getEntryName = { it.name },
            )
            if (matchedVariation == null) {
                sanitizedVariationEntries.add(updatedVariationEntry)
            } else {
                val variationEntryWithSanitizedName = updatedVariationEntry.copy(name = matchedVariation.name)

                val currentValues = matchedVariation.valueEntries.map { it.value }
                val sanitizedVariationValues = sanitizeProductVariationMapEntryValues(
                    currentValues,
                    variationEntryWithSanitizedName.values,
                )

                val sanitizedVariationEntry = variationEntryWithSanitizedName.copy(values = sanitizedVariationValues)
                sanitizedVariationEntries.add(sanitizedVariationEntry)
            }
        }

        return updatedVariationMap.copy(entries = sanitizedVariationEntries)
    }

    private fun sanitizeProductVariationMapEntryValues(
        currentValues: List<String>,
        updatedVariationValues: List<Value>,
    ): List<Value> {
        val currentValuesNotYetFound = currentValues.toMutableList()
        val variationBestMatches = mutableMapOf<String, String>()
        val sanitizedVariationValues = mutableListOf<Value>()

        for (updatedVariationValue in updatedVariationValues) {
            val exactlyMatchedValue = currentValuesNotYetFound.firstOrNull { it == updatedVariationValue.value }
            if (exactlyMatchedValue != null) {
                variationBestMatches[exactlyMatchedValue] = exactlyMatchedValue
                currentValuesNotYetFound.remove(exactlyMatchedValue)
            }
        }

        for (updatedVariationValue in updatedVariationValues) {
            val matchedValue = variationBestMatches[updatedVariationValue.value]
            if (matchedValue == null) {
                sanitizedVariationValues.add(updatedVariationValue)
            } else {
                currentValuesNotYetFound.remove(matchedValue)
                sanitizedVariationValues.add(updatedVariationValue.copy(value = matchedValue))
            }
        }
        return sanitizedVariationValues
    }

    /**
     * Entries to remove are entries that do not have the same type and values as the input variation map
     *
     * An entry's values can be different if:
     *
     * - the values have been rearranged
     * - have a different name
     * - the variation entry type changed
     */
    private fun findCurrentEntriesToRemoveFromVariationMap(
        session: WriteSession,
        currentVariationMap: DbCatalogProductVariationMap,
        inputProductVariationMap: ValidatedProductVariationMap,
        targetLocaleKey: LocaleKey,
    ): List<DbCatalogProductVariationMapEntry> {
        val inputProductVariationMapEntriesByName = inputProductVariationMap.entries.associateBy { it.name }
        return currentVariationMap.entries.filter { dbEntry ->
            val currentValidatedMapEntry = toValidatedMapEntryFromDbEntity(session, dbEntry)
            // Rarely, a brand changes its locale and we need to check for it here. If the variation entry is equal,
            // all the user provided text is identical and usually we can keep the map as-is. But if the locale changed,
            // the meaning of the text might have changed, even if the text did not change. So we need to
            // remove the entry. (E.g. the name means different things in different languages and the values are all
            // numbers.)
            val targetLocaleIsOriginalLocale =
                isTargetLocaleTheOriginalLocale(session, dbEntry, targetLocaleKey)

            val inputProductVariationEntry = inputProductVariationMapEntriesByName[currentValidatedMapEntry.name]
            (inputProductVariationEntry != currentValidatedMapEntry) || !targetLocaleIsOriginalLocale
        }
    }

    private fun findCurrentEntriesOnlyGainingValues(
        session: WriteSession,
        currentVariationMap: DbCatalogProductVariationMap,
        inputProductVariationMap: ValidatedProductVariationMap,
        targetLocaleKey: LocaleKey,
    ): Map<DbCatalogProductVariationMapEntry, Entry> {
        val inputProductVariationMapEntriesByName = inputProductVariationMap.entries.associateBy { it.name }
        return currentVariationMap.entries.mapNotNull { dbEntry ->
            val inputEntry = inputProductVariationMapEntriesByName[dbEntry.name] ?: return@mapNotNull null
            val onlyGainsValues = isTargetLocaleTheOriginalLocale(session, dbEntry, targetLocaleKey) &&
                VariationMapEntryValueAdditionClassifier.onlyAddsValues(
                    current = toValidatedMapEntryFromDbEntity(session, dbEntry),
                    input = inputEntry,
                )
            if (onlyGainsValues) dbEntry to inputEntry else null
        }.toMap()
    }

    private fun addNewVariationMapEntries(
        session: WriteSession,
        currentVariationMap: DbCatalogProductVariationMap,
        inputProductVariationMap: ValidatedProductVariationMap,
        targetLocaleKey: LocaleKey,
    ): Boolean {
        val existingVariations = currentVariationMap.entries.mapToSet { dbEntry ->
            dbEntry.name
        }
        val newVariationEntries = inputProductVariationMap.entries.filterNot { it.name in existingVariations }

        val createdEntries = newVariationEntries.map { entry ->
            productVariationMapEntryFactory.create(
                session = session,
                entry = entry,
                map = currentVariationMap,
                localeKey = targetLocaleKey,
            )
        }
        return currentVariationMap.addAllEntries(createdEntries)
    }

    private fun toValidatedMapEntryFromDbEntity(
        session: ReadSession,
        dbEntry: DbCatalogProductVariationMapEntry,
    ): Entry {
        return Entry(
            name = dbEntry.name,
            type = dbEntry.type,
            values = dbEntry.valueEntries.map { dbMapEntryValue ->
                Value(
                    value = dbMapEntryValue.value,
                    imageToken = dbMapEntryValue.images.firstOrNull()?.token,
                )
            },
        )
    }

    internal fun removeVariationMapEntries(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        entriesToRemove: List<DbCatalogProductVariationMapEntry>,
    ): Boolean {
        val nameOfEntriesToRemove = entriesToRemove.mapToSet { it.name }
        val variationWithEntriesToRemove = dbProduct.optionsIncludingDeleted.asSequence()
            .flatMap { it.getOrderedVariations() }
            .filter { EntryName(it.name) in nameOfEntriesToRemove }

        for (variation in variationWithEntriesToRemove) {
            variation.productVariationMapEntryValue = null
        }
        // due to orphanRemoval, this will also delete the entries from the database
        return dbProduct.variationMap.removeAllEntries(entriesToRemove)
    }

    private fun getVariationMapEntryLocalizedName(
        session: ReadSession,
        dbEntry: DbCatalogProductVariationMapEntry,
        targetLocaleKey: LocaleKey,
    ): EntryName {
        val localizedEntry = dbEntry.getDataForLocale(targetLocaleKey)
        return localizedEntry?.nameTranslation?.text?.let { EntryName(it) } ?: dbEntry.name
    }

    private fun isTargetLocaleTheOriginalLocale(
        session: ReadSession,
        dbEntry: DbCatalogProductVariationMapEntry,
        targetLocaleKey: LocaleKey,
    ): Boolean {
        val localizedEntry = dbEntry.getDataForLocale(targetLocaleKey)
        return localizedEntry?.nameTranslation?.source == TranslationSource.USER
    }

    internal fun toValidatedMapEntryFromDbEntityWithLocale(
        session: ReadSession,
        dbEntry: DbCatalogProductVariationMapEntry,
        targetLocaleKey: LocaleKey,
    ): Entry {
        // We use the translated text for the target locale key so that we can perform localization updates for brands.
        // Uses getDataForLocale to be able to provide the target locale key directly
        // Can we be more efficient and only make changes to the translations if necessary here?
        val localizedEntryName = getVariationMapEntryLocalizedName(session, dbEntry, targetLocaleKey)

        return Entry(
            name = localizedEntryName,
            type = dbEntry.type,
            values = dbEntry.valueEntries.map { variationMapEntryValue ->
                val localizedEntryValue = variationMapEntryValue.getDataForLocale(targetLocaleKey)
                Value(
                    value = localizedEntryValue?.valueTranslation?.text ?: variationMapEntryValue.value,
                    imageToken = variationMapEntryValue.images.firstOrNull()?.token,
                )
            },
        )
    }
}

private fun <T> List<T>.firstBestMatchOrNull(entryNameToFind: EntryName?, getEntryName: (T) -> EntryName): T? {
    if (entryNameToFind == null) return null

    return firstOrNull { getEntryName(it).areRawNamesEqual(entryNameToFind) }
        ?: firstOrNull { getEntryName(it) == entryNameToFind }
}

internal fun BrandProductUpdate.toProductVariationData(): ProductVariationData {
    return ProductVariationData(
        token = token,
        name = name,
        idempotenceToken = idempotenceToken,
        state = state,
        lifecycleState = lifecycleState,
        variationMap = variationMap,
        options = options,
    )
}

internal fun ValidatedProductData.toProductVariationData(): ProductVariationData {
    return ProductVariationData(
        token = null,
        name = name,
        idempotenceToken = idempotenceToken,
        state = saleState,
        lifecycleState = lifecycleState,
        variationMap = variationMap,
        options = validatedOptions.map { it.option },
    )
}

fun DefaultProductVariationMap.toProductVariationMap(): ProductVariationMap {
    return ProductVariationMap(
        this.entries.map { entry ->
            ProductVariationMap.Entry(
                name = entry.name,
                type = entry.type,
                variationDisplayType = entry.variationDisplayType,
                values = entry.entryValues.mapNotNull { it.value_ },
                entryValues = entry.entryValues.map { ProductVariationMap.Entry.Value(value_ = it.value_) },
            )
        },
    )
}

internal data class VariationMapEntryEntity(
    val id: Long,
    val name: String,
    val values: List<String>,
    val type: ProductVariationType,
) {
    companion object {
        fun fromDbEntity(session: ReadSession, dbEntry: DbCatalogProductVariationMapEntry): VariationMapEntryEntity {
            return VariationMapEntryEntity(
                id = dbEntry.id.id,
                name = dbEntry.name.normalizedName.encloseInQuotes(),
                values = dbEntry.valueEntries.map { it.value.encloseInQuotes() },
                type = dbEntry.type,
            )
        }
    }
}

package com.faire.catalogs.products.fulfillment.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentBarcodeQueries
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentPreferencesQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class ProductOptionFulfillmentPreferencesService @Inject internal constructor(
    private val transactor: Transactor,
    private val preferencesFactory: DbCatalogProductOptionFulfillmentPreferences.Factory,
    private val barcodesFactory: DbCatalogProductOptionFulfillmentBarcode.Factory,
    private val stringTranslator: StringTranslator,
) {
    fun getFulfillmentPreferences(
        productOptionToken: Token<PRODUCT_OPTION>,
    ): FulfillmentPreferences? {
        return getFulfillmentPreferences(listOf(productOptionToken))[productOptionToken.id]
    }

    fun getFulfillmentPreferences(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<String, FulfillmentPreferences> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            val dbPreferences = ProductOptionFulfillmentPreferencesQueries
                .findByOptionTokens(session, productOptionTokens)
            val dbBarcodesByToken = ProductOptionFulfillmentBarcodeQueries
                .findByOptionTokens(session, productOptionTokens)
                .groupBy { it.productOptionToken }
            dbPreferences.associate { dbPreference ->
                dbPreference.productOptionToken.id to dbPreference.toProto(
                    barcodes = dbBarcodesByToken[dbPreference.productOptionToken]
                        .orEmpty()
                        .map { it.fulfillmentBarcode },
                )
            }
        }
    }

    fun updateFulfillmentPreferences(
        brandToken: Token<BRAND>,
        updates: List<FulfillmentPreferencesUpdate>,
    ) {
        val optionTokens = updates.map { it.productOptionToken!!.toToken<PRODUCT_OPTION>() }
        val duplicateOptionTokens = optionTokens
            .groupingBy { it }
            .eachCount()
            .filter { it.value > 1 }
            .keys
        if (duplicateOptionTokens.isNotEmpty()) {
            throw badRequest(
                "Duplicate product option token in request: ${duplicateOptionTokens.first()}",
            )
        }

        transactor.callPrimary { session ->
            val dbExistingPreferencesByToken = ProductOptionFulfillmentPreferencesQueries
                .findByOptionTokens(session, optionTokens)
                .associateBy { it.productOptionToken }
            val dbExistingBarcodesByToken = ProductOptionFulfillmentBarcodeQueries
                .findByOptionTokens(session, optionTokens)
                .groupBy { it.productOptionToken }
            for (update in updates) {
                val optionToken = update.productOptionToken!!.toToken<PRODUCT_OPTION>()
                val mask = FieldMaskTree.create<FulfillmentPreferencesUpdate>(update.updateMask)
                if (!mask.contains(FulfillmentPreferencesUpdate::fulfillmentBarcodes)) continue

                val dbExistingPreferences = dbExistingPreferencesByToken[optionToken]
                val existingBarcodes = dbExistingBarcodesByToken[optionToken]
                    .orEmpty()
                    .mapTo(mutableSetOf()) { it.fulfillmentBarcode }
                val newBarcodes = newFulfillmentBarcodes(
                    session = session,
                    brandToken = brandToken,
                    productOptionToken = optionToken,
                    requestedBarcodes = update.fulfillmentBarcodes,
                    existingBarcodes = existingBarcodes,
                )

                val dbPreferences = preferencesFactory.createOrUpdate(
                    session = session,
                    brandToken = brandToken,
                    productOptionToken = optionToken,
                    existing = dbExistingPreferences,
                )
                barcodesFactory.createOrUpdate(
                    session = session,
                    fulfillmentPreferences = dbPreferences,
                    fulfillmentBarcodes = newBarcodes,
                    currentFulfillmentBarcodes = dbExistingBarcodesByToken[optionToken].orEmpty(),
                )
            }
        }
    }

    private fun newFulfillmentBarcodes(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        requestedBarcodes: List<String>,
        existingBarcodes: Set<String>,
    ): List<String> {
        val newBarcodes = requestedBarcodes.mapNotNull { it.nullIfEmpty() }.distinct()
        if (newBarcodes.isEmpty() || newBarcodes.toSet() == existingBarcodes) {
            return newBarcodes
        }
        if (newBarcodes.size > FULFILLMENT_BARCODES_MAX_COUNT) {
            throw badRequest(
                stringTranslator.get(
                    key = "product.fulfillment_preferences.errors.too_many_fulfillment_barcodes",
                    namedFormatArgs = mapOf("maximumBarcodesNumber" to FULFILLMENT_BARCODES_MAX_COUNT),
                ),
            )
        }
        val validationError = newBarcodes.firstNotNullOfOrNull(::computeValidationError)
        if (validationError != null) {
            throw badRequest(
                stringTranslator.get(
                    key = validationError,
                    namedFormatArgs = mapOf(
                        "maximumLengthNumber" to FULFILLMENT_BARCODE_MAX_LENGTH,
                    ),
                ),
            )
        }
        val conflictingBarcodes = ProductOptionFulfillmentBarcodeQueries.findConflictingFulfillmentBarcodesForBrand(
            session = session,
            brandToken = brandToken,
            fulfillmentBarcodes = newBarcodes,
            productOptionToken = productOptionToken,
            maxResults = MAX_CONFLICTING_FULFILLMENT_BARCODES_TO_DISPLAY + 1,
        )
        if (conflictingBarcodes.isNotEmpty()) {
            val key = if (conflictingBarcodes.size > MAX_CONFLICTING_FULFILLMENT_BARCODES_TO_DISPLAY) {
                "product.fulfillment_preferences.errors.fulfillment_barcode_in_use_many"
            } else {
                "product.fulfillment_preferences.errors.fulfillment_barcode_in_use"
            }
            val displayedBarcodes = conflictingBarcodes.take(MAX_CONFLICTING_FULFILLMENT_BARCODES_TO_DISPLAY)
            throw badRequest(
                stringTranslator.get(
                    key = key,
                    namedFormatArgs = mapOf(
                        "barcode" to displayedBarcodes.joinToString(", "),
                        "count" to displayedBarcodes.size,
                    ),
                ),
            )
        }
        return newBarcodes
    }

    private fun computeValidationError(barcode: String): String? {
        if (barcode.length > FULFILLMENT_BARCODE_MAX_LENGTH) {
            return "product.fulfillment_preferences.errors.fulfillment_barcode_invalid_length"
        }
        if (!barcode.all { it.isLetterOrDigit() || it in FULFILLMENT_BARCODE_ALLOWED_SYMBOLS }) {
            return "product.fulfillment_preferences.errors.fulfillment_barcode_invalid_characters"
        }
        return null
    }

    private fun DbCatalogProductOptionFulfillmentPreferences.toProto(
        barcodes: List<String>,
    ): FulfillmentPreferences {
        return FulfillmentPreferences(
            productOptionToken = productOptionToken.id,
            fulfillmentBarcodes = barcodes,
            fulfilledByFaireOutOfStockBehavior = fulfilledByFaireOutOfStockBehavior,
        )
    }
}

private const val FULFILLMENT_BARCODE_MAX_LENGTH = 128
private const val FULFILLMENT_BARCODES_MAX_COUNT = 20
private const val MAX_CONFLICTING_FULFILLMENT_BARCODES_TO_DISPLAY = 3
private const val FULFILLMENT_BARCODE_ALLOWED_SYMBOLS = "-_()"

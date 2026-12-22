@file:TagProductArea(ProductArea.PRODUCT_EDITOR)

package com.faire.catalogs.products.customization.service

import com.faire.address.Country
import com.faire.api.DataUpdateStrategy
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.api.DataUpdateStrategy.REPLACE
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmount
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.associateByMutable
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.WriteSession
import com.faire.product.toProductPriceCountryGroup
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductCustomizationService @Inject internal constructor(
    private val productFetcher: CatalogProductFetcher,
    private val dbCustomizationChargeFactory: DbCatalogProductCustomizationAdditionalChargeAmount.Factory,
    private val dbAllowedValueFactory: DbCatalogProductCustomizationAllowedValue.Factory,
) {
    /**
     * Applies [productCustomization] onto [dbProductCustomization].
     *
     * @param persistImprovedCustomizationFields When false, skips fieldName / acceptedFileTypes / allowedValues writes.
     * @param replaceAllowedValues When true, replaces allowed values via [upsertAllowedValues]; false leaves them unchanged.
     * @param updateAcceptedFileTypes When true, writes `acceptedFileTypes`; false preserves the existing column.
     *
     * `instructions` and `fieldName` are written only when non-null and changed from the stored value.
     */
    fun update(
        session: WriteSession,
        dbProductCustomization: DbCatalogProductCustomization,
        productCustomization: ProductCustomization,
        localeKey: LocaleKey,
        persistImprovedCustomizationFields: Boolean = true,
        replaceAllowedValues: Boolean = false,
        updateAcceptedFileTypes: Boolean = false,
    ) {
        val newMinOrderQty = productCustomization.minOrderQuantity ?: dbProductCustomization.minOrderQuantity.quantity

        val dbProduct = productFetcher.findMutableByToken(session, dbProductCustomization.productToken)
        requireRequest(
            productCustomization.active != true ||
                dbProduct.orderability.unitMultiplier == 0L ||
                newMinOrderQty % dbProduct.orderability.unitMultiplier == 0L,
        ) {
            "Minimum order quantity must be a multiple of case size"
        }

        val previousType = dbProductCustomization.type

        if (productCustomization.type != null) {
            dbProductCustomization.type = productCustomization.type!!
        }
        if (productCustomization.required != null) {
            dbProductCustomization.required = productCustomization.required!!
        }
        if (productCustomization.minOrderQuantity != null) {
            dbProductCustomization.minOrderQuantity =
                InventoryQuantity.Quantity(productCustomization.minOrderQuantity!!)
        }
        val instructions = productCustomization.instructions
        if (instructions != null && dbProductCustomization.instructions != instructions) {
            dbProductCustomization.setInstructions(session, instructions, localeKey)
        }
        if (productCustomization.retailerInputMaxChars != null) {
            dbProductCustomization.retailerInputMaxChars = productCustomization.retailerInputMaxChars!!
        }
        if (productCustomization.active != null) {
            dbProductCustomization.active = productCustomization.active!!
        }

        upsertUsingCustomizationChargesWithReplace(
            session = session,
            dbProductCustomization = dbProductCustomization,
            additionalChargeAmounts = productCustomization.additionalCharges,
        )

        val effectiveType = productCustomization.type ?: dbProductCustomization.type

        if (persistImprovedCustomizationFields) {
            val fieldName = productCustomization.fieldName
            if (fieldName != null && dbProductCustomization.fieldName != fieldName) {
                dbProductCustomization.setFieldName(session, fieldName, localeKey)
            }
            if (
                updateAcceptedFileTypes &&
                previousType == CustomizationType.IMAGE &&
                effectiveType != CustomizationType.IMAGE
            ) {
                dbProductCustomization.acceptedFileTypes = null
            }
            if (
                effectiveType == CustomizationType.IMAGE &&
                updateAcceptedFileTypes &&
                productCustomization.acceptedFileTypes.any { it.isNotBlank() }
            ) {
                dbProductCustomization.acceptedFileTypes = DbCatalogProductCustomization.encodeAcceptedFileTypes(
                    productCustomization.acceptedFileTypes.filter { it.isNotBlank() },
                )
            }
            if (
                replaceAllowedValues &&
                previousType == CustomizationType.LIST &&
                effectiveType != CustomizationType.LIST
            ) {
                upsertAllowedValues(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    allowedValues = listOf(),
                    localeKey = localeKey,
                )
            }
            val meaningfulAllowedValues = productCustomization.allowedValues.filter { allowedValue ->
                allowedValue.token != null || !allowedValue.value_.isNullOrBlank()
            }
            if (
                effectiveType == CustomizationType.LIST &&
                replaceAllowedValues &&
                meaningfulAllowedValues.isNotEmpty()
            ) {
                upsertAllowedValues(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    allowedValues = meaningfulAllowedValues,
                    localeKey = localeKey,
                )
            }
        }
    }

    fun upsertUsingCustomizationChargesWithMerge(
        session: WriteSession,
        dbProductCustomization: DbCatalogProductCustomization,
        additionalChargeAmounts: List<ProductCustomizationAdditionalCharge>,
    ) {
        upsertUsingProductCustomizationAdditionalCharges(
            session = session,
            dbProductCustomization = dbProductCustomization,
            additionalChargeAmounts = additionalChargeAmounts,
            method = MERGE,
        )
    }

    private fun upsertUsingCustomizationChargesWithReplace(
        session: WriteSession,
        dbProductCustomization: DbCatalogProductCustomization,
        additionalChargeAmounts: List<ProductCustomizationAdditionalCharge>,
    ) {
        upsertUsingProductCustomizationAdditionalCharges(
            session = session,
            dbProductCustomization = dbProductCustomization,
            additionalChargeAmounts = additionalChargeAmounts,
            method = REPLACE,
        )
    }

    private fun upsertUsingProductCustomizationAdditionalCharges(
        session: WriteSession,
        dbProductCustomization: DbCatalogProductCustomization,
        additionalChargeAmounts: List<ProductCustomizationAdditionalCharge>,
        method: DataUpdateStrategy,
    ) {
        val currentChargesByGeoConstraint = dbProductCustomization.allAdditionalChargeAmounts.associateBy { amount ->
            Pair(amount.country, amount.countryGroup)
        }

        val chargesToUpsertByGeoConstraint = additionalChargeAmounts.associateByMutable { amount ->
            Pair(
                amount.geoConstraint?.country?.let { Country.fromIsoCode(it) },
                amount.geoConstraint?.countryGroup?.toProductPriceCountryGroup(),
            )
        }

        for ((geoConstraint, currentCharge) in currentChargesByGeoConstraint) {
            val updatedCharge = chargesToUpsertByGeoConstraint[geoConstraint]

            // A new value was passed for an existing charge amount. Let's update it.
            if (updatedCharge != null) {
                currentCharge.chargeAmount = updatedCharge.additionalCharge!!
                currentCharge.deleted = false

                // Since we used this value to update the existing amount, we can remove it from the list
                chargesToUpsertByGeoConstraint.remove(geoConstraint)
            } else if (method == REPLACE) {
                // No new value was received for this charge amount, so lets soft deleted it
                currentCharge.deleted = true
            }

            session.update(currentCharge)
        }

        for (newAmount in chargesToUpsertByGeoConstraint.values) {
            dbCustomizationChargeFactory.create(session, newAmount.geoConstraint!!, newAmount.additionalCharge!!, dbProductCustomization)
        }
    }

    /**
     * Replaces allowed values when [update]'s `replaceAllowedValues` is true. Matches rows by token, then value;
     * unmatched active rows are deactivated. Order follows the proto list.
     */
    private fun upsertAllowedValues(
        session: WriteSession,
        dbProductCustomization: DbCatalogProductCustomization,
        allowedValues: List<ProductCustomizationAllowedValue>,
        localeKey: LocaleKey,
    ) {
        val existingByToken = dbProductCustomization.allAllowedValues.associateBy { it.token }
        val processedTokens = mutableSetOf<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>()

        for ((orderIndex, protoValue) in allowedValues.withIndex()) {
            val dbExistingByToken = protoValue.token?.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()?.let { token ->
                existingByToken[token]
            }

            if (dbExistingByToken != null) {
                val valueText = protoValue.value_
                if (valueText != null && dbExistingByToken.value != valueText) {
                    dbExistingByToken.setValue(session, valueText, localeKey)
                }
                dbExistingByToken.updateOrderIndex(orderIndex)
                dbExistingByToken.active = true
                processedTokens.add(dbExistingByToken.token)
                session.update(dbExistingByToken)
                continue
            }

            val valueText = protoValue.value_ ?: continue

            val dbExistingAllowedValue = dbProductCustomization.allAllowedValues
                .asSequence()
                .filter { it.token !in processedTokens }
                .filter { it.value == valueText }
                .sortedByDescending { it.active }
                .firstOrNull()

            if (dbExistingAllowedValue != null) {
                if (dbExistingAllowedValue.value != valueText) {
                    dbExistingAllowedValue.setValue(session, valueText, localeKey)
                }
                dbExistingAllowedValue.updateOrderIndex(orderIndex)
                dbExistingAllowedValue.active = true
                processedTokens.add(dbExistingAllowedValue.token)
                session.update(dbExistingAllowedValue)
            } else {
                val dbNewAllowedValue = dbAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = valueText,
                    orderIndex = orderIndex,
                    localeKey = localeKey,
                )
                dbProductCustomization.allAllowedValues.add(dbNewAllowedValue)
                processedTokens.add(dbNewAllowedValue.token)
            }
        }

        for (dbExistingAllowedValue in dbProductCustomization.allAllowedValues) {
            if (dbExistingAllowedValue.token !in processedTokens && dbExistingAllowedValue.active) {
                dbExistingAllowedValue.active = false
                session.update(dbExistingAllowedValue)
            }
        }
    }
}

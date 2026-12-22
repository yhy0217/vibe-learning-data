package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.product.ProductVariationOptionNames

internal object CaseSizeAndMoqConstraintEvaluator {
    const val BY_THE_ITEM_CASE_SIZE_NOT_ONE_ERROR_KEY = "xlsx_bulk_uploader.error.by_the_item_case_size_not_one"

    enum class Flavor {
        MOQ_TYPE,
        SELLING_METHOD,
    }

    enum class SellingMode {
        OPEN_SIZING,
        BY_THE_CASE,
        BY_THE_ITEM,
    }

    fun hasSizeVariation(
        option1Name: String?,
        option2Name: String?,
        option3Name: String?,
        productVariationOptionNames: ProductVariationOptionNames,
    ): Boolean {
        return sequenceOf(option1Name, option2Name, option3Name)
            .mapNotNull { it?.lowercase() }
            .any { productVariationOptionNames.isSizeOptionNameValid(it) }
    }

    fun errorKey(
        flavor: Flavor,
        sellingMode: SellingMode?,
        status: ProductOrOptionStatus?,
        caseQuantity: Int?,
        minOrderQuantity: Int?,
        hasSizeVariation: Boolean,
    ): String? {
        if (flavor == Flavor.SELLING_METHOD && sellingMode == SellingMode.BY_THE_ITEM) {
            val caseSizeGreaterThanOne = caseQuantity?.let { it > 1 } == true
            if (caseSizeGreaterThanOne && status != ProductOrOptionStatus.DRAFT) {
                return BY_THE_ITEM_CASE_SIZE_NOT_ONE_ERROR_KEY
            }
        }

        val normalizedMinOrderQuantity = minOrderQuantity ?: 0
        if (normalizedMinOrderQuantity < 0 && sellingMode == SellingMode.OPEN_SIZING) {
            return invalidOpenSizingMoqErrorKey(flavor)
        }

        if (sellingMode == SellingMode.OPEN_SIZING && !hasSizeVariation) {
            return "xlsx_bulk_uploader.error.open_packs_require_size_option"
        }

        return mutuallyExclusiveErrorKey(
            flavor = flavor,
            sellingMode = sellingMode,
            status = status,
            caseQuantity = caseQuantity,
            minOrderQuantity = minOrderQuantity,
        )
    }

    private fun mutuallyExclusiveErrorKey(
        flavor: Flavor,
        sellingMode: SellingMode?,
        status: ProductOrOptionStatus?,
        caseQuantity: Int?,
        minOrderQuantity: Int?,
    ): String? {
        val isDraft = status == ProductOrOptionStatus.DRAFT
        val isSellingInOpenSizing = sellingMode == SellingMode.OPEN_SIZING
        val isSellingInCases = sellingMode == SellingMode.BY_THE_CASE
        val isSellingByTheItem = sellingMode == SellingMode.BY_THE_ITEM
        val isSellingByTheCaseOrByTheItem = isSellingInCases || isSellingByTheItem

        val isValidDraftCaseQuantity = isDraft && (caseQuantity == null || caseQuantity >= 0)
        val isSettingValidCaseQuantity = isValidDraftCaseQuantity
            || (isSellingByTheCaseOrByTheItem && caseQuantity != null && caseQuantity > 0)
            || (isSellingByTheItem && caseQuantity == null)
        val isSettingDefaultCaseQuantity = caseQuantity == null || caseQuantity == 1

        val isSettingValidNonNegativeMoq = minOrderQuantity == null || minOrderQuantity >= 0
        val isSettingValidOpenPackMoq = minOrderQuantity != null && minOrderQuantity >= 1

        return when {
            isSellingInOpenSizing && !isSettingDefaultCaseQuantity -> bothCaseSizeAndOpenSizingErrorKey(flavor)
            isSellingInOpenSizing && !isSettingValidOpenPackMoq -> invalidOpenSizingMoqErrorKey(flavor)
            isSellingByTheCaseOrByTheItem && !isSettingValidNonNegativeMoq -> "xlsx_bulk_uploader.error.case_pack_moq_negative"
            isSellingByTheCaseOrByTheItem && !isSettingValidCaseQuantity -> invalidCaseSizeErrorKey(flavor)
            isSellingInCases && minOrderQuantity != null && caseQuantity == null -> moqWithoutCaseSizeErrorKey(flavor)
            else -> null
        }
    }

    private fun bothCaseSizeAndOpenSizingErrorKey(flavor: Flavor): String {
        return when (flavor) {
            Flavor.MOQ_TYPE -> "xlsx_bulk_uploader.error.open_pack_with_case_quantity"
            Flavor.SELLING_METHOD -> "xlsx_bulk_uploader.error.open_sizing_with_case_size"
        }
    }

    private fun invalidOpenSizingMoqErrorKey(flavor: Flavor): String {
        return when (flavor) {
            Flavor.MOQ_TYPE -> "xlsx_bulk_uploader.error.open_pack_moq_bigger_than_one"
            Flavor.SELLING_METHOD -> "xlsx_bulk_uploader.error.open_sizing_moq_bigger_than_one"
        }
    }

    private fun invalidCaseSizeErrorKey(flavor: Flavor): String {
        return when (flavor) {
            Flavor.MOQ_TYPE -> "xlsx_bulk_uploader.error.case_pack_case_quantity_bigger_than_one"
            Flavor.SELLING_METHOD -> "xlsx_bulk_uploader.error.case_size_at_least_one"
        }
    }

    private fun moqWithoutCaseSizeErrorKey(flavor: Flavor): String {
        return when (flavor) {
            Flavor.MOQ_TYPE -> "xlsx_bulk_uploader.error.case_pack_moq_no_case_qty"
            Flavor.SELLING_METHOD -> "xlsx_bulk_uploader.error.selling_by_case_moq_no_case_size"
        }
    }
}

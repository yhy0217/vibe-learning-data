package com.faire.catalogs.bulk_products.errors.service

import com.faire.preorder.PreorderConstants
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type

private const val ERROR = "xlsx_bulk_uploader.error."
private const val CSV_COLUMN_ERROR = "backend_csv.column_validation.error."
private const val PRODUCT_VALIDATION = "product.validation."
private const val PRODUCT_DELETION = "ProductDeletionException."

internal fun interface SheetArgValues {
    fun valuesFor(sheetArg: SharedErrorKeyOverride.SheetArg): List<Any>?
}

internal enum class SharedErrorKeyOverride(
    val sharedKey: String,
    val bulkKey: String,
    val argNames: List<String> = listOf(),
    val type: Type? = null,
    val serviceErrorCode: String? = type?.let { ProductValidationException(it).errorCode },
    val serviceErrorCodeFormatArgs: List<Any> = listOf(),
    val sheetArg: SheetArg? = null,
) {
    CSV_MAX_LENGTH("${CSV_COLUMN_ERROR}max_length", "${ERROR}max_length", listOf("column", "maxLength")),
    CSV_VALID_BOOLEAN_VALUE(
        "${CSV_COLUMN_ERROR}valid_boolean_value",
        "${ERROR}valid_boolean_value",
        listOf("value", "column", "trueValue", "falseValue"),
    ),
    CSV_VALID_DATA_OPTION(
        "${CSV_COLUMN_ERROR}valid_data_option",
        "${ERROR}valid_data_option",
        listOf("value", "column", "tab"),
    ),
    CSV_VALID_DATE("${CSV_COLUMN_ERROR}valid_date", "${ERROR}valid_date", listOf("value", "column")),
    CSV_VALID_NUMERIC("${CSV_COLUMN_ERROR}valid_numeric", "${ERROR}valid_numeric", listOf("value", "column")),
    CSV_NEGATIVE_NUMERIC("${CSV_COLUMN_ERROR}negative_numeric", "${ERROR}measurement_negative", listOf("header")),
    CSV_VALID_NUMERIC_RANGE(
        "${CSV_COLUMN_ERROR}valid_numeric_range",
        "${ERROR}valid_numeric_range",
        listOf("column", "max"),
    ),
    CSV_VALID_PRICE("${CSV_COLUMN_ERROR}valid_price", "${ERROR}valid_price", listOf("value", "column")),
    CASE_QUANTITY_NON_POSITIVE(Type.CASE_QUANTITY_NON_POSITIVE, "${ERROR}case_quantity_needs_to_be_positive"),
    CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS(
        Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS,
        "${ERROR}custom_lead_time_requires_active_customizations",
    ),
    CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG(
        Type.CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG,
        "${ERROR}customization_allowed_value_too_long",
        listOf("maxLength"),
    ),
    CUSTOMIZATION_ALLOWED_VALUES_REQUIRED(
        Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED,
        "${ERROR}customization_allowed_values_required",
    ),
    CUSTOMIZATION_CHARGE_IS_MISSING(Type.CUSTOMIZATION_CHARGE_IS_MISSING, "${ERROR}customization_charge_is_missing"),
    CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION(
        Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
        "${ERROR}customization_charge_on_required_customization",
    ),
    CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES(
        Type.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES,
        "${ERROR}customization_disallowed_allowed_values",
    ),
    CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES(
        Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES,
        "${ERROR}customization_duplicate_allowed_values",
    ),
    CUSTOMIZATION_FIELD_NAME_MISSING(Type.CUSTOMIZATION_FIELD_NAME_MISSING, "${ERROR}customization_field_name_missing"),
    CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS(
        Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS,
        "${ERROR}customization_too_many_active_fields",
        listOf("maxFields"),
    ),
    CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES(
        Type.CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES,
        "${ERROR}customization_too_many_allowed_values",
        listOf("maxChoices"),
    ),
    CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES(
        "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES",
        "${ERROR}delete_blocked_by_open_invoice",
        listOf("invoices"),
    ),
    CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY(
        "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY",
        "${ERROR}delete_blocked_by_open_invoice",
        listOf("invoices"),
    ),
    EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE(
        Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE,
        "${ERROR}expected_ship_date_before_order_by_date",
    ),
    EXPECTED_SHIP_DATE_END_IS_BEFORE_START(
        Type.EXPECTED_SHIP_DATE_END_IS_BEFORE_START,
        "${ERROR}expected_ship_date_end_is_before_start",
    ),
    EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST(
        Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST,
        "${ERROR}expected_ship_date_start_is_in_the_past",
    ),
    INVALID_CUSTOMIZATION_MAX_CHARS(
        Type.INVALID_CUSTOMIZATION_MAX_CHARS,
        "${ERROR}invalid_customization_max_chars",
        listOf("min", "max"),
    ),
    MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER(
        Type.MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER,
        "${ERROR}moq_not_multiple_of_case_size",
    ),
    NAME_TOO_LONG(Type.NAME_TOO_LONG, "${ERROR}name_is_too_long"),
    NAME_IS_MISSING(Type.NAME_IS_MISSING, "${ERROR}name_missing"),
    NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE(
        Type.NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE,
        "${ERROR}numeric_attribute_value_out_of_range",
        listOf("min", "max"),
    ),
    OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING(
        Type.OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING,
        "${ERROR}open_sizing_mutually_exclusive_with_case_sizing",
    ),
    ORDER_BY_DATE_IS_IN_THE_PAST(Type.ORDER_BY_DATE_IS_IN_THE_PAST, "${ERROR}order_by_date_is_in_the_past"),
    PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE(
        Type.PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE,
        "${ERROR}percent_attribute_value_out_of_range",
    ),
    PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE(
        Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE,
        "${ERROR}preorderable_needs_expected_ship_date",
    ),
    PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE(
        Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE,
        "${ERROR}image_required_for_active_products",
    ),
    RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE(
        "${PRODUCT_VALIDATION}retail_price_needs_to_be_between_wholesale_multiple",
        "${ERROR}retail_price_needs_to_be_between_wholesale_multiple",
        listOf("retailPrice", "minMultiple", "maxMultiple", "wholesalePrice"),
        Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
    ),
    STRING_ATTRIBUTE_VALUE_TOO_LONG(
        Type.STRING_ATTRIBUTE_VALUE_TOO_LONG,
        "${ERROR}string_attribute_value_too_long",
        listOf("maxLength"),
    ),
    TESTER_PRICE_AMOUNT_MISSING(Type.TESTER_PRICE_AMOUNT_MISSING, "${ERROR}tester_price_amount_missing"),
    GTIN_INCORRECT_LENGTH(Type.GTIN_INCORRECT_LENGTH, "${ERROR}gtin_incorrect_length"),
    GTIN_INVALID_CHECK_DIGIT(Type.GTIN_INVALID_CHECK_DIGIT, "${ERROR}gtin_invalid_check_digit"),
    GTIN_NON_NUMERIC(Type.GTIN_NON_NUMERIC, "${ERROR}gtin_non_numeric"),
    NO_OPTION_PRICING_IN_USD(Type.NO_OPTION_PRICING_IN_USD, "${ERROR}no_pricing_in_usd"),
    PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED(
        Type.PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED,
        "${ERROR}prepack_option_cannot_have_variation_updated",
    ),
    OPTION_TARIFF_CODE_TOO_LONG(
        Type.OPTION_TARIFF_CODE_TOO_LONG,
        "${ERROR}tariff_code_too_long",
        listOf("tariffCode", "maxLength"),
    ),
    NAME_CONTAINS_HTML(Type.NAME_CONTAINS_HTML, "${ERROR}name_contains_html"),
    PRE_ORDERABLE_CANNOT_BE_BACKORDERED(
        Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
        "${ERROR}preorder_cannot_be_backordered",
    ),
    EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE(
        sharedKey = "${PRODUCT_VALIDATION}expected_ship_date_end_too_far_into_the_future",
        bulkKey = "${ERROR}ship_date_too_far_in_future",
        argNames = listOf("years"),
        type = Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE,
        serviceErrorCodeFormatArgs = listOf(PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER),
    ),
    WHOLESALE_PRICE_IS_NON_POSITIVE(
        sharedKey = "${PRODUCT_VALIDATION}wholesale_price_is_non_positive",
        bulkKey = "${ERROR}price_not_positive",
        type = Type.WHOLESALE_PRICE_IS_NON_POSITIVE,
        sheetArg = SheetArg.NON_POSITIVE_WHOLESALE_PRICE_COLUMN,
    ),
    RETAIL_PRICE_IS_NON_POSITIVE(
        sharedKey = "${PRODUCT_VALIDATION}retail_price_is_non_positive",
        bulkKey = "${ERROR}price_not_positive",
        type = Type.RETAIL_PRICE_IS_NON_POSITIVE,
        sheetArg = SheetArg.NON_POSITIVE_RETAIL_PRICE_COLUMN,
    ),
    RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED(
        sharedKey = "${PRODUCT_VALIDATION}retail_price_exceeds_maximum_price",
        bulkKey = "${ERROR}retail_price_over_max",
        type = Type.RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED,
        sheetArg = SheetArg.RETAIL_PRICE_OVER_MAX,
    ),
    COUNTERFEIT_PRODUCT(
        sharedKey = "${PRODUCT_VALIDATION}counterfeit_product",
        bulkKey = "${ERROR}counterfeit_product",
        serviceErrorCode = "ProductValidationException.COUNTERFEIT_PRODUCT",
    ),
    INVALID_HS6_TARIFF_CODE(
        sharedKey = "ProductTariffInformationUpdaterServiceException.INVALID_HS6_TARIFF_CODE",
        bulkKey = "${ERROR}invalid_hs6_tariff_code",
        serviceErrorCode = "ProductTariffInformationUpdaterServiceException.HS6_TARIFF_CODE_UPDATE_EXCEPTION",
        sheetArg = SheetArg.TARIFF_CODE,
    ),
    INVALID_OPTION_TARIFF_CODE(
        sharedKey = "product_option.validation.tariff_code_invalid",
        bulkKey = "${ERROR}invalid_hs6_tariff_code",
        serviceErrorCode = "ProductValidationException.OPTION_TARIFF_CODE_INVALID",
        sheetArg = SheetArg.TARIFF_CODE,
    ),
    ;

    constructor(type: Type, bulkKey: String, argNames: List<String> = listOf()) :
        this(type.localizationKey, bulkKey, argNames, type)

    enum class SheetArg(val argNames: List<String>) {
        TARIFF_CODE(listOf("code", "count")),
        NON_POSITIVE_WHOLESALE_PRICE_COLUMN(listOf("header")),
        NON_POSITIVE_RETAIL_PRICE_COLUMN(listOf("header")),
        RETAIL_PRICE_OVER_MAX(listOf("header", "max")),
    }

    companion object {
        private val bySharedKey = entries.associateBy { it.sharedKey }

        private val byServiceErrorCode: Map<String, SharedErrorKeyOverride> = entries
            .filter { it.argNames.size == it.serviceErrorCodeFormatArgs.size }
            .mapNotNull { override -> override.serviceErrorCode?.let { it to override } }
            .toMap()

        fun forSharedKey(sharedKey: String, formatArgs: List<Any>): SharedErrorKeyOverride? =
            bySharedKey[sharedKey]?.takeIf { it.argNames.size == formatArgs.size }

        fun forServiceErrorCode(serviceErrorCode: String): SharedErrorKeyOverride? =
            byServiceErrorCode[serviceErrorCode]
    }
}

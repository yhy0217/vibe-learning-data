package com.faire.catalogs.bulk_products.errors.service

import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CANNOT_CONTAIN_CUSTOMIZATIONS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CANNOT_HAVE_TESTERS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CONTAINS_DIFFERENT_PRICES
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.DUPLICATE_PREPACK
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MUST_CONTAIN_CONTINUOUS_SIZE
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CASE_QUANTITY_NON_POSITIVE
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_SHIP_DATE_END_IS_BEFORE_START
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_NON_NUMERIC
import com.faire.product.exceptions.ProductValidationException.Type.INVALID_CUSTOMIZATION_MAX_CHARS
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_TOO_LARGE
import com.faire.product.exceptions.ProductValidationException.Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD
import com.faire.product.exceptions.ProductValidationException.Type.NO_OPTION_PRICING_IN_USD
import com.faire.product.exceptions.ProductValidationException.Type.NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING
import com.faire.product.exceptions.ProductValidationException.Type.OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.product.exceptions.ProductValidationException.Type.PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.product.exceptions.ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.product.exceptions.ProductValidationException.Type.STRING_ATTRIBUTE_VALUE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.TESTER_PRICE_AMOUNT_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code

private const val ERROR = "xlsx_bulk_uploader.error."
private const val WARNING = "xlsx_bulk_uploader.warning."
private const val CSV_COLUMN_ERROR = "backend_csv.column_validation.error."
private const val PRODUCT_DELETION = "ProductDeletionException."

internal enum class BulkImportIssueCodeInfo(
    val code: Code,
    val keys: Set<String> = setOf(),
    val productValidationTypes: Set<ProductValidationException.Type> = setOf(),
    val prepackValidationTypes: Set<PrepackProductCollectionValidationException.Type> = setOf(),
    val catalogsServiceErrorCodes: Set<String> = setOf(),
) {
    FILE_UNREADABLE(
        code = Code.FILE_UNREADABLE,
        keys = setOf(
            "${ERROR}unreadable_document",
            "${ERROR}invalid_file_type",
            "${ERROR}strict_ooxml_not_supported",
            "${ERROR}error_reading_file",
            "${ERROR}n41_file_not_read",
        ),
    ),
    FILE_TEMPLATE_INVALID(
        code = Code.FILE_TEMPLATE_INVALID,
        keys = setOf(
            "${ERROR}missing_product_sheet",
            "${ERROR}missing_identifier_rows",
            "${ERROR}missing_key_column",
            "${ERROR}inventory_columns_error",
        ),
    ),
    FILE_UNKNOWN_COLUMN(
        code = Code.FILE_UNKNOWN_COLUMN,
        keys = setOf(
            "${ERROR}unidentified_columns",
            "${ERROR}deprecated_column_usage",
        ),
    ),
    FILE_NO_VALID_ROWS(code = Code.FILE_NO_VALID_ROWS, keys = setOf("${ERROR}no_valid_product_rows")),
    FILE_TRUNCATED(code = Code.FILE_TRUNCATED, keys = setOf("${WARNING}truncated_file")),
    CELL_INVALID_VALUE(
        code = Code.CELL_INVALID_VALUE,
        keys = setOf(
            "${ERROR}unparsable_cell",
            "${CSV_COLUMN_ERROR}valid_boolean_value",
            "${CSV_COLUMN_ERROR}valid_data_option",
            "${CSV_COLUMN_ERROR}valid_date",
            "${CSV_COLUMN_ERROR}valid_numeric",
            "${ERROR}fulfillment_barcode_in_use",
            "${ERROR}fulfillment_barcode_in_use_many",
            "${ERROR}too_many_fulfillment_barcodes",
            "${ERROR}fulfillment_barcode_invalid_characters",
            "${ERROR}translation_not_found",
        ),
    ),
    CELL_TOO_LONG(
        code = Code.CELL_TOO_LONG,
        keys = setOf(
            "${CSV_COLUMN_ERROR}max_length",
            "${ERROR}customization_name_too_long",
        ),
        productValidationTypes = setOf(
            NAME_TOO_LONG,
            STRING_ATTRIBUTE_VALUE_TOO_LONG,
        ),
    ),
    CELL_OUT_OF_RANGE(
        code = Code.CELL_OUT_OF_RANGE,
        keys = setOf(
            "${CSV_COLUMN_ERROR}negative_numeric",
            "${CSV_COLUMN_ERROR}valid_numeric_range",
            "${ERROR}incorrect_product_date_fields",
        ),
        productValidationTypes = setOf(
            PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE,
            NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE,
        ),
    ),
    CELL_UNIT_MISSING(
        code = Code.CELL_UNIT_MISSING,
        keys = setOf(
            "${ERROR}dimension_value_with_no_units",
            "${ERROR}weight_value_with_no_units",
        ),
    ),
    CELL_CODE_INVALID(
        code = Code.CELL_CODE_INVALID,
        keys = setOf(
            "xlsx_bulk_uploader.column_validation.error.gtin_invalid",
            "xlsx_bulk_uploader.column_validation.error.tariff_number_of_digits",
            "xlsx_bulk_uploader.column_validation.error.tariff_only_digits",
        ),
        productValidationTypes = setOf(
            GTIN_INCORRECT_LENGTH,
            GTIN_INVALID_CHECK_DIGIT,
            GTIN_NON_NUMERIC,
            OPTION_TARIFF_CODE_TOO_LONG,
        ),
    ),
    ID_NAME_MISSING(code = Code.ID_NAME_MISSING, productValidationTypes = setOf(NAME_IS_MISSING)),
    ID_NAME_EXISTS(code = Code.ID_NAME_EXISTS, keys = setOf("${ERROR}product_name_exists")),
    ID_ROWS_NOT_CONTIGUOUS(code = Code.ID_ROWS_NOT_CONTIGUOUS, keys = setOf("${ERROR}non_contiguous_rows")),
    ID_TOKEN_UNKNOWN(
        code = Code.ID_TOKEN_UNKNOWN,
        keys = setOf(
            "${ERROR}product_token_not_for_brand",
            "${ERROR}product_token_from_another_shop",
            "${ERROR}product_not_for_brand",
            "${ERROR}product_not_found",
        ),
    ),
    ID_TOKEN_DELETED(code = Code.ID_TOKEN_DELETED, keys = setOf("${ERROR}deleted_product_edit")),
    ID_DELETE_CONFLICT(
        code = Code.ID_DELETE_CONFLICT,
        keys = setOf(
            "${ERROR}cannot_delete_new_product",
            "${ERROR}cannot_delete_added_option",
            "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES",
            "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY",
        ),
        catalogsServiceErrorCodes = setOf(
            "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES",
            "${PRODUCT_DELETION}CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY",
        ),
    ),
    GROUP_FIELD_INCONSISTENT(
        code = Code.GROUP_FIELD_INCONSISTENT,
        keys = setOf(
            "${ERROR}inconsistent_product_fields",
            "${ERROR}product_name_used_twice",
        ),
    ),
    GROUP_REQUIRED_MISSING(
        code = Code.GROUP_REQUIRED_MISSING,
        keys = setOf(
            "${ERROR}missing_required_field",
            "${ERROR}customization_charge_is_missing",
            "${ERROR}customization_fields_missing",
        ),
        productValidationTypes = setOf(CUSTOMIZATION_CHARGE_IS_MISSING),
    ),
    GROUP_PAIRED_FIELDS(
        code = Code.GROUP_PAIRED_FIELDS,
        keys = setOf(
            "${ERROR}both_columns_must_be_same_parity",
            "${ERROR}need_both_country_price_columns",
        ),
    ),
    GROUP_CUSTOMIZATION_LEGACY_CONFLICT(
        code = Code.GROUP_CUSTOMIZATION_LEGACY_CONFLICT,
        keys = setOf("${ERROR}customization_legacy_conflict"),
    ),
    OPTION_STRUCTURE_CHANGED(
        code = Code.OPTION_STRUCTURE_CHANGED,
        keys = setOf(
            "${ERROR}cannot_add_or_remove_options",
            "${ERROR}cannot_modify_options",
            "${ERROR}cannot_reorder_options",
            "${ERROR}duplicate_option_values",
            "${ERROR}no_option_names",
            "${ERROR}option_name_repeated",
            "${ERROR}option_names_differ",
            "${ERROR}option_values_missing",
        ),
    ),
    OPTION_ALL_DELETED(code = Code.OPTION_ALL_DELETED, keys = setOf("${ERROR}cannot_delete_all_options")),
    OPTION_LIMIT_EXCEEDED(
        code = Code.OPTION_LIMIT_EXCEEDED,
        keys = setOf(
            "${ERROR}exceeded_max_options",
            "${ERROR}option_values_too_long",
        ),
    ),
    OPTION_TESTERS_NEED_ALL(
        code = Code.OPTION_TESTERS_NEED_ALL,
        keys = setOf("${ERROR}must_include_all_options_for_testers"),
    ),
    SELLING_CASE_MOQ_INVALID(
        code = Code.SELLING_CASE_MOQ_INVALID,
        keys = setOf(
            "${ERROR}by_the_item_case_size_not_one",
            "${ERROR}case_pack_case_quantity_bigger_than_one",
            "${ERROR}case_pack_moq_negative",
            "${ERROR}case_pack_moq_no_case_qty",
            "${ERROR}case_size_at_least_one",
            "${ERROR}open_pack_moq_bigger_than_one",
            "${ERROR}open_pack_with_case_quantity",
            "${ERROR}open_packs_require_size_option",
            "${ERROR}open_sizing_moq_bigger_than_one",
            "${ERROR}open_sizing_with_case_size",
            "${ERROR}selling_by_case_moq_no_case_size",
        ),
        productValidationTypes = setOf(
            CASE_QUANTITY_NON_POSITIVE,
            OPEN_SIZING_ONLY_FOR_PRODUCT_WITH_SIZE_VARIANTS,
            OPEN_SIZING_MUTUALLY_EXCLUSIVE_WITH_CASE_PACKING,
            MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER,
            MIN_ORDER_QTY_CANNOT_BE_NEGATIVE,
            MIN_ORDER_QTY_TOO_LARGE,
        ),
    ),
    PRICE_MISSING(
        code = Code.PRICE_MISSING,
        keys = setOf(
            "${ERROR}missing_mandatory_prices_shop_currency",
            "${ERROR}missing_mandatory_prices",
        ),
        productValidationTypes = setOf(
            NO_OPTION_PRICING_IN_CURRENCY_OR_USD,
            NO_OPTION_PRICING_IN_USD,
            TESTER_PRICE_AMOUNT_MISSING,
        ),
    ),
    PRICE_RATIO_INVALID(
        code = Code.PRICE_RATIO_INVALID,
        productValidationTypes = setOf(RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE),
    ),
    PRICE_MALFORMED(code = Code.PRICE_MALFORMED, keys = setOf("${CSV_COLUMN_ERROR}valid_price")),
    DATE_ORDER_INVALID(
        code = Code.DATE_ORDER_INVALID,
        keys = setOf(
            "${ERROR}order_by_date_after_ship_start_date",
            "${ERROR}ship_end_date_without_ship_start_date",
        ),
        productValidationTypes = setOf(
            EXPECTED_SHIP_DATE_END_IS_BEFORE_START,
            EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE,
        ),
    ),
    DATE_PAST_PUBLISH_ONLY(
        code = Code.DATE_PAST_PUBLISH_ONLY,
        productValidationTypes = setOf(
            EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST,
            ORDER_BY_DATE_IS_IN_THE_PAST,
            PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE,
        ),
    ),
    DATE_LIFECYCLE_CONFLICT(
        code = Code.DATE_LIFECYCLE_CONFLICT,
        keys = setOf("${ERROR}restock_date_needs_published_status"),
    ),
    IMAGE_FILE_UNMATCHED(
        code = Code.IMAGE_FILE_UNMATCHED,
        keys = setOf(
            "${ERROR}failed_to_match_image_file_name",
            "${ERROR}missing_image_files",
            "${ERROR}could_not_reconcile_images",
        ),
    ),
    IMAGE_FETCH_FAILED(
        code = Code.IMAGE_FETCH_FAILED,
        keys = setOf(
            "${ERROR}failed_to_fetch_image",
            "${ERROR}image_url_bad_response",
            "${ERROR}image_url_folder",
            "${ERROR}image_url_proxy_fallback_bad_response",
            "${ERROR}image_url_share_link_unreadable",
            "${ERROR}image_url_unservable_host",
            "${ERROR}image_url_too_many_redirects",
            "${ERROR}invalid_url",
            "${ERROR}image_unexpected_error",
        ),
    ),
    IMAGE_INVALID_FILE(
        code = Code.IMAGE_INVALID_FILE,
        keys = setOf(
            "${ERROR}unsupported_image_type",
            "${ERROR}unsupported_image_type_with_webp",
            "${ERROR}image_size_too_large",
            "${ERROR}image_dimension_too_large",
        ),
    ),
    IMAGE_REQUIRED(
        code = Code.IMAGE_REQUIRED,
        keys = setOf("${ERROR}image_required_for_active_products"),
        productValidationTypes = setOf(PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE),
    ),
    PREPACK_SYNTAX_INVALID(
        code = Code.PREPACK_SYNTAX_INVALID,
        keys = setOf(
            "${ERROR}invalid_prepack_syntax",
            "${ERROR}prepack_must_have_continuous_sizes",
            "${ERROR}prepacks_disagree_size_order",
        ),
        prepackValidationTypes = setOf(MUST_CONTAIN_CONTINUOUS_SIZE),
    ),
    PREPACK_DUPLICATE(
        code = Code.PREPACK_DUPLICATE,
        keys = setOf("${ERROR}duplicate_prepack_rows"),
        prepackValidationTypes = setOf(DUPLICATE_PREPACK),
    ),
    PREPACK_OPTION_CONFLICT(
        code = Code.PREPACK_OPTION_CONFLICT,
        keys = setOf(
            "${ERROR}prepack_options_duplicated",
            "${ERROR}prepack_options_mismatched_case_dimension_units",
            "${ERROR}prepack_options_mismatched_case_heights",
            "${ERROR}prepack_options_mismatched_case_lengths",
            "${ERROR}prepack_options_mismatched_case_weight_units",
            "${ERROR}prepack_options_mismatched_case_weights",
            "${ERROR}prepack_options_mismatched_case_widths",
            "${ERROR}prepack_options_mismatched_heights",
            "${ERROR}prepack_options_mismatched_item_dimension_units",
            "${ERROR}prepack_options_mismatched_item_heights",
            "${ERROR}prepack_options_mismatched_item_lengths",
            "${ERROR}prepack_options_mismatched_item_weight_units",
            "${ERROR}prepack_options_mismatched_item_weights",
            "${ERROR}prepack_options_mismatched_item_widths",
            "${ERROR}prepack_options_mismatched_lengths",
            "${ERROR}prepack_options_mismatched_prices",
            "${ERROR}prepack_options_mismatched_skus",
            "${ERROR}prepack_options_mismatched_tariff_codes",
            "${ERROR}prepack_options_mismatched_weights",
            "${ERROR}prepack_options_mismatched_widths",
        ),
        prepackValidationTypes = setOf(CONTAINS_DIFFERENT_PRICES),
    ),
    PREPACK_UNSUPPORTED(
        code = Code.PREPACK_UNSUPPORTED,
        keys = setOf(
            "${ERROR}prepack_inventory",
            "${ERROR}prepacks_no_customizations",
            "${ERROR}prepacks_no_testers",
            "xslx_bulk_uploader.error.prepack_restock_date",
        ),
        productValidationTypes = setOf(PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED),
        prepackValidationTypes = setOf(
            CANNOT_CONTAIN_CUSTOMIZATIONS,
            CANNOT_HAVE_TESTERS,
        ),
    ),
    PREPACK_WRITE_FAILED(code = Code.PREPACK_WRITE_FAILED, keys = setOf("${ERROR}prepacks")),
    DRAFT_MISSING_IMAGE(
        code = Code.DRAFT_MISSING_IMAGE,
        keys = setOf("${WARNING}saved_as_draft_missing_image", "${WARNING}requested_draft_missing_image"),
    ),
    DRAFT_MISSING_PRICES(
        code = Code.DRAFT_MISSING_PRICES,
        keys = setOf("${WARNING}saved_as_draft_missing_prices", "${WARNING}requested_draft_missing_prices"),
    ),
    DRAFT_PAST_SHIP_DATE(
        code = Code.DRAFT_PAST_SHIP_DATE,
        keys = setOf("${WARNING}saved_as_draft_past_ship_date", "${WARNING}requested_draft_past_ship_date"),
    ),
    DRAFT_OPTION_MISMATCH(
        code = Code.DRAFT_OPTION_MISMATCH,
        keys = setOf(
            "${WARNING}saved_as_draft_option_mismatch",
            "${WARNING}requested_draft_option_mismatch",
            "${WARNING}kept_existing_option_name",
            "${WARNING}kept_existing_option_value",
        ),
    ),
    DRAFT_CASE_SIZE_NOT_ONE(
        code = Code.DRAFT_CASE_SIZE_NOT_ONE,
        keys = setOf(
            "${WARNING}saved_as_draft_case_size_not_one",
            "${WARNING}requested_draft_case_size_not_one",
            "${WARNING}kept_existing_case_size_not_one",
        ),
    ),
    DRAFT_IMAGE_SKIPPED(
        code = Code.DRAFT_IMAGE_SKIPPED,
        keys = setOf(
            "${WARNING}saved_as_draft_image_skipped",
            "${WARNING}requested_draft_image_skipped",
            "${WARNING}image_skipped_current_images_kept",
        ),
    ),
    DRAFT_INVALID_VALUE(
        code = Code.DRAFT_INVALID_VALUE,
        keys = setOf(
            "${WARNING}saved_as_draft_invalid_value",
            "${WARNING}requested_draft_invalid_value",
            "${WARNING}kept_existing_invalid_value",
        ),
    ),
    DRAFT_VALUE_TOO_LONG(
        code = Code.DRAFT_VALUE_TOO_LONG,
        keys = setOf(
            "${WARNING}saved_as_draft_value_too_long",
            "${WARNING}requested_draft_value_too_long",
            "${WARNING}kept_existing_value_too_long",
        ),
    ),
    DRAFT_PRICE_RATIO(code = Code.DRAFT_PRICE_RATIO, keys = setOf("${WARNING}saved_as_draft_price_ratio")),
    DRAFT_PAST_ORDER_BY_DATE(
        code = Code.DRAFT_PAST_ORDER_BY_DATE,
        keys = setOf("${WARNING}saved_as_draft_past_order_by_date"),
    ),
    DRAFT_MISSING_SHIP_DATE(
        code = Code.DRAFT_MISSING_SHIP_DATE,
        keys = setOf("${WARNING}saved_as_draft_missing_ship_date"),
    ),
    DRAFT_PREPACK_NOT_SAVED(
        code = Code.DRAFT_PREPACK_NOT_SAVED,
        keys = setOf("${WARNING}saved_as_draft_prepack_not_saved", "${WARNING}requested_draft_prepack_not_saved"),
    ),
    /** Photos matched by file name may be wrong, so the product stays a draft until the brand reviews them. */
    DRAFT_IMAGE_MATCHED(code = Code.DRAFT_IMAGE_MATCHED, keys = setOf("${WARNING}saved_as_draft_image_matched")),
    NOTE_SELLING_METHOD_CONVERTED(
        code = Code.NOTE_SELLING_METHOD_CONVERTED,
        keys = setOf("${WARNING}by_the_case_converted_to_by_the_item"),
    ),
    NOTE_INVENTORY_STALE(code = Code.NOTE_INVENTORY_STALE, keys = setOf("${WARNING}inventory_change")),
    NOTE_TAXONOMY_UNRESOLVED(code = Code.NOTE_TAXONOMY_UNRESOLVED, keys = setOf("${WARNING}no_taxonomy_type")),
    NOTE_TRANSLATION_IGNORED(
        code = Code.NOTE_TRANSLATION_IGNORED,
        keys = setOf(
            "${WARNING}translation_override_locales_must_be_catalog_locales",
            "${WARNING}translation_override_updated_for_default_locale_but_not_for_other_locales",
        ),
    ),
    NOTE_LISTING_QUALITY(code = Code.NOTE_LISTING_QUALITY),
    NOTE_DESCRIPTION_UNIFIED(code = Code.NOTE_DESCRIPTION_UNIFIED, keys = setOf("${WARNING}description_unified")),
    SYS_TIMEOUT(code = Code.SYS_TIMEOUT, keys = setOf("${ERROR}timeout_product_error")),
    SYS_UNEXPECTED(
        code = Code.SYS_UNEXPECTED,
        keys = setOf(
            "${ERROR}generic_product_error",
            "${ERROR}image_save_failed",
            "${ERROR}stale_chunk",
        ),
    ),
    SYS_SIBLING_FAILED(code = Code.SYS_SIBLING_FAILED, keys = setOf("${ERROR}error_in_chunk")),
    CATALOGS_VALIDATION(
        code = Code.CATALOGS_VALIDATION,
        keys = setOf("${ERROR}custom_lead_time_not_saved", "${ERROR}custom_lead_time_not_saved_unknown_reason"),
    ),
    CATALOGS_UNMAPPED(code = Code.CATALOGS_UNMAPPED, keys = setOf("${ERROR}unexpected_catalogs_error")),
    CUSTOMIZATION_NAME_MISSING(
        code = Code.CUSTOMIZATION_NAME_MISSING,
        keys = setOf("${ERROR}customization_name_missing"),
        productValidationTypes = setOf(CUSTOMIZATION_FIELD_NAME_MISSING),
    ),
    CUSTOMIZATION_OPTIONS_MISSING(
        code = Code.CUSTOMIZATION_OPTIONS_MISSING,
        keys = setOf("${ERROR}customization_options_missing"),
        productValidationTypes = setOf(CUSTOMIZATION_ALLOWED_VALUES_REQUIRED),
    ),
    CUSTOMIZATION_OPTIONS_NOT_ALLOWED(
        code = Code.CUSTOMIZATION_OPTIONS_NOT_ALLOWED,
        keys = setOf("${ERROR}customization_options_not_allowed"),
        productValidationTypes = setOf(CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES),
    ),
    CUSTOMIZATION_CHAR_LIMIT_NOT_ALLOWED(
        code = Code.CUSTOMIZATION_CHAR_LIMIT_NOT_ALLOWED,
        keys = setOf("${ERROR}customization_char_limit_not_allowed"),
    ),
    CUSTOMIZATION_OPTIONS_INVALID(
        code = Code.CUSTOMIZATION_OPTIONS_INVALID,
        keys = setOf(
            "${ERROR}customization_too_many_options",
            "${ERROR}customization_option_too_long",
            "${ERROR}customization_duplicate_options",
        ),
        productValidationTypes = setOf(
            CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES,
            CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG,
            CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES,
        ),
    ),
    CUSTOMIZATION_TOO_MANY_FIELDS(
        code = Code.CUSTOMIZATION_TOO_MANY_FIELDS,
        keys = setOf(
            "${ERROR}customization_too_many_fields",
            "${ERROR}single_customization_only",
        ),
        productValidationTypes = setOf(CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS),
    ),
    CUSTOMIZATION_DUPLICATE_NAMES(
        code = Code.CUSTOMIZATION_DUPLICATE_NAMES,
        keys = setOf("${ERROR}customization_duplicate_names"),
    ),
    CUSTOMIZATION_REQUIRED_WITH_CHARGE(
        code = Code.CUSTOMIZATION_REQUIRED_WITH_CHARGE,
        keys = setOf("${ERROR}customization_required_with_charge"),
        productValidationTypes = setOf(CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION),
    ),
    CUSTOMIZATION_LEAD_TIME_REQUIRES_FIELDS(
        code = Code.CUSTOMIZATION_LEAD_TIME_REQUIRES_FIELDS,
        keys = setOf("${ERROR}custom_lead_time_requires_customization"),
        productValidationTypes = setOf(CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS),
    ),
    NOTE_CUSTOMIZATION_NATIVE_APP_UNSUPPORTED(
        code = Code.NOTE_CUSTOMIZATION_NATIVE_APP_UNSUPPORTED,
        keys = setOf("${WARNING}customization_type_not_in_native_apps"),
    ),
    CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE(
        code = Code.CUSTOMIZATION_CHAR_LIMIT_OUT_OF_RANGE,
        keys = setOf("${ERROR}customization_char_limit_out_of_range"),
        productValidationTypes = setOf(INVALID_CUSTOMIZATION_MAX_CHARS),
    ),
    CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE(
        code = Code.CUSTOMIZATION_MOQ_NOT_MULTIPLE_OF_CASE_SIZE,
        keys = setOf("${ERROR}customization_moq_not_multiple_of_case_size"),
    ),
    CUSTOMIZATION_REQUIRED_MOQ_MISMATCH(
        code = Code.CUSTOMIZATION_REQUIRED_MOQ_MISMATCH,
        keys = setOf(
            "${ERROR}customization_required_moq_mismatch",
            "${ERROR}customization_required_moq_open_sizing",
        ),
        productValidationTypes = setOf(MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION),
    ),
    ;

    companion object {
        private val codesByKey: Map<String, Code> = entries
            .flatMap { info -> info.keys.map { key -> key to info.code } }
            .toMap()

        private val productCodes: Map<ProductValidationException.Type, Code> = entries
            .flatMap { info -> info.productValidationTypes.map { type -> type to info.code } }
            .toMap()

        private val prepackCodes: Map<PrepackProductCollectionValidationException.Type, Code> = entries
            .flatMap { info -> info.prepackValidationTypes.map { type -> type to info.code } }
            .toMap()

        private val catalogsCodesByKey: Map<String, Code> = buildMap {
            for (type in ProductValidationException.Type.entries) {
                put(type.localizationKey, productCodes[type] ?: Code.CATALOGS_VALIDATION)
            }
            for (type in PrepackProductCollectionValidationException.Type.entries) {
                type.localizationKey?.let { put(it, prepackCodes[type] ?: Code.CATALOGS_VALIDATION) }
            }
        }

        private val catalogsCodesByServiceErrorCode: Map<String, Code> = buildMap {
            for (issueCodeInfo in BulkImportIssueCodeInfo.entries) {
                for (serviceErrorCode in issueCodeInfo.catalogsServiceErrorCodes) put(serviceErrorCode, issueCodeInfo.code)
            }
            for (type in ProductValidationException.Type.entries) {
                put(ProductValidationException(type).errorCode, productCodes[type] ?: Code.CATALOGS_VALIDATION)
            }
            for (type in PrepackProductCollectionValidationException.Type.entries) {
                put(
                    PrepackProductCollectionValidationException(type).errorCode,
                    prepackCodes[type] ?: Code.CATALOGS_VALIDATION,
                )
            }
            for (override in SharedErrorKeyOverride.entries) {
                override.serviceErrorCode?.let { putIfAbsent(it, Code.CATALOGS_VALIDATION) }
            }
        }

        private val sharedKeyOverrideCodes: Map<String, Code> = SharedErrorKeyOverride.entries.associate { override ->
            val code = override.serviceErrorCode?.let(catalogsCodesByServiceErrorCode::getValue)
                ?: codesByKey.getValue(override.sharedKey)
            override.bulkKey to code
        }

        fun codeForKey(key: String): Code? = codesByKey[key] ?: sharedKeyOverrideCodes[key]

        fun codeForServiceErrorCode(serviceErrorCode: String): Code? = catalogsCodesByServiceErrorCode[serviceErrorCode]

        fun codeForServiceExceptionKey(key: String): Code {
            return codeForKey(key) ?: catalogsCodesByKey[key] ?: Code.CATALOGS_UNMAPPED
        }
    }
}

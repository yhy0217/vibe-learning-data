package com.faire.catalogs.bulk_products

import com.faire.xlsx.columns.ColumnIdentifier

/**
 * Identifiers for columns in the product XLSX file.
 */
enum class ProductColumnIdentifier(override val value: String) : ColumnIdentifier {
    PRODUCT_TOKEN("info_product_token"),

    @Deprecated("Use localized columns like PRODUCT_NAME_ENGLISH")
    PRODUCT_NAME("info_product_name"),
    PRODUCT_TYPE("info_product_type"),
    CLEAN_PRODUCT_TYPE("product_type_clean"),
    TARGET_CUSTOMER("product_type_target_customer"),

    @Deprecated("Use localized columns like PRODUCT_DESCRIPTION_ENGLISH")
    PRODUCT_DESCRIPTION("info_product_description"),

    @Deprecated("Replaced with STATUS_V2")
    STATUS("info_status"),
    STATUS_V2("info_status_v2"),
    FABRIC_CONTENT("fabric_content"),
    CARE_INSTRUCTIONS("care_instructions"),
    SEASON("season"),
    PRIMARY_OCCASION("occasion_primary"),
    PRIMARY_AESTHETIC("aesthetic_primary"),
    PRIMARY_FIT("fit_primary"),
    SECONDARY_OCCASION("occasion_secondary"),
    SECONDARY_AESTHETIC("aesthetic_secondary"),
    SECONDARY_FIT("fit_secondary"),
    INSTRUCTIONS("instructions"),
    SKU("sku"),
    GTIN("gtin"),
    FULFILLMENT_BARCODE("fulfillment_barcode"),
    OPTION_STATUS("option_status"),
    OPTION_1_NAME("option_1_name"),
    OPTION_1_VALUE("option_1_value"),
    OPTION_2_NAME("option_2_name"),
    OPTION_2_VALUE("option_2_value"),
    OPTION_3_NAME("option_3_name"),
    OPTION_3_VALUE("option_3_value"),
    USD_PRICE_WHOLESALE("price_wholesale"),
    USD_PRICE_RETAIL("price_retail"),
    CAD_PRICE_WHOLESALE("canadian_price_wholesale"),
    CAD_PRICE_RETAIL("canadian_price_retail"),
    GBP_PRICE_WHOLESALE("uk_price_wholesale"),
    GBP_PRICE_RETAIL("uk_price_retail"),
    EUR_PRICE_WHOLESALE("eu_price_wholesale"),
    EUR_PRICE_RETAIL("eu_price_retail"),
    AUD_PRICE_WHOLESALE("australian_price_wholesale"),
    AUD_PRICE_RETAIL("australian_price_retail"),
    MXN_PRICE_WHOLESALE("mexican_price_wholesale"),
    MXN_PRICE_RETAIL("mexican_price_retail"),
    USD_TESTER_PRICE("tester_price"),
    CAD_TESTER_PRICE("canadian_tester_price"),
    GBP_TESTER_PRICE("uk_tester_price"),
    EUR_TESTER_PRICE("eu_tester_price"),
    AUD_TESTER_PRICE("australian_tester_price"),
    MXN_TESTER_PRICE("mexican_tester_price"),
    CASE_QUANTITY("case_quantity"),
    MINIMUM_ORDER_QUANTITY("minimum_order_quantity"),

    @Deprecated("Replaced with MIN_ORDER_QUANTITY_TYPE")
    PER_STYLE_MINIMUM_ORDER_QUANTITY("per_style_moq"),

    // TODO (FD-155854): Deprecate this MOQ Type field
    MIN_ORDER_QUANTITY_TYPE("moq_type"),
    SELLING_METHOD("selling_method"),
    OPTION_IMAGE("option_image"),
    // the images associated with a product during validation
    PRODUCT_IMAGES_FOR_VALIDATION("product_images_for_validation"),
    PRODUCT_IMAGES("product_images"), // the images associated with a product
    MADE_IN_COUNTRY("made_in_country"),
    PREORDERABLE("preorderable"),
    SHIP_BY_START_DATE("ship_by_start_date"),
    SHIP_BY_END_DATE("ship_by_end_date"),
    ORDER_BY_DATE("order_by_date"),
    HAS_CUSTOMIZATION("has_customization"),
    CUSTOMIZATION_INSTRUCTIONS("customization_instructions"),
    CUSTOMIZATION_INPUT_REQUIRED("customization_input_required"),
    CUSTOMIZATION_INPUT_LIMIT("customization_input_limit"),
    CUSTOMIZATION_MOQ("customization_moq"),
    USD_CUSTOMIZATION_CHARGE("customization_charge"),
    CAD_CUSTOMIZATION_CHARGE("canadian_customization_charge"),
    GBP_CUSTOMIZATION_CHARGE("uk_customization_charge"),
    EUR_CUSTOMIZATION_CHARGE("eu_customization_charge"),
    AUD_CUSTOMIZATION_CHARGE("australian_customization_charge"),
    MXN_CUSTOMIZATION_CHARGE("mexican_customization_charge"),
    CUSTOM_LEAD_TIME("custom_lead_time"),
    CUSTOM_FIELD_1_NAME("custom_field_1_name"),
    CUSTOM_FIELD_1_TYPE("custom_field_1_type"),
    CUSTOM_FIELD_1_OPTIONS("custom_field_1_options"),
    CUSTOM_FIELD_1_CHARACTER_LIMIT("custom_field_1_character_limit"),
    CUSTOM_FIELD_2_NAME("custom_field_2_name"),
    CUSTOM_FIELD_2_TYPE("custom_field_2_type"),
    CUSTOM_FIELD_2_OPTIONS("custom_field_2_options"),
    CUSTOM_FIELD_2_CHARACTER_LIMIT("custom_field_2_character_limit"),
    CUSTOM_FIELD_3_NAME("custom_field_3_name"),
    CUSTOM_FIELD_3_TYPE("custom_field_3_type"),
    CUSTOM_FIELD_3_OPTIONS("custom_field_3_options"),
    CUSTOM_FIELD_3_CHARACTER_LIMIT("custom_field_3_character_limit"),
    CUSTOM_FIELD_4_NAME("custom_field_4_name"),
    CUSTOM_FIELD_4_TYPE("custom_field_4_type"),
    CUSTOM_FIELD_4_OPTIONS("custom_field_4_options"),
    CUSTOM_FIELD_4_CHARACTER_LIMIT("custom_field_4_character_limit"),
    CUSTOM_FIELD_5_NAME("custom_field_5_name"),
    CUSTOM_FIELD_5_TYPE("custom_field_5_type"),
    CUSTOM_FIELD_5_OPTIONS("custom_field_5_options"),
    CUSTOM_FIELD_5_CHARACTER_LIMIT("custom_field_5_character_limit"),
    KEEP_ACTIVE_PAST_ORDER_BY_DATE("keep_active"),

    @Deprecated("No longer supported")
    BEST_SELLER("best_seller"),
    TARIFF_CODE("tariff_code"),

    // TODO (FD-155854): Deprecate these weights and dims fields
    WEIGHT("weight"),
    LENGTH("length"),
    HEIGHT("height"),
    WIDTH("width"),
    ITEM_WEIGHT("item_weight"),
    ITEM_WEIGHT_UNIT("item_weight_unit"),
    ITEM_LENGTH("item_length"),
    ITEM_WIDTH("item_width"),
    ITEM_HEIGHT("item_height"),
    ITEM_DIMENSIONS_UNIT("item_dimensions_unit"),
    CASE_WEIGHT("case_weight"),
    CASE_WEIGHT_UNIT("case_weight_unit"),
    CASE_LENGTH("case_length"),
    CASE_WIDTH("case_width"),
    CASE_HEIGHT("case_height"),
    CASE_DIMENSIONS_UNIT("case_dimensions_unit"),
    CASE_PACKAGE_WEIGHT("case_package_weight"),
    CASE_PACKAGE_WEIGHT_UNIT("case_package_weight_unit"),
    CASE_PACKAGE_LENGTH("case_package_length"),
    CASE_PACKAGE_WIDTH("case_package_width"),
    CASE_PACKAGE_HEIGHT("case_package_height"),
    CASE_PACKAGE_DIMENSIONS_UNIT("case_package_dimensions_unit"),
    PACKAGED_WEIGHT("packaged_weight"),
    PACKAGED_WEIGHT_UNIT("packaged_weight_unit"),
    PACKAGED_LENGTH("packaged_length"),
    PACKAGED_WIDTH("packaged_width"),
    PACKAGED_HEIGHT("packaged_height"),
    PACKAGED_DIMENSIONS_UNIT("packaged_dimensions_unit"),
    CONTINUE_SELLING_OUT_OF_STOCK("continue_selling_when_out_of_stock"),
    RESTOCK_DATE("restock_date"),

    @Deprecated("No longer supported. Use ON_HAND_INVENTORY instead.")
    INVENTORY("inventory"), // available inventory

    @Deprecated("No longer supported. Use ORIGINAL_ON_HAND_INVENTORY instead.")
    INVENTORY_ORIGINAL("inventory_original"), // the original inventory when downloaded
    ON_HAND_INVENTORY("on_hand_inventory"),
    ON_HAND_INVENTORY_ORIGINAL("on_hand_inventory_original"), // the original inventory when downloaded
    FAIRE_MANAGED_ON_HAND("faire_managed_on_hand"),
    REDUCED_TAX_RATE("reduced_tax_rate"),
    PRODUCT_NAME_ENGLISH("product_name_english"),
    PRODUCT_NAME_FRENCH("product_name_french"),
    PRODUCT_NAME_GERMAN("product_name_german"),
    PRODUCT_NAME_ITALIAN("product_name_italian"),
    PRODUCT_NAME_SPANISH("product_name_spanish"),
    PRODUCT_NAME_DUTCH("product_name_dutch"),
    PRODUCT_NAME_PORTUGUESE("product_name_portuguese"),
    PRODUCT_NAME_SWEDISH("product_name_swedish"),
    PRODUCT_NAME_DANISH("product_name_danish"),
    PRODUCT_NAME_POLISH("product_name_polish"),
    PRODUCT_DESCRIPTION_ENGLISH("product_description_english"),
    PRODUCT_DESCRIPTION_FRENCH("product_description_french"),
    PRODUCT_DESCRIPTION_GERMAN("product_description_german"),
    PRODUCT_DESCRIPTION_ITALIAN("product_description_italian"),
    PRODUCT_DESCRIPTION_SPANISH("product_description_spanish"),
    PRODUCT_DESCRIPTION_DUTCH("product_description_dutch"),
    PRODUCT_DESCRIPTION_PORTUGUESE("product_description_portuguese"),
    PRODUCT_DESCRIPTION_SWEDISH("product_description_swedish"),
    PRODUCT_DESCRIPTION_DANISH("product_description_danish"),
    PRODUCT_DESCRIPTION_POLISH("product_description_polish"),
    DIET_V2("attr_diet"),
    PRODUCTION_V2("attr_production"),
    STORAGE_V2("attr_storage"),
    SHELF_LIFE_V2("attr_shelf_life"),
    ALLERGENS_V2("attr_allergens"),
    COLOR("attr_color"),
    THEME("attr_theme"),
    OCCASION("attr_occasion"),
    AESTHETIC("attr_aesthetic"),
    FIT("attr_fit"),
    MATERIAL("attr_material"),
    STONE_TYPE("attr_stone_type"),
    STYLE("attr_style"),
    IS_SET("attr_is_set"),
    BEAUTY_CONCERNS("attr_beauty_concerns"),
    SIZE("attr_size"),
    INGREDIENT_PREFERENCES("attr_ingredient_preferences"),
    FORMULATION_TYPE("attr_formulation_type"),
    FACE_MASK_TYPE("attr_face_mask_type"),
    FRAGRANCE_NOTES("attr_fragrance_notes"),
    FRAGRANCE_FAMILY("attr_fragrance_family"),
    MAKEUP_FINISH("attr_makeup_finish"),
    ALCOHOL_BY_VOLUME_V2("attr_alcohol_by_volume"),
    INGREDIENTS_V2("ingredients_v2"),
    PRODUCT_LANGUAGE("attr_product_language"),
    PRODUCT_MATERIALS("attr_eco_friendly__product_materials"),
    PRODUCT_PACKAGING("attr_eco_friendly__product_packaging"),
    PRODUCT_PRODUCTION("attr_eco_friendly__product_production"),

    /**
     * The exact style a brand's own system gives a product, carried from a converted brand file so that bulk image
     * upload can match photos named after it. Read-only: the importer accepts the column and does not save its
     * values. Distinct from [STYLE], which is a taxonomy attribute.
     */
    STYLE_CODE("info_style_code"),
    ;

    companion object {
        /**
         * Maximum length for the personalization / customization instructions column in bulk upload.
         * Kept in sync with the product editor limit for the same field.
         */
        const val CUSTOMIZATION_INSTRUCTIONS_MAX_LENGTH = 200
        const val CUSTOMIZATION_CHAR_LIMIT_MAX = 1000
        const val CUSTOMIZATION_FIELD_NAME_MAX_LENGTH = 70
        const val CUSTOMIZATION_OPTIONS_DELIMITER = ","
        const val CUSTOMIZATION_GROUP_COUNT = 5

        init {
            check(entries.distinctBy { it.value }.size == entries.size) {
                "Column identifiers have duplicate values"
            }
        }

        fun from(identifier: String?): ProductColumnIdentifier? {
            if (identifier.isNullOrEmpty()) return null

            return entries.singleOrNull { it.value == identifier }
        }

        const val COLUMN_NOT_FOUND_INDEX = -1
    }
}

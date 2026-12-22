package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.ADMIN_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import org.joda.money.CurrencyUnit
import org.joda.time.Duration

object BulkProductsMigratingSharedSetting : ObjectSettingsCollectionDefinition(BULK_PRODUCT_UPLOAD) {

    val BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The number of product options we support for bulk products edit",
        defaultValue = 1500L,
    )

    val BRAND_BULK_PRODUCTS_FILE_MAX_ROWS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The limit to the number of rows we will export synchronously",
        defaultValue = 20_000L,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The largest upload, by its last logged row number, that we annotate with import issues on request",
        defaultValue = 20_000,
    )

    val BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The largest upload, in bytes, that we annotate with import issues on request",
        defaultValue = 5L * 1024 * 1024,
    )

    val COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The most rows a brand can upload to bulk add products to a collection",
        defaultValue = 8_000,
    )

    val COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The largest file, in bytes, a brand can upload to bulk add products to a collection",
        defaultValue = 10L * 1024 * 1024,
    )

    val BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The maximum number of product options that can be exported in a single partition",
        defaultValue = 2000,
        defaultTestValue = 2000,
    )

    val BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The total number of rows with blank product names that will allowed to be uploaded",
        defaultValue = 20,
    )

    val LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        |The time interval a user has to wait since the creation of the last request which is still in progress
        |before they can make another large catalog export request for the same brand and user
        |
        """.trimMargin(),
        defaultValue = 60,
    )

    val BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Threshold determining whether an import will be processed using express queue",
        defaultValue = 1000,
    )

    val BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB: ConfigurationSetting<Boolean, Token<BRAND>> by configuration(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
        |Configuration to determine if EntityLevelBulkProductImportRunLogIterator fetches product names directly from Db
        |
        """.trimMargin(),
        defaultValue = false,
        defaultTestValue = true,
    )

    val ENABLED_LINESHEET_INGESTION_USER_TEMPLATES: ConfigurationSetting<Set<BulkUploadDocumentClassification>, Unit>
        by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = "Controls which linesheet template formats we support with Linesheet Ingestion Phase 2",
            defaultValue = setOf(ETSY_TEMPLATE),
            defaultTestValue = setOf(ETSY_TEMPLATE, WOO_COMMERCE_TEMPLATE, FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE),
        )

    val ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand, bulk-upload will attempt to match an uploaded image to a product
            row that has no value in the Product Images or Option Image columns, by comparing the
            uploaded file name to the product name (case-insensitive, spaces stripped).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-30",
    )

    val ENABLE_SHELF_LIFE_BULK_COLUMN_261021: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand that sells products whose taxonomy type supports Shelf life (food & beverage
            and pet food), the bulk upload template and product export include an optional Shelf life column.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-21",
    )

    val BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES_220324: ConfigurationSetting<List<CurrencyUnit>, String> by configuration(
        identifierType = SettingIdentifierType.StringIdentifier,
        docs = "List of currencies that are editable on the Bulk Product Editor",
        defaultValue = listOf(
            CurrencyUnit.USD,
            CurrencyUnit.GBP,
            CurrencyUnit.EUR,
        ),
        defaultTestValue = listOf(
            CurrencyUnit.USD,
            CurrencyUnit.GBP,
            CurrencyUnit.EUR,
        ),
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2:
        ConfigurationSetting<Map<String, Token<TAXONOMY_ATTRIBUTE>>, Unit> by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = "Mapping of column identifiers to taxonomy attribute tokens",
            defaultValue = mapOf(),
        )

    val BPO_MAX_CATALOG_UPDATE_REQUISITION_CAPACITY: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Controls how many catalog update requisitions the BPOs can have in progress at a time",
        defaultValue = 100L,
        defaultTestValue = 100L,
        exposeToPages = exposeToPages(PUBLIC, ADMIN_WEB),
    )

    val ENABLE_SPLIT_BULK_IMPORT_JOBS_260911: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand, bulk-upload parse/validate and chunk/publish run as independently
            retryable jobs (BrandBulkProductsImportJob then BrandBulkProductsChunkImportJob).
            When disabled, chunk/publish stays in BrandBulkProductsImportJob after validation.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-11",
    )

    val HIDE_ASSISTED_CATALOG_FOR_LOW_POTENTIAL_BRANDS_260826: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            When enabled for a brand, Faire-assisted catalog help ("Get Faire to help") is withheld if
            that brand is also in the HVHP `Low Potential` value segment AND was first activated longer
            ago than LOW_POTENTIAL_ASSISTED_CATALOG_MIN_BRAND_AGE_DAYS. All three conditions must hold;
            any unknown resolves to eligible so the option stays available.

            Servicing Low Potential brands here costs ~${'$'}27k/yr of BPO labor against ~${'$'}5k lifetime
            NPG, and ~88% of the resulting products are zero-GMV. The brand-age carve-out exists because
            a brand inside its first 30 activated days is scored on first-year value, where only the top
            10% become `High Potential F30D` — roughly 91% of genuinely new brands read as
            `Low Potential` and would otherwise lose onboarding help.

            This toggle alone does not hide anything: it enables the segment and age checks in
            AssistedCatalogEligibilityChecker.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-11-26",
    )

    val LOW_POTENTIAL_ASSISTED_CATALOG_MIN_BRAND_AGE_DAYS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            How many days after a brand's first activation before Faire-assisted catalog help may be
            withheld from it. Brands younger than this keep the option regardless of value segment.

            Defaults to 30 to line up with the `hvhp_segments` ETL, which switches a brand from the
            first-year-value cut to the predicted-GMV cut at exactly 30 days after `first_activated_at`.
            Tunable because the cut-off point is a product parameter, not an implementation constant.
        """.trimIndent(),
        defaultValue = 30,
        defaultTestValue = 30,
    )

    val ENABLE_WORKATO_BULK_IMPORTS_260827: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "Gates Workato-facing internal bulk import API endpoints for a brand.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-27",
    )

    val WORKATO_CONTENT_UPDATE_CLAIM_TIMEOUT_HOURS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            How many hours a Workato-claimed content update requisition may stay in progress before it is
            handed back to the queue. Requisitions with a commit import still in flight are skipped.
        """.trimIndent(),
        defaultValue = 6,
    )

    /**
     * The read timeout's default, shared with the downloaders so the value they fall back to when the setting holds
     * an unusable value cannot drift from the setting's own default.
     */
    val DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT: Duration = Duration.millis(7_500)

    val BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT: ConfigurationSetting<Duration, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            How long a bulk upload image download may wait for data from the image host before it fails with a
            timeout. Applies to each HEAD and GET request, redirect hops included.

            Image URLs in a sheet are downloaded one after another, so a dead host holds the whole upload for up to
            this long on every request it gets. Lower it to fail dead URLs sooner; raise it if hosts that answer
            slowly start failing valid images with a timeout.

            A value of zero or less, or one longer than the HTTP client accepts (about 24 days), is ignored and the
            downloads use the default instead.
        """.trimIndent(),
        defaultValue = DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT,
    )

    val ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = """
            Kill switch for large catalog export context in the catalogs service. When enabled for a brand, each
            export records its scope, filters, and unpublished inclusion, and the export batches list returns them.
            When disabled, nothing is recorded and the list is unchanged.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-04",
    )
}

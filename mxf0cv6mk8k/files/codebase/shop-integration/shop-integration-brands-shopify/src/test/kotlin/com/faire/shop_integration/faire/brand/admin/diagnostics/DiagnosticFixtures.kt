package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.toId
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PosVariation
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSubject
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.BrandLinkFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.BrandLinkSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CurrencyPrice
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.FaireOptionFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.InventoryOptionFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.InventoryStateSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.LiveCatalogSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionMatchFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionPriceExpectation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PosLocationFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceComputation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceExpectationSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductMatchSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyPriceFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyProductSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifySyncFieldsSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSyncFields
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.SyncSettingsSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.VariantImportVerdicts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.VariantPrice
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.math.BigDecimal
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

internal object DiagnosticFixtures {
    val NOW: DateTime = DateTime(2026, 10, 1, 0, 0, DateTimeZone.UTC)

    val BRAND_TOKEN: Token<BRAND> = Token.generate()

    fun brandLink(
        linkState: BrandLinkState = BrandLinkState.LINKED,
        onboardingStage: IntegrationOnboardingStage = IntegrationOnboardingStage.PREFERENCES_SAVED,
        importAs: ProductCreationLifecycleState? = ProductCreationLifecycleState.PUBLISHED,
        defaultCaseSize: Int = 1,
    ): BrandLinkFacts = BrandLinkFacts(
        id = 1L.toId(),
        token = Token.generate(),
        linkState = linkState,
        integrationOnboardingStage = onboardingStage,
        importProductsToFaireAs = importAs,
        defaultCaseSize = defaultCaseSize,
        retailPricePercentage = 100,
        wholesalePricePercentage = 50,
        faireBrandToken = BRAND_TOKEN,
        shopCurrency = CurrencyUnit.USD,
    )

    fun brandLinks(vararg links: BrandLinkFacts = arrayOf(brandLink()), isReleased: Boolean? = false): BrandLinkSnapshot =
        BrandLinkSnapshot(brandLinks = links.toList(), isReleased = isReleased.takeIf { links.isNotEmpty() })

    fun variant(
        id: Long,
        deleted: Boolean = false,
        variations: List<PosVariation> = listOf(PosVariation(name = "Color", value_ = "Red$id")),
        prices: List<VariantPrice> = listOf(VariantPrice(priceMinor = 1_000, currencyCode = "USD", deleted = false)),
        lastMadeAvailableAt: DateTime = NOW.minusDays(1),
        validationErrors: Set<ValidationError>? = setOf(),
    ): ShopifyVariantSnapshot = ShopifyVariantSnapshot(
        id = id.toId(),
        externalId = "variant-$id",
        name = null,
        deleted = deleted,
        variations = variations,
        prices = prices,
        legacyPriceAmount = null,
        legacyPriceCurrency = null,
        mass = null,
        massUnit = null,
        harmonizedSystemCode = null,
        lastMadeAvailableAt = lastMadeAvailableAt,
        images = listOf(),
        validationErrors = validationErrors,
    )

    fun faireOption(
        productToken: Token<PRODUCT> = Token.generate(),
        name: String = "Red",
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ): FaireOptionFacts = FaireOptionFacts(
        token = Token.generate(),
        productToken = productToken,
        name = name,
        lifecycleState = lifecycleState,
    )

    fun match(
        posOptionId: Long,
        faireOption: FaireOptionFacts,
        status: MatchStatus = MatchStatus.MATCHED,
    ): OptionMatchFacts = OptionMatchFacts(
        posOptionId = posOptionId.toId(),
        posOptionExternalId = "variant-$posOptionId",
        posOptionDeleted = false,
        faireOptionToken = faireOption.token,
        status = status,
        source = BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT,
        updatedAt = NOW,
    )

    fun product(
        variants: List<ShopifyVariantSnapshot> = listOf(variant(id = 1)),
        deleted: Boolean = false,
        name: String = "Mug",
        totalOptions: Int? = variants.size,
        supportedShopCurrencies: Set<FaireCurrencyUnit> =
            ShopIntegrationSetting.SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES.metadata.defaultTestValue,
    ): ShopifyProductSnapshot = ShopifyProductSnapshot(
        id = 1L.toId(),
        externalId = "product-1",
        name = name,
        deleted = deleted,
        shopifyStatus = "ACTIVE",
        posSource = SHOPIFY_SALES_CHANNEL_BRAND,
        posType = RetailerPosType.SHOPIFY,
        variationNames = variants.flatMap { variant -> variant.variations.mapNotNull { it.name } }.toSet(),
        variationTypeNames = listOf("Color"),
        totalOptions = totalOptions,
        images = listOf(),
        importPreferences = listOf(),
        variants = variants,
        supportedShopCurrencies = supportedShopCurrencies,
    )

    fun context(
        subject: DiagnosticSubject = DiagnosticSubject(brandToken = BRAND_TOKEN, posProductId = 1L.toId()),
        brandLinks: BrandLinkSnapshot = brandLinks(),
        product: ShopifyProductSnapshot = product(),
        matches: ProductMatchSnapshot = ProductMatchSnapshot.EMPTY,
        liveCatalog: LiveCatalogSnapshot = LiveCatalogSnapshot.Loaded(mapOf()),
        verdicts: VariantImportVerdicts = VariantImportVerdicts.NONE,
    ): DiagnosticContext = DiagnosticContext(subject, NOW)
        .withSection(DiagnosticSections.BRAND_LINKS, brandLinks)
        .withSection(DiagnosticSections.SHOPIFY_PRODUCT, product)
        .withSection(DiagnosticSections.PRODUCT_MATCHES, matches)
        .withSection(DiagnosticSections.LIVE_CATALOG, liveCatalog)
        .withSection(DiagnosticSections.VARIANT_IMPORT_VERDICTS, verdicts)

    val ALL_CONTENT_FIELDS_ON = ContentSyncSettings(
        pushNames = true,
        pushDescriptions = true,
        pushImages = true,
        pushSku = true,
        pushUpc = true,
        pushHarmonizedSystemCode = true,
        pushWeight = true,
        pushCountryOfOrigin = true,
    )

    fun syncSettings(
        inventorySyncEnabled: Boolean = true,
        inventorySyncMode: PosLocationInventorySyncMode = PosLocationInventorySyncMode.ALL_LOCATIONS,
        selectedLocations: List<PosLocationFacts> = listOf(),
        activeLocationExternalIds: Set<String> = setOf("location-1"),
        untrackedInventoryHandling: UntrackedInventoryHandling? = UntrackedInventoryHandling.IGNORE,
        untrackedInventoryHandlingSettingOn: Boolean = true,
        shopifySellingMethod: ShopifySellingMethod = ShopifySellingMethod.UNIT,
        sellingMethodSaved: Boolean = true,
        caseSizingSettingOn: Boolean = false,
        defaultCaseSize: Int = 1,
        pushPrices: Boolean = true,
        ongoingPriceSyncBehavior: OngoingPriceSyncBehavior = OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING,
        retailPricePercentage: Long = 100,
        wholesalePricePercentage: Long = 50,
        contentSyncMasterEnabled: Boolean = true,
        contentFieldControlsSettingOn: Boolean = true,
        contentFieldToggles: ContentSyncSettings = ALL_CONTENT_FIELDS_ON,
        posProductIdsMatchedToFaireProduct: Set<Long>? = setOf(1L),
    ): SyncSettingsSnapshot = SyncSettingsSnapshot(
        inventorySyncEnabled = inventorySyncEnabled,
        inventorySyncMode = inventorySyncMode,
        selectedLocations = selectedLocations,
        activeLocationExternalIds = activeLocationExternalIds,
        untrackedInventoryHandling = untrackedInventoryHandling,
        untrackedInventoryHandlingSettingOn = untrackedInventoryHandlingSettingOn,
        shopifySellingMethod = shopifySellingMethod,
        shopifySellingMethodUpdatedAt = NOW.toDate().toInstant().takeIf { sellingMethodSaved },
        caseSizingSettingOn = caseSizingSettingOn,
        defaultCaseSize = defaultCaseSize,
        pushPrices = pushPrices,
        ongoingPriceSyncBehavior = ongoingPriceSyncBehavior,
        retailPricePercentage = retailPricePercentage,
        wholesalePricePercentage = wholesalePricePercentage,
        priceMarginTolerance = BigDecimal("0.5"),
        minRetailToWholesaleRatio = 1.25,
        maxRetailToWholesaleRatio = 10.0,
        contentSyncMasterEnabled = contentSyncMasterEnabled,
        contentFieldControlsSettingOn = contentFieldControlsSettingOn,
        contentFieldToggles = contentFieldToggles,
        posProductIdsMatchedToFaireProduct = posProductIdsMatchedToFaireProduct?.map { it.toId<DbPosProduct>() }?.toSet(),
    )

    fun inventoryOption(
        posOptionId: Long,
        trackInventory: Boolean? = true,
        unitMultiplier: Long? = null,
        caseSize: Long = 1,
    ): InventoryOptionFacts = InventoryOptionFacts(
        label = "Red$posOptionId",
        trackInventory = trackInventory,
        faireProductUnitMultiplier = unitMultiplier,
        caseSize = caseSize,
    )

    fun syncFields(vararg variants: ShopifyVariantSyncFields): ShopifySyncFieldsSnapshot =
        ShopifySyncFieldsSnapshot(variants.toList())

    fun variantSyncFields(
        posOptionId: Long,
        prices: List<ShopifyPriceFacts> = listOf(shopifyPrice()),
        upc: String? = null,
        deleted: Boolean = false,
    ): ShopifyVariantSyncFields = ShopifyVariantSyncFields(
        posOptionId = posOptionId.toId(),
        label = "Red$posOptionId",
        deleted = deleted,
        prices = prices,
        upc = upc,
    )

    fun shopifyPrice(
        priceMinor: Long = 4_000,
        currencyCode: String = "USD",
        regularPriceMinor: Long? = priceMinor,
        compareAtPriceMinor: Long? = null,
    ): ShopifyPriceFacts = ShopifyPriceFacts(
        currencyCode = currencyCode,
        priceMinor = priceMinor,
        regularPriceMinor = regularPriceMinor,
        compareAtPriceMinor = compareAtPriceMinor,
        deleted = false,
    )

    fun priceExpectation(
        posOptionId: Long,
        expected: PriceComputation = PriceComputation.Computed(listOf(CurrencyPrice("USD", 2_000, 4_000))),
        push: PriceComputation = expected,
    ): OptionPriceExpectation = OptionPriceExpectation(
        posOptionId = posOptionId.toId(),
        expected = expected,
        push = push,
    )

    /**
     * A context with one matched variant and every section the sync rules read.
     */
    fun syncContext(
        faireOption: FaireOptionFacts = faireOption(),
        brandLinks: BrandLinkSnapshot = brandLinks(isReleased = true),
        product: ShopifyProductSnapshot = product(),
        settings: SyncSettingsSnapshot = syncSettings(),
        inventoryState: InventoryStateSnapshot = InventoryStateSnapshot(listOf(inventoryOption(1))),
        syncFields: ShopifySyncFieldsSnapshot = syncFields(variantSyncFields(1)),
        priceExpectation: PriceExpectationSnapshot = PriceExpectationSnapshot.Loaded(listOf(priceExpectation(1))),
        liveCatalog: LiveCatalogSnapshot = LiveCatalogSnapshot.Loaded(mapOf()),
        matches: ProductMatchSnapshot = ProductMatchSnapshot(
            matches = listOf(match(posOptionId = 1, faireOption = faireOption)),
            faireOptionsByToken = mapOf(faireOption.token to faireOption),
            replicaFaireProductsByToken = mapOf(),
            importFlagsByOptionId = mapOf(),
        ),
    ): DiagnosticContext = context(brandLinks = brandLinks, product = product, matches = matches, liveCatalog = liveCatalog)
        .withSection(DiagnosticSections.SYNC_SETTINGS, settings)
        .withSection(DiagnosticSections.INVENTORY_STATE, inventoryState)
        .withSection(DiagnosticSections.SHOPIFY_SYNC_FIELDS, syncFields)
        .withSection(DiagnosticSections.PRICE_EXPECTATION, priceExpectation)
}

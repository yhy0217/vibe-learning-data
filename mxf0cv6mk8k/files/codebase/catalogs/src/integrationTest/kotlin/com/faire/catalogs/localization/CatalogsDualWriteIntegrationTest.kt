package com.faire.catalogs.localization

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.updateBrand
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.WriteTranslationForLocaleRequest.WriteTranslationForLocaleRequestItem
import com.faire.translator.client.FakeTranslatorClient
import com.faire.yawn.project.YawnProjections
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val VARIATION_FIELDS = setOf(
    LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
    LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
)

private val VARIATION_TABLE_NAMES = listOf("product_variation_map_entries", "product_variation_map_entry_values")

private const val CUSTOMIZATION_FIELD_NAME = "Engraving"
private const val CUSTOMIZATION_INSTRUCTIONS = "Engraving instructions"

private val PENDING_LOCALES = setOf(
    LocaleKey.ENGLISH,
    LocaleKey.FRENCH,
    LocaleKey.GERMAN,
    LocaleKey.ITALIAN,
    LocaleKey.SPANISH,
)

/**
 * Glue test for catalogs Phase 2 dual-write wiring.
 *
 * LocalizationUpdateListener (translator-client) has its own unit tests covering insert/update
 * triggers, field extraction, and job publishing. This test only verifies that the listener is
 * reachable from a catalogs entity write path, that the catalogs source-locale resolver override
 * is in effect (with its brand-then-current-user fallback chain), that the catalogs-bound feature
 * toggle gates only the MT fanout (source = USER rows land regardless), and that the global
 * kill-switch can suppress those source writes entirely.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsDualWriteIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    @Inject private lateinit var brandUserTesterFactory: BrandUserTester.Factory
    @Inject private lateinit var productBuilderProvider: Provider<ProductBuilder>
    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var translatorClient: FakeTranslatorClient
    @Inject private lateinit var jobPublisher: TestJobPublisher
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, PENDING_LOCALES)
        val brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `source locale resolves to brand catalog locale on product write`() {
        setBrandCatalogLocale(LocaleKey.FRENCH)

        val product = productBuilderProvider.get()
            .setName("Enabled Product")
            .setDescription("Enabled Description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .build(brandUser.brand)

        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Enabled Product" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })

        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Enabled Description" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })

        brandUser.updateProduct(product.copy(name = "Updated Product Name"))

        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Updated Product Name" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `source locale falls back to current user locale when brand has no catalog locale`() {
        // BrandBuilder leaves catalogLocaleKey null when basedIn is unset. Without a brand catalog
        // locale, the resolver chain falls through to @CurrentUser; setLocaleKey seeds that scope
        // during create, so GERMAN must come from the resolver fallback rather than the default.
        productBuilderProvider.get()
            .setName("Fallback Product")
            .setDescription("Fallback Description")
            .setLocaleKey(LocaleKey.GERMAN)
            .setLifecycleState(PUBLISHED)
            .build(brandUser.brand)

        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Fallback Product" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.GERMAN.toProto()) })
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `source rows still land but MT fanout is skipped when MT write toggle is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427, false)

        productBuilderProvider.get()
            .setName("Disabled Product")
            .setDescription("Disabled Description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .build(brandUser.brand)

        // The per-product toggle only gates MT fanout now; source = USER rows land unconditionally so
        // Dynamo holds source data ahead of the read-path cutover.
        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Disabled Product" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.ENGLISH.toProto()) })
        assertThat(allWriteRequestItems)
            .filteredOn { it.text == "Disabled Description" }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.ENGLISH.toProto()) })
        assertThat(translatorClient.enqueueTranslationsForLocalesProtoRequests).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `kill-switch suppresses source writes for products without the MT write toggle`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427, false)
        settingsMutator.writeSingleValue(
            LocalizationSetting.DISABLE_UNCONDITIONAL_DYNAMO_LOCALIZATION_SOURCE_WRITES,
            true,
        )

        productBuilderProvider.get()
            .setName("Killed Product")
            .setDescription("Killed Description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .build(brandUser.brand)

        assertThat(allWriteRequestItems).noneMatch { it.text == "Killed Product" }
        assertThat(allWriteRequestItems).noneMatch { it.text == "Killed Description" }
        assertThat(translatorClient.enqueueTranslationsForLocalesProtoRequests).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `customization source rows carry instructions and field name on product create`() {
        productBuilderProvider.get()
            .setName("Customizable Product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    instructions = CUSTOMIZATION_INSTRUCTIONS,
                    fieldName = CUSTOMIZATION_FIELD_NAME,
                    active = true,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brandUser.brand)

        assertThat(sourceWriteRequestItemsFor(LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS))
            .isNotEmpty()
            .allSatisfy { assertThat(it.text).isEqualTo(CUSTOMIZATION_INSTRUCTIONS) }
        assertThat(sourceWriteRequestItemsFor(LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME))
            .isNotEmpty()
            .allSatisfy { assertThat(it.text).isEqualTo(CUSTOMIZATION_FIELD_NAME) }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `hard-deleting variation entries deletes their entry name and value translations after a delay`() {
        val product = productBuilderProvider.get()
            .setName("Variation Product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .addVariations("Size", "S", "M", "L")
            .build(brandUser.brand)

        val variationStringIds = allWriteRequestItems
            .mapNotNull { LocalizableStringId.parse(it.localizableStringId!!) }
            .filter { it.field in VARIATION_FIELDS }
            .toSet()
        assertThat(variationStringIds.map { it.field }).containsExactlyInAnyOrder(
            LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
            LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
            LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
            LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
        )
        assertThat(variationCrdbTranslationCount()).isEqualTo((variationStringIds.size * PENDING_LOCALES.size).toLong())

        brandUser.updateProduct(
            product.copy(
                variationMap = ProductVariationMap(),
                options = product.options.map { it.copy(lifecycleState = SOFT_DELETED) } + ProductOption(
                    retailPriceCents = 100_00L,
                    wholesalePriceCents = 50_00L,
                ),
            ),
        )

        assertThat(variationCrdbTranslationCount()).isEqualTo(0L)
        assertThat(allDeleteRequestItems).isEmpty()

        clock.advance(1, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        assertThat(allDeleteRequestItems.map { LocalizableStringId.parse(it.localizableStringId!!) })
            .containsExactlyInAnyOrderElementsOf(variationStringIds)
        assertThat(allDeleteRequestItems).allSatisfy { assertThat(it.version).isNull() }
    }

    private fun sourceWriteRequestItemsFor(field: LocalizableField): List<WriteTranslationForLocaleRequestItem> {
        return allWriteRequestItems.filter {
            it.localizableStringId?.contains(field.name) == true && it.locale == LocaleKey.ENGLISH.toProto()
        }
    }

    private fun setBrandCatalogLocale(locale: LocaleKey) {
        val brandToken = brandUser.brand.token!!.id.toToken<BRAND>()
        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, locale, active = true)
        serviceEventFixture.updateBrand(brandToken) { it.copy(catalogBuildLocaleKey = locale) }
    }

    private val allWriteRequestItems
        get() = translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }

    private fun variationCrdbTranslationCount(): Long = transactor.callPrimaryReadOnly { session ->
        session.withoutIndexChecking {
            createYawnProjectedCriteria(DbCatalogTranslationTable) { translation ->
                val entityMapping = join(translation.entityMapping)
                addIn(entityMapping.entityTableName, VARIATION_TABLE_NAMES)
                project(YawnProjections.count(translation.id))
            }.uniqueResult()!!
        }
    }

    private val allDeleteRequestItems
        get() = translatorClient.deleteTranslationsProtoRequests.flatMap { it.requestItems }
}

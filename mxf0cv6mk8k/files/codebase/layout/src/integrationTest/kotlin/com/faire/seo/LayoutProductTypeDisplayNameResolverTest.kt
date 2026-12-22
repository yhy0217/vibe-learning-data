package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.RegexQueryInterceptor
import com.faire.persistence.SqlCheckQueriesState
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Labels
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private const val CRDB_GROUP_NAME = "Parfums d'intérieur CRDB"
private const val DYNAMO_GROUP_NAME = "Parfums d'intérieur Dynamo"
private const val LOCALIZED_DATA_QUERIES = "taxonomyTypesLocalizedDataQueries"
private val LOCALIZED_DATA_QUERY_PATTERN = Regex("\\bfrom \"?taxonomy_types_localized_data\\b", RegexOption.IGNORE_CASE)

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SEO)
internal class LayoutProductTypeDisplayNameResolverTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestLayoutAppModule())
            install(RegexQueryInterceptor.Module(Named(LOCALIZED_DATA_QUERIES), LOCALIZED_DATA_QUERY_PATTERN))
        }
    }

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productTypeDisplayNameResolver: LayoutProductTypeDisplayNameResolver

    @Inject
    private lateinit var sqlCheckQueriesState: SqlCheckQueriesState

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    @Inject
    @field:Named(LOCALIZED_DATA_QUERIES)
    private lateinit var localizedDataQueries: RegexQueryInterceptor

    @Test
    fun `getProductTypeDisplayNameForGroupName returns localized group name for locale`() {
        sqlCheckQueriesState.withoutIndexChecks {
            testSetupHelper.createTaxonomyType("Quilt")
            testSetupHelper.createTaxonomyTypeLocalizedData(
                localeKey = LocaleKey.FRENCH,
                taxonomyType = "Quilt",
                name = "Couette",
                groupName = "Couette",
            )
        }

        assertThat(getDisplayName("Quilt", LocaleKey.FRENCH)).isEqualTo("Couette")
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName looks up by groupName when taxonomy type name differs`() {
        sqlCheckQueriesState.withoutIndexChecks {
            testSetupHelper.createTaxonomyType(
                name = "Dress - Women's",
                groupName = "Dress",
            )
            testSetupHelper.createTaxonomyTypeLocalizedData(
                localeKey = LocaleKey.FRENCH,
                taxonomyType = "Dress - Women's",
                name = "Robe",
                groupName = "Robe",
            )
        }

        assertThat(getDisplayName("Dress", LocaleKey.FRENCH)).isEqualTo("Robe")
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName returns group name when translation is missing`() {
        sqlCheckQueriesState.withoutIndexChecks {
            testSetupHelper.createTaxonomyType("Body Pillow")
        }

        assertThat(getDisplayName("Body Pillow", LocaleKey.FRENCH)).isEqualTo("Body Pillow")
    }

    @ParameterizedTest
    @MethodSource(TaxonomyTranslationSeeder.ENTITY_READ_LOCALES)
    fun `getProductTypeDisplayNameForGroupName returns the group name for base English and pseudo-locales`(
        localeKey: LocaleKey,
    ) {
        val groupName = "Home Fragrance ${localeKey.toLocaleId()}"
        val taxonomyType = createTypeWithCrdbGroupName(groupName, LocaleKey.ENGLISH)
        seedDynamoGroupName(taxonomyType, LocaleKey.ENGLISH)

        assertThat(getDisplayName(groupName, localeKey)).isEqualTo(groupName)
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName reads the Dynamo group name before the CRDB localized data`() {
        val taxonomyType = createTypeWithCrdbGroupName("Candles Dynamo", LocaleKey.FRENCH)
        seedDynamoGroupName(taxonomyType, LocaleKey.FRENCH)
        localizedDataQueries.resetQueries()

        assertThat(getDisplayName("Candles Dynamo", LocaleKey.FRENCH)).isEqualTo(DYNAMO_GROUP_NAME)
        assertThat(localizedDataQueries.queries).isEmpty()
        assertNoLegacyTypeReads()
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName falls back to the CRDB group name when Dynamo has no translation`() {
        createTypeWithCrdbGroupName("Candles Dynamo Miss", LocaleKey.FRENCH)
        localizedDataQueries.resetQueries()

        assertThat(getDisplayName("Candles Dynamo Miss", LocaleKey.FRENCH)).isEqualTo(CRDB_GROUP_NAME)
        assertThat(localizedDataQueries.queries).isNotEmpty()
        assertLegacyTypeReadCount(1)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `getProductTypeDisplayNameForGroupName falls back to the CRDB group name when the Dynamo text is blank`(
        text: String,
    ) {
        val groupName = "Candles Blank ${text.length}"
        val taxonomyType = createTypeWithCrdbGroupName(groupName, LocaleKey.FRENCH)
        seedDynamoGroupName(taxonomyType, LocaleKey.FRENCH, text)

        assertThat(getDisplayName(groupName, LocaleKey.FRENCH)).isEqualTo(CRDB_GROUP_NAME)
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName falls back to the CRDB group name when the Dynamo read fails`() {
        val taxonomyType = createTypeWithCrdbGroupName("Candles Dynamo Down", LocaleKey.FRENCH)
        seedDynamoGroupName(taxonomyType, LocaleKey.FRENCH)
        localizationDataAccessor.failGetTranslationsForLocales = true

        assertThat(getDisplayName("Candles Dynamo Down", LocaleKey.FRENCH)).isEqualTo(CRDB_GROUP_NAME)
        assertThat(TestErrorAppender.takeEntries().map { it.message })
            .containsExactly("Failed to fetch localizations from Dynamo")
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName broadens the locale for the CRDB fallback only`() {
        val taxonomyType = createTypeWithCrdbGroupName("Candles Broadened", LocaleKey.FRENCH_CA.broadenKeyScope()!!)
        seedDynamoGroupName(taxonomyType, LocaleKey.FRENCH)

        assertThat(getDisplayName("Candles Broadened", LocaleKey.FRENCH_CA)).isEqualTo(CRDB_GROUP_NAME)
    }

    @Test
    fun `getProductTypeDisplayNameForGroupName reads the CRDB group name when the type Dynamo read setting is off`() {
        val taxonomyType = createTypeWithCrdbGroupName("Candles Setting Off", LocaleKey.FRENCH)
        seedDynamoGroupName(taxonomyType, LocaleKey.FRENCH)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202,
            false,
        )

        assertThat(getDisplayName("Candles Setting Off", LocaleKey.FRENCH)).isEqualTo(CRDB_GROUP_NAME)
    }

    @Test
    fun `getProductTypeDisplayNameForSlug returns null when slug has no product type`() {
        val result = productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(
            c3PathIdentifier = "unknown|category|path",
            productTypeSlug = "Body-Pillow",
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(result).isNull()
    }

    private fun getDisplayName(groupName: String, localeKey: LocaleKey): String {
        return sqlCheckQueriesState.withoutIndexChecks {
            productTypeDisplayNameResolver.getProductTypeDisplayNameForGroupName(groupName, localeKey)
        }
    }

    private fun assertLegacyTypeReadCount(count: Int) {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue Root.TAXONOMY_TYPE)
            .hasCountOf(count)
    }

    private fun assertNoLegacyTypeReads() {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue Root.TAXONOMY_TYPE)
            .recordedNoMetrics()
    }

    private fun createTypeWithCrdbGroupName(groupName: String, crdbLocale: LocaleKey): TaxonomyTypeEvent {
        return sqlCheckQueriesState.withoutIndexChecks {
            val taxonomyType = testSetupHelper.createTaxonomyType(
                name = groupName,
                groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
            )
            testSetupHelper.createTaxonomyTypeLocalizedData(
                localeKey = crdbLocale,
                taxonomyType = groupName,
                name = CRDB_GROUP_NAME,
                groupName = CRDB_GROUP_NAME,
            )
            taxonomyType
        }
    }

    private fun seedDynamoGroupName(
        taxonomyType: TaxonomyTypeEvent,
        locale: LocaleKey,
        text: String = DYNAMO_GROUP_NAME,
    ) {
        taxonomyTranslationSeeder.seed(
            rootToken = taxonomyType.token,
            field = LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
            stringIdentifier = taxonomyType.groupNameLocalizableStringId!!,
            sourceText = taxonomyType.groupName,
            text = text,
            locale = locale,
        )
    }
}

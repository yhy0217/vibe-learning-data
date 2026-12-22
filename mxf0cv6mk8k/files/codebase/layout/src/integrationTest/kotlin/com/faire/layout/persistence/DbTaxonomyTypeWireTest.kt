package com.faire.layout.persistence

import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Labels
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private const val ENGLISH_NAME = "Candles"
private const val ENGLISH_GROUP_NAME = "Home Fragrance"
private const val ENGLISH_CLEAN_NAME = "Candle"
private const val CRDB_NAME = "Bougies CRDB"
private const val CRDB_GROUP_NAME = "Parfums d'intérieur CRDB"
private const val CRDB_CLEAN_NAME = "Bougie CRDB"
private const val DYNAMO_NAME = "Bougies Dynamo"
private const val DYNAMO_GROUP_NAME = "Parfums d'intérieur Dynamo"
private const val DYNAMO_CLEAN_NAME = "Bougie Dynamo"

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.TAXONOMY)
internal class DbTaxonomyTypeWireTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val crdbWire = TaxonomyType(name = CRDB_NAME, groupName = CRDB_GROUP_NAME, cleanName = CRDB_CLEAN_NAME)

    @Test
    fun `reads the Dynamo names without loading the CRDB localized data`() {
        val taxonomyType = createTypeWithFrenchCrdbNames()
        seedDynamoNames(taxonomyType, LocaleKey.FRENCH, DYNAMO_NAME, DYNAMO_GROUP_NAME, DYNAMO_CLEAN_NAME)

        val wire = transactor.callReplicaReadOnly { session ->
            val dbTaxonomyType = session.getByToken(DbTaxonomyType::class, taxonomyType.token)!!
            val wire = wireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbTaxonomyType)
            assertThat(Hibernate.isInitialized(dbTaxonomyType.localizedData)).isFalse()
            wire
        }

        assertThat(wire).isEqualTo(
            TaxonomyType(
                token = taxonomyType.token.id,
                name = DYNAMO_NAME,
                groupName = DYNAMO_GROUP_NAME,
                cleanName = DYNAMO_CLEAN_NAME,
            ),
        )
        assertNoLegacyTypeReads()
    }

    @Test
    fun `falls back to the CRDB localized data per name that Dynamo is missing`() {
        val taxonomyType = createTypeWithFrenchCrdbNames()
        seedDynamoNames(taxonomyType, LocaleKey.FRENCH, name = DYNAMO_NAME)

        assertThat(wire(taxonomyType, LocaleKey.FRENCH))
            .isEqualTo(crdbWire.copy(token = taxonomyType.token.id, name = DYNAMO_NAME))
        assertLegacyTypeReadCount(1)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `falls back to the CRDB localized data when the Dynamo text is blank`(text: String) {
        val taxonomyType = createTypeWithFrenchCrdbNames()
        seedDynamoNames(taxonomyType, LocaleKey.FRENCH, text, text, text)

        assertThat(wire(taxonomyType, LocaleKey.FRENCH)).isEqualTo(crdbWire.copy(token = taxonomyType.token.id))
    }

    @Test
    fun `reads the CRDB localized data when the type Dynamo read setting is off`() {
        val taxonomyType = createTypeWithFrenchCrdbNames()
        seedDynamoNames(taxonomyType, LocaleKey.FRENCH, DYNAMO_NAME, DYNAMO_GROUP_NAME, DYNAMO_CLEAN_NAME)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202,
            false,
        )

        assertThat(wire(taxonomyType, LocaleKey.FRENCH)).isEqualTo(crdbWire.copy(token = taxonomyType.token.id))
    }

    @Test
    fun `falls back to the entity columns when neither Dynamo nor CRDB has the locale`() {
        val taxonomyType = createTypeWithFrenchCrdbNames()

        assertThat(wire(taxonomyType, LocaleKey.GERMAN)).isEqualTo(englishWire(taxonomyType))
    }

    @ParameterizedTest
    @MethodSource(TaxonomyTranslationSeeder.ENTITY_READ_LOCALES)
    fun `reads the entity columns for base English and pseudo-locales even when Dynamo has a translation`(
        localeKey: LocaleKey,
    ) {
        val taxonomyType = createTypeWithFrenchCrdbNames()
        seedDynamoNames(taxonomyType, LocaleKey.ENGLISH, DYNAMO_NAME, DYNAMO_GROUP_NAME, DYNAMO_CLEAN_NAME)

        assertThat(wire(taxonomyType, localeKey)).isEqualTo(englishWire(taxonomyType))
    }

    private fun createTypeWithFrenchCrdbNames(): TaxonomyTypeEvent {
        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = ENGLISH_NAME,
            cleanName = ENGLISH_CLEAN_NAME,
            groupName = ENGLISH_GROUP_NAME,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
            cleanNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyType = ENGLISH_NAME,
            name = CRDB_NAME,
            groupName = CRDB_GROUP_NAME,
            cleanName = CRDB_CLEAN_NAME,
        )
        return taxonomyType
    }

    private fun seedDynamoNames(
        taxonomyType: TaxonomyTypeEvent,
        locale: LocaleKey,
        name: String? = null,
        groupName: String? = null,
        cleanName: String? = null,
    ) {
        val textsByField = listOf(
            Triple(LocalizableField.TAXONOMY_TYPES__NAME, taxonomyType.nameLocalizableStringId, name),
            Triple(LocalizableField.TAXONOMY_TYPES__GROUP_NAME, taxonomyType.groupNameLocalizableStringId, groupName),
            Triple(LocalizableField.TAXONOMY_TYPES__CLEAN_NAME, taxonomyType.cleanNameLocalizableStringId, cleanName),
        )
        for ((field, stringIdentifier, text) in textsByField) {
            if (text == null) continue
            taxonomyTranslationSeeder.seed(
                rootToken = taxonomyType.token,
                field = field,
                stringIdentifier = stringIdentifier!!,
                sourceText = ENGLISH_NAME,
                text = text,
                locale = locale,
            )
        }
    }

    private fun wire(taxonomyType: TaxonomyTypeEvent, localeKey: LocaleKey): TaxonomyType {
        return transactor.callReplicaReadOnly { session ->
            val dbTaxonomyType = session.getByToken(DbTaxonomyType::class, taxonomyType.token)!!
            wireAdapterFactory.create(localeKey).toWire(dbTaxonomyType)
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

    private fun englishWire(taxonomyType: TaxonomyTypeEvent): TaxonomyType {
        return TaxonomyType(
            token = taxonomyType.token.id,
            name = ENGLISH_NAME,
            groupName = ENGLISH_GROUP_NAME,
            cleanName = ENGLISH_CLEAN_NAME,
        )
    }
}

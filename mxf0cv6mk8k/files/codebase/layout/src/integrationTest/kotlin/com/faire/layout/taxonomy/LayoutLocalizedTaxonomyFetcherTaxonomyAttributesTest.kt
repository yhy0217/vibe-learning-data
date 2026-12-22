package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyAttributeEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private const val ENGLISH_NAME = "Color"
private const val CRDB_NAME = "Couleur CRDB"
private const val DYNAMO_NAME = "Couleur Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class LayoutLocalizedTaxonomyFetcherTaxonomyAttributesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fetcher: LayoutLocalizedTaxonomyFetcher

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `maps every attribute field the layout replica carries`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
            isFilterable = true,
            displayOnProductPage = true,
            displayAsPill = true,
            maxNumberOfValues = 3L,
        )

        val result = getTaxonomyAttributes(setOf(colorAttribute.token))

        with(result.getValue(colorAttribute.token)) {
            assertThat(token).isEqualTo(colorAttribute.token.id)
            assertThat(slug).isEqualTo("ta-color")
            assertThat(name).isEqualTo("Color")
            assertThat(isFilterable).isTrue()
            assertThat(type).isEqualTo(TaxonomyAttributeType.SELECT_CONSTRAINED_STRING)
            assertThat(displayOnProductPage).isTrue()
            assertThat(displayAsPill).isTrue()
            assertThat(maxNumberOfValues).isEqualTo(3L)
            assertThat(dataSource).isEqualTo(TaxonomyAttribute.DataSource.BRAND)
        }
    }

    @Test
    fun `leaves fields the layout replica does not carry null`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            uniqueAdminDisplayName = "Color",
            type = TaxonomyAttributeType.DECIMAL,
        )

        val result = getTaxonomyAttributes(setOf(colorAttribute.token))

        with(result.getValue(colorAttribute.token)) {
            assertThat(uniqueAdminDisplayName).isNull()
            assertThat(supportedTargets).isNull()
            assertThat(productVariationType).isNull()
            assertThat(valueUpperLimit).isNull()
            assertThat(valueLowerLimit).isNull()
            assertThat(numberOfFractionalDigits).isNull()
            assertThat(brandTooltip).isNull()
        }
    }

    @Test
    fun `prefers the localized name for the requested locale`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(name = "Color")
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Couleur",
        )

        val result = getTaxonomyAttributes(setOf(colorAttribute.token), LocaleKey.FRENCH)

        assertThat(result.getValue(colorAttribute.token).name).isEqualTo("Couleur")
    }

    @Test
    fun `reads the localized name for regional English locales such as en-GB`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(name = "Color")
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.ENGLISH_GB,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Colour",
        )

        val result = transactor.callReplicaReadOnly { session ->
            val attributes = fetcher.fetchTaxonomyAttributes(
                session = session,
                tokens = setOf(colorAttribute.token),
                localeKey = LocaleKey.ENGLISH_GB,
            )
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, colorAttribute.token)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isTrue()
            attributes
        }

        assertThat(result.getValue(colorAttribute.token).name).isEqualTo("Colour")
    }

    @ParameterizedTest
    @MethodSource(TaxonomyTranslationSeeder.ENTITY_READ_LOCALES)
    fun `skips localized data reads for base English and pseudo-locales`(localeKey: LocaleKey) {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(name = "Color")
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.ENGLISH,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Localized Color",
        )

        val result = transactor.callReplicaReadOnly { session ->
            val attributes = fetcher.fetchTaxonomyAttributes(
                session = session,
                tokens = setOf(colorAttribute.token),
                localeKey = localeKey,
            )
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, colorAttribute.token)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isFalse()
            attributes
        }

        assertThat(result.getValue(colorAttribute.token).name).isEqualTo("Color")
    }

    @Test
    fun `falls back to the default name when the locale has no translation`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(name = "Color")

        val result = getTaxonomyAttributes(setOf(colorAttribute.token), LocaleKey.GERMAN)

        assertThat(result.getValue(colorAttribute.token).name).isEqualTo("Color")
    }

    @Test
    fun `reads the Dynamo name without loading the CRDB localized data`() {
        val colorAttribute = createColorAttributeWithFrenchCrdbName()
        seedDynamoName(colorAttribute.token, colorAttribute.nameLocalizableStringId!!, LocaleKey.FRENCH)

        val result = transactor.callReplicaReadOnly { session ->
            val attributes = fetcher.fetchTaxonomyAttributes(
                session = session,
                tokens = setOf(colorAttribute.token),
                localeKey = LocaleKey.FRENCH,
            )
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, colorAttribute.token)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isFalse()
            attributes
        }

        assertThat(result.getValue(colorAttribute.token).name).isEqualTo(DYNAMO_NAME)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `falls back to the CRDB localized name when the Dynamo text is blank`(text: String) {
        val colorAttribute = createColorAttributeWithFrenchCrdbName()
        seedDynamoName(colorAttribute.token, colorAttribute.nameLocalizableStringId!!, LocaleKey.FRENCH, text)

        assertThat(getName(colorAttribute.token, LocaleKey.FRENCH)).isEqualTo(CRDB_NAME)
    }

    @Test
    fun `falls back to the CRDB localized name when Dynamo has no translation`() {
        val colorAttribute = createColorAttributeWithFrenchCrdbName()

        assertThat(getName(colorAttribute.token, LocaleKey.FRENCH)).isEqualTo(CRDB_NAME)
    }

    @Test
    fun `reads the CRDB localized name when the attribute Dynamo read setting is off`() {
        val colorAttribute = createColorAttributeWithFrenchCrdbName()
        seedDynamoName(colorAttribute.token, colorAttribute.nameLocalizableStringId!!, LocaleKey.FRENCH)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            false,
        )

        assertThat(getName(colorAttribute.token, LocaleKey.FRENCH)).isEqualTo(CRDB_NAME)
    }

    @Test
    fun `reads the entity name for English even when Dynamo has a translation`() {
        val colorAttribute = createColorAttributeWithFrenchCrdbName()
        seedDynamoName(colorAttribute.token, colorAttribute.nameLocalizableStringId!!, LocaleKey.ENGLISH)

        assertThat(getName(colorAttribute.token, LocaleKey.ENGLISH)).isEqualTo(ENGLISH_NAME)
    }

    @Test
    fun `omits deleted attributes and tokens with no attribute row`() {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(name = "Color")
        val deletedAttribute = testSetupHelper.createTaxonomyAttribute(name = "Material", deleted = true)
        val unknownToken = Token.generate<TAXONOMY_ATTRIBUTE>()

        val result = getTaxonomyAttributes(setOf(colorAttribute.token, deletedAttribute.token, unknownToken))

        assertThat(result.keys).containsExactly(colorAttribute.token)
    }

    @Test
    fun `returns nothing when asked for no tokens`() {
        assertThat(getTaxonomyAttributes(setOf())).isEmpty()
    }

    private fun createColorAttributeWithFrenchCrdbName(): TaxonomyAttributeEvent {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = ENGLISH_NAME,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = colorAttribute.token,
            name = CRDB_NAME,
        )
        return colorAttribute
    }

    private fun seedDynamoName(
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        stringIdentifier: LocalizableStringIdentifier,
        locale: LocaleKey,
        text: String = DYNAMO_NAME,
    ) {
        taxonomyTranslationSeeder.seed(
            rootToken = attributeToken,
            field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
            stringIdentifier = stringIdentifier,
            sourceText = ENGLISH_NAME,
            text = text,
            locale = locale,
        )
    }

    private fun getName(token: Token<TAXONOMY_ATTRIBUTE>, localeKey: LocaleKey): String? {
        return getTaxonomyAttributes(setOf(token), localeKey).getValue(token).name
    }

    private fun getTaxonomyAttributes(
        tokens: Set<Token<TAXONOMY_ATTRIBUTE>>,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> {
        return transactor.callReplicaReadOnly { session ->
            fetcher.fetchTaxonomyAttributes(
                session = session,
                tokens = tokens,
                localeKey = localeKey,
            )
        }
    }
}

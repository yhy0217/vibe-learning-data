package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsTaxonomyTypeNameLookupTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dynamoTranslationSeeder: TaxonomyDynamoTranslationSeeder

    @Test
    fun `a localized name from Dynamo resolves to its type with the types toggle on`() {
        val typeToken = createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Candles")

        assertThat(lookUpToken("dynamo:Candles", LocaleKey.FRENCH)).isEqualTo(typeToken)
    }

    @Test
    fun `a localized name resolves through the CRDB join with the types toggle off`() {
        val typeToken = createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Candles")
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)

        assertThat(lookUpToken("dynamo:Candles", LocaleKey.FRENCH)).isNull()
        assertThat(lookUpToken("crdb:Candles", LocaleKey.FRENCH)).isEqualTo(typeToken)
    }

    @Test
    fun `a name missing from the loader types falls back to the CRDB join`() {
        val typeToken = createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Candles")

        assertThat(lookUpToken("crdb:Candles", LocaleKey.FRENCH)).isEqualTo(typeToken)
    }

    @Test
    fun `a localized name shared by two types resolves to the one with the highest id`() {
        val typeTokens = listOf(
            createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Bougies"),
            createTypeWithFrenchNames(name = "Tapers", dynamoName = "dynamo:Bougies"),
        )
        val newestTypeToken = transactor.callPrimaryReadOnly { session ->
            TaxonomyTypeQueries.getNonDeletedTypes(session, typeTokens).maxBy { it.id }.token
        }

        assertThat(lookUpToken("dynamo:Bougies", LocaleKey.FRENCH)).isEqualTo(newestTypeToken)
    }

    @Test
    fun `an English name matches the entity column with the types toggle on`() {
        val typeToken = createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Candles")
        createEnglishLocalizedName(typeToken, englishName = "crdb-english:Candles")

        assertThat(lookUpToken("Candles", LocaleKey.ENGLISH)).isEqualTo(typeToken)
    }

    @Test
    fun `an English name matches the English localized row with the types toggle off`() {
        val typeToken = createTypeWithFrenchNames(name = "Candles", dynamoName = "dynamo:Candles")
        createEnglishLocalizedName(typeToken, englishName = "crdb-english:Candles")
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)

        assertThat(lookUpToken("Candles", LocaleKey.ENGLISH)).isNull()
        assertThat(lookUpToken("crdb-english:Candles", LocaleKey.ENGLISH)).isEqualTo(typeToken)
    }

    private fun createTypeWithFrenchNames(name: String, dynamoName: String): Token<TAXONOMY_TYPE> {
        val typeToken = serviceEventFixture.createTaxonomyType(
            name = name,
            groupName = "Home",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = typeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation.userProvided("crdb:$name"),
            groupNameTranslation = Translation.userProvided("crdb:Home"),
        )
        dynamoTranslationSeeder.seedTexts(
            locale = LocaleKey.FRENCH,
            loadEntities = { session -> listOf(TaxonomyTypeQueries.findByToken(session, typeToken)) },
        ) { sourceText -> if (sourceText == name) dynamoName else "dynamo:$sourceText" }
        return typeToken
    }

    private fun createEnglishLocalizedName(typeToken: Token<TAXONOMY_TYPE>, englishName: String) {
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = typeToken,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation.userProvided(englishName),
            groupNameTranslation = Translation.userProvided("crdb-english:Home"),
        )
    }

    private fun lookUpToken(name: String, localeKey: LocaleKey): Token<TAXONOMY_TYPE>? {
        return taxonomyLoader.getTaxonomyTypeTokenOrNull(TaxonomyType(name = name), localeKey)
    }
}

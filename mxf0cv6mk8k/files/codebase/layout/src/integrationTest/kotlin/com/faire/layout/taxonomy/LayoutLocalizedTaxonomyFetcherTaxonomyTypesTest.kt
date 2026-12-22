package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.TaxonomyTypeEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGLISH_NAME = "Candles"
private const val ENGLISH_GROUP_NAME = "Home Fragrance"
private const val ENGLISH_CLEAN_NAME = "Candle"
private const val CRDB_NAME = "Bougies CRDB"
private const val DYNAMO_NAME = "Bougies Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class LayoutLocalizedTaxonomyFetcherTaxonomyTypesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fetcher: LayoutLocalizedTaxonomyFetcher

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Test
    fun `reads the Dynamo names of every type in one batch and the CRDB name where Dynamo has none`() {
        val candles = createTypeWithFrenchCrdbName(ENGLISH_NAME)
        val soaps = createTypeWithFrenchCrdbName("Soaps")
        seedDynamoName(candles, LocaleKey.FRENCH)
        localizationDataAccessor.reset()

        val result = fetchTaxonomyTypes(setOf(candles.token, soaps.token), LocaleKey.FRENCH)

        assertThat(result.mapValues { (_, taxonomyType) -> taxonomyType.name }).isEqualTo(
            mapOf(candles.token to DYNAMO_NAME, soaps.token to CRDB_NAME),
        )
        assertThat(localizationDataAccessor.getTranslationMapsRequests).containsExactly(
            setOf(candles.token.id, soaps.token.id),
        )
        assertThat(localizationDataAccessor.getTranslationMapRequests).isEmpty()
    }

    @Test
    fun `reads the entity columns for English even when Dynamo has a translation`() {
        val candles = createTypeWithFrenchCrdbName(ENGLISH_NAME)
        seedDynamoName(candles, LocaleKey.ENGLISH)

        val result = fetchTaxonomyTypes(setOf(candles.token), LocaleKey.ENGLISH)

        assertThat(result).isEqualTo(
            mapOf(
                candles.token to TaxonomyType(
                    token = candles.token.id,
                    name = ENGLISH_NAME,
                    groupName = ENGLISH_GROUP_NAME,
                    cleanName = ENGLISH_CLEAN_NAME,
                ),
            ),
        )
    }

    @Test
    fun `omits tokens with no type row`() {
        val candles = createTypeWithFrenchCrdbName(ENGLISH_NAME)

        val result = fetchTaxonomyTypes(setOf(candles.token, Token.generate()), LocaleKey.FRENCH)

        assertThat(result.keys).containsExactly(candles.token)
    }

    @Test
    fun `returns nothing when asked for no tokens`() {
        assertThat(fetchTaxonomyTypes(setOf(), LocaleKey.FRENCH)).isEmpty()
    }

    private fun createTypeWithFrenchCrdbName(englishName: String): TaxonomyTypeEvent {
        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = englishName,
            cleanName = ENGLISH_CLEAN_NAME,
            groupName = ENGLISH_GROUP_NAME,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyType = englishName,
            name = CRDB_NAME,
        )
        return taxonomyType
    }

    private fun seedDynamoName(taxonomyType: TaxonomyTypeEvent, locale: LocaleKey) {
        taxonomyTranslationSeeder.seed(
            rootToken = taxonomyType.token,
            field = LocalizableField.TAXONOMY_TYPES__NAME,
            stringIdentifier = taxonomyType.nameLocalizableStringId!!,
            sourceText = ENGLISH_NAME,
            text = DYNAMO_NAME,
            locale = locale,
        )
    }

    private fun fetchTaxonomyTypes(
        tokens: Set<Token<TAXONOMY_TYPE>>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_TYPE>, TaxonomyType> {
        return transactor.callReplicaReadOnly { session ->
            fetcher.fetchTaxonomyTypes(session = session, tokens = tokens, localeKey = localeKey)
        }
    }
}

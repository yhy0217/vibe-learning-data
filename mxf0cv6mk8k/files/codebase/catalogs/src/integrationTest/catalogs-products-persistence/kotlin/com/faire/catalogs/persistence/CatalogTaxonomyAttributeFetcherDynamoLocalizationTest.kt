package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.ForAllSql
import com.faire.persistence.Transactor
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.persistence.queryinterceptor.QueryInterceptor.BeforeQueryRunParam
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArraySet
import com.faire.localization.Translation as ReplicatedTranslation

private const val ATTRIBUTES_LOCALIZED_DATA = "taxonomy_attributes_localized_data"
private const val VALUES_LOCALIZED_DATA = "taxonomy_attribute_values_localized_data"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogTaxonomyAttributeFetcherDynamoLocalizationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            bindSet<QueryInterceptor>(ForAllSql::class.java) {
                toInstance(localizedDataQueryRecorder)
            }
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var fetcher: CatalogTaxonomyAttributeFetcher

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var cottonToken: Token<TAXONOMY_ATTRIBUTE_VALUE>
    private lateinit var linenToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

    @BeforeEach
    fun setup() {
        attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        cottonToken = createValue("Cotton")
        linenToken = createValue("Linen")
        for ((locale, prefix) in mapOf(LocaleKey.FRENCH to "crdb-french", LocaleKey.ENGLISH to "crdb-english")) {
            serviceEventFixture.createTaxonomyAttributeLocalizedData(
                token = attributeToken,
                localeKey = locale,
                nameTranslation = ReplicatedTranslation.userProvided("$prefix:Material"),
                tooltipTranslation = ReplicatedTranslation.userProvided("$prefix:Pick one"),
            )
            serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
                token = cottonToken,
                localeKey = locale,
                valueTranslation = ReplicatedTranslation.userProvided("$prefix:Cotton"),
            )
        }
    }

    @Test
    fun `with the toggle on, a non-English locale reads Dynamo and skips the localized tables`() {
        seedFrenchDynamoTranslations()

        val fetched = fetch(LocaleKey.FRENCH)

        assertThat(fetched.attributeNames).containsExactlyEntriesOf(mapOf(attributeToken to "dynamo:Material"))
        assertThat(fetched.valueTexts).containsExactlyInAnyOrderEntriesOf(
            mapOf(cottonToken to "dynamo:Cotton", linenToken to "dynamo:Linen"),
        )
        assertThat(fetched.queriedTables).isEmpty()
    }

    @Test
    fun `with the toggle on, a Dynamo miss falls back to the CRDB translation and then the column`() {
        val fetched = fetch(LocaleKey.FRENCH)

        assertThat(fetched.attributeNames).containsExactlyEntriesOf(mapOf(attributeToken to "crdb-french:Material"))
        assertThat(fetched.valueTexts).containsExactlyInAnyOrderEntriesOf(
            mapOf(cottonToken to "crdb-french:Cotton", linenToken to "Linen"),
        )
    }

    @Test
    fun `with the toggle off, reads keep the CRDB join and ignore Dynamo`() {
        seedFrenchDynamoTranslations()
        setAttributeToggle(enabled = false)

        val fetched = fetch(LocaleKey.FRENCH)

        assertThat(fetched.attributeNames).containsExactlyEntriesOf(mapOf(attributeToken to "crdb-french:Material"))
        assertThat(fetched.valueTexts).containsExactlyInAnyOrderEntriesOf(
            mapOf(cottonToken to "crdb-french:Cotton", linenToken to "Linen"),
        )
        assertThat(fetched.queriedTables).containsExactlyInAnyOrder(ATTRIBUTES_LOCALIZED_DATA, VALUES_LOCALIZED_DATA)
    }

    @Test
    fun `with the toggle on, English reads the columns and issues no localized join`() {
        val fetched = fetch(LocaleKey.ENGLISH)

        assertThat(fetched.attributeNames).containsExactlyEntriesOf(mapOf(attributeToken to "Material"))
        assertThat(fetched.valueTexts).containsExactlyInAnyOrderEntriesOf(
            mapOf(cottonToken to "Cotton", linenToken to "Linen"),
        )
        assertThat(fetched.queriedTables).isEmpty()
    }

    @Test
    fun `with the toggle off, English keeps the English localized rows`() {
        setAttributeToggle(enabled = false)

        val fetched = fetch(LocaleKey.ENGLISH)

        assertThat(fetched.attributeNames).containsExactlyEntriesOf(mapOf(attributeToken to "crdb-english:Material"))
        assertThat(fetched.valueTexts).containsExactlyInAnyOrderEntriesOf(
            mapOf(cottonToken to "crdb-english:Cotton", linenToken to "Linen"),
        )
        assertThat(fetched.queriedTables).containsExactlyInAnyOrder(ATTRIBUTES_LOCALIZED_DATA, VALUES_LOCALIZED_DATA)
    }

    private fun createValue(value: String): Token<TAXONOMY_ATTRIBUTE_VALUE> {
        return serviceEventFixture.createTaxonomyAttributeValue(
            value = value,
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
    }

    private fun setAttributeToggle(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            enabled,
        )
    }

    private fun fetch(locale: LocaleKey): FetchedTaxonomyText {
        return transactor.callPrimaryReadOnly { session ->
            val attribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)
            val values = attribute.taxonomyAttributeValues.toList()
            localizedDataQueryRecorder.record { queriedTables ->
                FetchedTaxonomyText(
                    attributeNames = fetcher.getLocalizedAttributeNames(session, listOf(attribute), locale),
                    valueTexts = fetcher.getLocalizedValueTexts(session, values, locale),
                    queriedTables = queriedTables,
                )
            }
        }
    }

    private fun seedFrenchDynamoTranslations() {
        transactor.callPrimary { session ->
            val attribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)
            for (entity in listOf(attribute) + attribute.taxonomyAttributeValues) {
                for ((stringId, sourceText) in extractor.extract(entity)) {
                    localizationDataWriter.createOrUpdateTranslation(
                        stringId = stringId,
                        sourceText = sourceText,
                        sourceLocale = LocaleKey.ENGLISH,
                        translation = Translation(
                            text = "dynamo:$sourceText",
                            source = TranslationSource.FAKE,
                            locale = LocaleKey.FRENCH,
                            state = State.TRANSLATED,
                            createdAt = clock.currentInstant(),
                            updatedAt = clock.currentInstant(),
                        ),
                    )
                }
            }
        }
    }
}

private class FetchedTaxonomyText(
    val attributeNames: Map<Token<TAXONOMY_ATTRIBUTE>, String>,
    val valueTexts: Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, String>,
    val queriedTables: Set<String>,
)

/** Records which taxonomy attribute localized-data tables [record]'s block queries, into the set it hands the block. */
private class TaxonomyLocalizedDataQueryRecorder : QueryInterceptor {
    private val tablePattern = Regex(
        "\\b(?:from|join) \"?($ATTRIBUTES_LOCALIZED_DATA|$VALUES_LOCALIZED_DATA)\"? ",
        RegexOption.IGNORE_CASE,
    )

    @Volatile
    private var recorded: MutableSet<String>? = null

    fun <T> record(block: (Set<String>) -> T): T {
        val tables = CopyOnWriteArraySet<String>()
        recorded = tables
        try {
            return block(tables)
        } finally {
            recorded = null
        }
    }

    override fun beforeQueryRun(beforeQueryRunParam: BeforeQueryRunParam) {
        val recording = recorded ?: return
        tablePattern.findAll(beforeQueryRunParam.originalSql).forEach { match ->
            recording.add(match.groupValues[1].lowercase())
        }
    }
}

private val localizedDataQueryRecorder = TaxonomyLocalizedDataQueryRecorder()

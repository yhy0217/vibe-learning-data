package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.DynamoLocalizationIndexStores
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKey
import com.faire.localization.LocalizationKeyIndexStore
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.ForAllSql
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.persistence.queryinterceptor.QueryInterceptor.BeforeQueryRunParam
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import com.faire.localization.Translation as ReplicatedTranslation

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductIndexedTaxonomyLocalizationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            bindSet<QueryInterceptor>(ForAllSql::class.java) {
                toInstance(taxonomyQueryRecorder)
            }
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    @DynamoLocalizationIndexStores
    private lateinit var indexStores: Map<TokenType, @JvmSuppressWildcards LocalizationKeyIndexStore<*>>

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var materialAttributeToken: Token<TAXONOMY_ATTRIBUTE>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        val typeToken = createTaxonomyType(name = "Candles", groupName = "Home")
        val attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        materialAttributeToken = attributeToken
        serviceEventFixture.createTaxonomyAttributeLocalizedData(
            token = attributeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("crdb:Material"),
            tooltipTranslation = ReplicatedTranslation.userProvided("crdb:Tooltip"),
        )
        val valueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cotton",
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = valueToken,
            localeKey = LocaleKey.FRENCH,
            valueTranslation = ReplicatedTranslation.userProvided("crdb:Cotton"),
        )

        productToken = productBuilderProvider.get()
            .setTaxonomyType(TaxonomyType(token = typeToken.id))
            .build(brand)
            .token!!
            .toToken<PRODUCT>()
        transactor.callPrimary { session ->
            productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, valueToken),
                dbProduct = ProductQueries.findByToken(session, productToken),
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }
        seedDynamoTranslations { session ->
            listOf<DynamoLocalizable?>(
                TaxonomyTypeQueries.getTypeByTokenOrNull(session, typeToken),
                TaxonomyAttributeQueries.findByToken(session, attributeToken),
                TaxonomyAttributeValueQueries.findByToken(session, valueToken),
            )
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a warm product reads its nested taxonomy from the index and Dynamo without loading taxonomy entities`() {
        addTextAndNumericAttributeValues()
        wireProduct(LocaleKey.FRENCH)

        val (wired, queries) = taxonomyQueryRecorder.record { wireProduct(LocaleKey.FRENCH) }

        assertThat(wired.taxonomyType?.name).isEqualTo("dynamo:Candles")
        assertThat(wired.taxonomyType?.groupName).isEqualTo("dynamo:Home")
        assertThat(wired.taxonomyType?.cleanName).isEqualTo("dynamo:Candles")
        assertThat(wired.attributeNames())
            .containsExactlyInAnyOrder("dynamo:Material", "dynamo:Care instructions", "dynamo:Thread count")
        assertThat(wired.materialValue().value_).isEqualTo("dynamo:Cotton")
        assertThat(wired.attributeValueList().mapNotNull { it.strValue }).containsExactly("dynamo:$CARE_INSTRUCTIONS")
        assertThat(wired.attributeValueList().mapNotNull { it.intValue }).containsExactly(THREAD_COUNT)
        assertThat(queries).isEmpty()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a field Dynamo has no text for falls back to the CRDB translation`() {
        val typeWithoutDynamo = createTaxonomyType(name = "Mugs", groupName = "Kitchen")
        changeProductType(typeWithoutDynamo)
        wireProduct(LocaleKey.FRENCH)

        val (wired, queries) = taxonomyQueryRecorder.record { wireProduct(LocaleKey.FRENCH) }

        assertThat(wired.taxonomyType?.name).isEqualTo("crdb:Mugs")
        assertThat(wired.taxonomyType?.groupName).isEqualTo("crdb:Kitchen")
        assertThat(wired.attributeValues.single().values.single().value_).isEqualTo("dynamo:Cotton")
        assertThat(queries.tablesRead()).containsExactlyInAnyOrder("taxonomy_types", "taxonomy_types_localized_data")
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a product whose type changed rebuilds its stored index and reads the new type`() {
        wireProduct(LocaleKey.FRENCH)
        val newType = createTaxonomyType(name = "Lamps", groupName = "Lighting")
        seedDynamoTranslations { session -> listOf<DynamoLocalizable?>(TaxonomyTypeQueries.getTypeByTokenOrNull(session, newType)) }
        changeProductType(newType)

        val wired = wireProduct(LocaleKey.FRENCH)

        assertThat(wired.taxonomyType?.name).isEqualTo("dynamo:Lamps")
        val stored = indexStores.getValue(PRODUCT).getAll(listOf(productToken)).getValue(productToken)
        assertThat(
            stored.stringIdForSecondaryRoot(
                rootToken = newType,
                key = LocalizationKey(LocalizableField.TAXONOMY_TYPES__NAME, newType.id),
            ),
        ).isNotNull()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `with the taxonomy toggles off, nested taxonomy keeps the CRDB translations`() {
        disableTaxonomyReadToggles()
        wireProduct(LocaleKey.FRENCH)

        val (wired, queries) = taxonomyQueryRecorder.record { wireProduct(LocaleKey.FRENCH) }

        assertThat(wired.taxonomyType?.name).isEqualTo("crdb:Candles")
        assertThat(wired.attributeValues.single().attribute?.name).isEqualTo("crdb:Material")
        assertThat(wired.attributeValues.single().values.single().value_).isEqualTo("crdb:Cotton")
        assertThat(queries.tablesRead()).containsExactlyInAnyOrder(
            "taxonomy_types",
            "taxonomy_types_localized_data",
            "product_taxonomy_attribute_values",
            "taxonomy_attributes",
            "taxonomy_attributes_localized_data",
            "taxonomy_attribute_values",
            "taxonomy_attribute_values_localized_data",
        )
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `English reads the nested taxonomy columns without reading Dynamo or loading taxonomy entities`() {
        changeProductType(createTaxonomyType(name = "Mugs", groupName = "Kitchen"))
        addTextAndNumericAttributeValues()
        seedDynamoTranslations(englishText = { "dynamo-en:$it" }) { session ->
            ProductQueries.findByToken(session, productToken)
                .getTaxonomyAttributeValues(includeDeleted = false)
                .flatMap { listOf<DynamoLocalizable?>(it.taxonomyAttribute, it.taxonomyAttributeValue) }
        }
        wireProduct(LocaleKey.ENGLISH)

        val (wired, queries) = taxonomyQueryRecorder.record { wireProduct(LocaleKey.ENGLISH) }

        assertThat(wired.taxonomyType?.name).isEqualTo("Mugs")
        assertThat(wired.taxonomyType?.groupName).isEqualTo("Kitchen")
        assertThat(wired.attributeNames()).containsExactlyInAnyOrder("Material", "Care instructions", "Thread count")
        assertThat(wired.materialValue().value_).isEqualTo("Cotton")
        assertThat(wired.attributeValueList().mapNotNull { it.strValue }).containsExactly(CARE_INSTRUCTIONS)
        assertThat(wired.attributeValueList().mapNotNull { it.intValue }).containsExactly(THREAD_COUNT)
        assertThat(queries).isEmpty()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `with the taxonomy toggles off, English reads the nested taxonomy columns without loading taxonomy entities`() {
        disableTaxonomyReadToggles()
        wireProduct(LocaleKey.ENGLISH)

        val (wired, queries) = taxonomyQueryRecorder.record { wireProduct(LocaleKey.ENGLISH) }

        assertThat(wired.taxonomyType?.name).isEqualTo("Candles")
        assertThat(wired.taxonomyType?.groupName).isEqualTo("Home")
        assertThat(wired.attributeNames()).containsExactly("Material")
        assertThat(wired.materialValue().value_).isEqualTo("Cotton")
        assertThat(queries).isEmpty()
    }

    private fun disableTaxonomyReadToggles() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            false,
        )
    }

    private fun wireProduct(locale: LocaleKey): Product {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dynamoLocalizableWireAdapterFactory.create(locale).toWire(dbProduct)
        }
    }

    private fun addTextAndNumericAttributeValues() {
        val textAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Care instructions",
            type = TaxonomyAttributeType.TEXT,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        val numericAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Thread count",
            type = TaxonomyAttributeType.INTEGER,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, textAttributeToken),
                dbProduct = dbProduct,
                stringValue = CARE_INSTRUCTIONS,
                source = ProductAttributeValueSource.BRAND_TAG,
                localeKey = LocaleKey.ENGLISH,
            )
            productTaxonomyAttributeValueFactory.createNumericProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, numericAttributeToken),
                dbProduct = dbProduct,
                integerValue = THREAD_COUNT,
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }
        seedDynamoTranslations { session ->
            listOf<DynamoLocalizable?>(
                TaxonomyAttributeQueries.findByToken(session, textAttributeToken),
                TaxonomyAttributeQueries.findByToken(session, numericAttributeToken),
            ) + ProductQueries.findByToken(session, productToken)
                .getTaxonomyAttributeValues(includeDeleted = false)
                .filter { it.strValue != null }
        }
    }

    private fun Product.attributeNames(): List<String?> = attributeValues.map { it.attribute?.name }

    private fun Product.attributeValueList(): List<ProductTaxonomyAttributeValue> = attributeValues.flatMap { it.values }

    private fun Product.materialValue(): ProductTaxonomyAttributeValue {
        return attributeValues.single { it.attribute?.token == materialAttributeToken.id }.values.single()
    }

    private fun createTaxonomyType(name: String, groupName: String): Token<TAXONOMY_TYPE> {
        val token = serviceEventFixture.createTaxonomyType(
            name = name,
            groupName = groupName,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = token,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("crdb:$name"),
            groupNameTranslation = ReplicatedTranslation.userProvided("crdb:$groupName"),
        )
        return token
    }

    private fun changeProductType(typeToken: Token<TAXONOMY_TYPE>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.updateTaxonomyTypeAndNonReturnableReason(
                session = session,
                dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, typeToken),
                nonReturnableReason = dbProduct.nonReturnableReason,
                nonResellableReason = dbProduct.nonResellableReason,
            )
        }
    }

    private fun seedDynamoTranslations(
        englishText: (String) -> String = { it },
        entities: (WriteSession) -> List<DynamoLocalizable?>,
    ) {
        transactor.callPrimary { session ->
            for (entity in entities(session).filterNotNull()) {
                for ((stringId, sourceText) in extractor.extract(entity)) {
                    val textsByLocale = mapOf(
                        LocaleKey.ENGLISH to englishText(sourceText),
                        LocaleKey.FRENCH to "dynamo:$sourceText",
                    )
                    for ((locale, text) in textsByLocale) {
                        localizationDataWriter.createOrUpdateTranslation(
                            stringId = stringId,
                            sourceText = sourceText,
                            sourceLocale = LocaleKey.ENGLISH,
                            translation = Translation(
                                text = text,
                                source = TranslationSource.FAKE,
                                locale = locale,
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
}

/** Records queries that read the taxonomy tables or the product's attribute value rows, while recording. */
private class TaxonomyQueryRecorder : QueryInterceptor {
    @Volatile
    private var recorded: MutableList<String>? = null

    /** Runs [block], returning its result and the queries it ran. */
    fun <T> record(block: () -> T): Pair<T, List<String>> {
        val queries = CopyOnWriteArrayList<String>()
        recorded = queries
        val result = try {
            block()
        } finally {
            recorded = null
        }
        return result to queries
    }

    override fun beforeQueryRun(beforeQueryRunParam: BeforeQueryRunParam) {
        val sql = beforeQueryRunParam.originalSql
        if (taxonomyTablePattern.containsMatchIn(sql)) {
            recorded?.add(sql)
        }
    }
}

private val taxonomyTablePattern = Regex(
    "\\b(from|join) \"?((product_)?(taxonomy_types|taxonomy_attributes|taxonomy_attribute_values)(_localized_data)?)\"? ",
    RegexOption.IGNORE_CASE,
)

private val taxonomyQueryRecorder = TaxonomyQueryRecorder()

private fun List<String>.tablesRead(): Set<String> {
    return flatMap { sql -> taxonomyTablePattern.findAll(sql).map { it.groupValues[2].lowercase() } }.toSet()
}

private const val CARE_INSTRUCTIONS = "Hand wash cold"
private const val THREAD_COUNT = 300L

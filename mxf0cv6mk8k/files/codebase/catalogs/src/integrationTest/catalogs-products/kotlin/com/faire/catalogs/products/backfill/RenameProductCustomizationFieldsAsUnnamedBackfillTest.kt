package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RENAMING_MESSAGE = "Renaming customization field as if unnamed"
private const val SKIPPED_MESSAGE = "Skipping customization field rename"
private const val LONG_INSTRUCTIONS = "Add the name you would like engraved on the back"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class RenameProductCustomizationFieldsAsUnnamedBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var customizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var englishDefault: String

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        englishDefault = defaultFor(LocaleKey.ENGLISH)
        TestInfoAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `renames listed text fields as if they were unnamed in a single update`() {
        val shortInstructions = seedField(fieldName = "Your name", instructions = "Add your name")
        val longInstructions = seedField(fieldName = "Engraving", instructions = LONG_INSTRUCTIONS, active = false)
        val unlisted = seedField(fieldName = "Your name", instructions = "Add your name")
        val fields = listOf(shortInstructions, longInstructions, unlisted)
        val before = snapshot(fields)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false, shortInstructions.token, longInstructions.token)

        val after = snapshot(fields)
        assertThat(after.getValue(shortInstructions.token)).isEqualTo(
            before.getValue(shortInstructions.token).copy(fieldName = "Add your name", instructions = ""),
        )
        assertThat(after.getValue(longInstructions.token))
            .isEqualTo(before.getValue(longInstructions.token).copy(fieldName = englishDefault))
        assertThat(after.getValue(unlisted.token)).isEqualTo(before.getValue(unlisted.token))
        assertThat(userFieldNameTranslation(shortInstructions.token)).isEqualTo(LocaleKey.ENGLISH to "Add your name")
        assertThat(userInstructionsTranslation(shortInstructions.token)).isEqualTo(LocaleKey.ENGLISH to "")
        assertThat(userFieldNameTranslation(longInstructions.token)).isEqualTo(LocaleKey.ENGLISH to englishDefault)
        assertThat(
            eventBus.takeEvents<ProductCustomizationEvent>()
                .groupBy({ it.token }, { it.fieldName to it.instructions })
                .mapValues { it.value.distinct() },
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                shortInstructions.token to listOf("Add your name" to ""),
                longInstructions.token to listOf(englishDefault to LONG_INSTRUCTIONS),
            ),
        )
        assertThat(takeLoggedMetadata(RENAMING_MESSAGE)).containsExactlyInAnyOrder(
            renamingMetadata(shortInstructions, "Your name", "Add your name", "FROM_INSTRUCTIONS", dryRun = false),
            renamingMetadata(longInstructions, "Engraving", englishDefault, "DEFAULT_FIELD_NAME", dryRun = false),
        )
    }

    @Test
    fun `uses the authoring locale for a French-authored field`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val field = seedField(
            fieldName = "Gravure",
            instructions = LONG_INSTRUCTIONS,
            brand = frenchBrand,
            localeKey = LocaleKey.FRENCH,
        )
        val frenchDefault = defaultFor(LocaleKey.FRENCH)

        runBackfill(dryRun = false, field.token)

        assertThat(snapshot(listOf(field)).getValue(field.token).fieldName).isEqualTo(frenchDefault)
        assertThat(userFieldNameTranslation(field.token)).isEqualTo(LocaleKey.FRENCH to frenchDefault)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips non-text, already-default and unknown customizations`() {
        val list = seedField(fieldName = "Color", instructions = "", type = CustomizationType.LIST)
        val alreadyDefault = seedField(fieldName = englishDefault, instructions = LONG_INSTRUCTIONS)
        val unknownToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fields = listOf(list, alreadyDefault)
        val before = snapshot(fields)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false, list.token, alreadyDefault.token, unknownToken)

        assertThat(snapshot(fields)).isEqualTo(before)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
        assertThat(takeLoggedMetadata(RENAMING_MESSAGE)).isEmpty()
        assertThat(takeLoggedMetadata(SKIPPED_MESSAGE)).containsExactlyInAnyOrder(
            skippedMetadata(list.token, reason = "NOT_TEXT"),
            skippedMetadata(alreadyDefault.token, reason = "UNCHANGED"),
            skippedMetadata(unknownToken, reason = "NOT_FOUND"),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a dry run logs what it would set and changes nothing`() {
        val field = seedField(fieldName = "Your name", instructions = "Add your name")
        val before = snapshot(listOf(field))
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = true, field.token)

        assertThat(snapshot(listOf(field))).isEqualTo(before)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
        assertThat(takeLoggedMetadata(RENAMING_MESSAGE)).containsExactly(
            renamingMetadata(field, "Your name", "Add your name", "FROM_INSTRUCTIONS", dryRun = true),
        )
    }

    @Test
    fun `refuses to start without customization tokens`() {
        assertThatThrownBy {
            backfila.runBackfill<RenameProductCustomizationFieldsAsUnnamedBackfill, _>(
                params = RenameProductCustomizationFieldsAsUnnamedBackfill.Parameters(customizationTokens = " , "),
                dryRun = false,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("customizationTokens must list at least one customization token")
    }

    private fun runBackfill(dryRun: Boolean, vararg customizationTokens: Token<PRODUCT_CUSTOMIZATION>) {
        backfila.runBackfill<RenameProductCustomizationFieldsAsUnnamedBackfill, _>(
            params = RenameProductCustomizationFieldsAsUnnamedBackfill.Parameters(
                customizationTokens = customizationTokens.joinToString(",") { it.id },
            ),
            dryRun = dryRun,
        )
    }

    private fun defaultFor(localeKey: LocaleKey): String =
        stringTranslator.get(localeKey, ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY)

    private fun seedField(
        fieldName: String,
        instructions: String,
        active: Boolean = true,
        type: CustomizationType = CustomizationType.TEXT,
        brand: BrandEvent = this.brand,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): SeededField {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        return transactor.callPrimary { session ->
            val dbCustomization = customizationFactory.create(
                session = session,
                dbProduct = ProductQueries.findByToken(session, productToken),
                productCustomization = ProductCustomization(
                    type = type,
                    active = active,
                    instructions = instructions,
                ),
                localeKey = localeKey,
            )
            dbCustomization.setFieldName(session, fieldName, localeKey)
            session.update(dbCustomization)
            SeededField(productToken = productToken, token = dbCustomization.token)
        }
    }

    private fun snapshot(fields: List<SeededField>): Map<Token<PRODUCT_CUSTOMIZATION>, FieldRow> =
        transactor.callPrimaryReadOnly { session ->
            fields.associate { field ->
                val dbCustomization = ProductCustomizationQueries.findByToken(session, field.token)
                field.token to FieldRow(
                    fieldName = dbCustomization.fieldName,
                    instructions = dbCustomization.instructions,
                    type = dbCustomization.type,
                    active = dbCustomization.active,
                    orderIndex = dbCustomization.orderIndex,
                )
            }
        }

    private fun userFieldNameTranslation(token: Token<PRODUCT_CUSTOMIZATION>): Pair<LocaleKey, String>? =
        transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findByToken(session, token)
                .localizedData
                .mapNotNull { it.fieldNameTranslation }
                .singleOrNull { it.source == TranslationSource.USER }
                ?.let { it.localeKey to it.text }
        }

    private fun userInstructionsTranslation(token: Token<PRODUCT_CUSTOMIZATION>): Pair<LocaleKey, String>? =
        transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findByToken(session, token)
                .localizedData
                .map { it.instructionsTranslation }
                .singleOrNull { it.source == TranslationSource.USER }
                ?.let { it.localeKey to it.text }
        }

    private fun renamingMetadata(
        field: SeededField,
        oldFieldName: String,
        newFieldName: String,
        rule: String,
        dryRun: Boolean,
    ): Map<String, Any> = CustomLogDetails.metadata(
        "customizationToken" to field.token.id,
        "productToken" to field.productToken.id,
        "oldFieldName" to oldFieldName,
        "newFieldName" to newFieldName,
        "rule" to rule,
        "localeKey" to LocaleKey.ENGLISH.toString(),
        "dryRun" to dryRun,
    )

    private fun skippedMetadata(token: Token<PRODUCT_CUSTOMIZATION>, reason: String): Map<String, Any> =
        CustomLogDetails.metadata(
            "customizationToken" to token.id,
            "reason" to reason,
            "dryRun" to false,
        )

    private fun takeLoggedMetadata(message: String): List<Map<String, Any>> =
        TestInfoAppender.takeLastEntriesContaining { it.message == message }.map { entry ->
            entry.metadata.filterKeys { it.startsWith(LogMetadataKeys.CUSTOM_LOG_DETAILS_PREFIX) }
        }

    private data class SeededField(
        val productToken: Token<PRODUCT>,
        val token: Token<PRODUCT_CUSTOMIZATION>,
    )

    private data class FieldRow(
        val fieldName: String?,
        val instructions: String,
        val type: CustomizationType,
        val active: Boolean,
        val orderIndex: Int,
    )
}

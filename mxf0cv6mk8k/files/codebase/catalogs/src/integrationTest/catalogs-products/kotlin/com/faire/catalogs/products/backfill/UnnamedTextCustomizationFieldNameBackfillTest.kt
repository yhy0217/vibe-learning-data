package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LONG_INSTRUCTIONS = "Add the name you would like engraved on the back"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class UnnamedTextCustomizationFieldNameBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var customizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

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
    fun `gives unnamed text fields the default name and skips the rest`() {
        val unnamed = seedField(instructions = LONG_INSTRUCTIONS)
        val named = seedField(fieldName = "Engraving", instructions = "Add your initials")
        val manyTextFields = seedFields(FieldSeed(), FieldSeed())
        val firstOfMany = manyTextFields.first()
        val secondOfMany = manyTextFields.last()
        val activeAndInactive = seedFields(FieldSeed(), FieldSeed(active = false))
        val active = activeAndInactive.first()
        val inactive = activeAndInactive.last()
        val listAndInactiveText = seedFields(FieldSeed(type = CustomizationType.LIST), FieldSeed(active = false))
        val activeList = listAndInactiveText.first()
        val inactiveText = listAndInactiveText.last()
        val deleted = seedField(instructions = LONG_INSTRUCTIONS)
        brandUserTesterFactory.signUp(brand).deleteProduct(deleted.productToken.id)
        val allFields = listOf(
            unnamed,
            named,
            firstOfMany,
            secondOfMany,
            active,
            inactive,
            activeList,
            inactiveText,
            deleted,
        )
        val before = snapshot(allFields)

        runBackfill(dryRun = false)

        val after = snapshot(allFields)
        assertThat(after.mapValues { it.value.fieldName }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                unnamed.token to englishDefault,
                named.token to "Engraving",
                firstOfMany.token to englishDefault,
                secondOfMany.token to englishDefault,
                active.token to englishDefault,
                inactive.token to englishDefault,
                activeList.token to null,
                inactiveText.token to englishDefault,
                deleted.token to englishDefault,
            ),
        )
        val updated = setOf(unnamed, firstOfMany, secondOfMany, active, inactive, inactiveText, deleted).map { it.token }
        for ((token, row) in after) {
            val original = before.getValue(token)
            if (token in updated) {
                assertThat(row.copy(fieldName = original.fieldName)).isEqualTo(original)
                assertThat(userFieldNameTranslation(token)).isEqualTo(LocaleKey.ENGLISH to englishDefault)
            } else {
                assertThat(row).isEqualTo(original)
            }
        }
        val logged = TestInfoAppender.takeLastMessagesContaining("Setting default field name \"$englishDefault\"")
        assertThat(logged.map { message -> updated.single { it.id in message } }).containsExactlyInAnyOrderElementsOf(updated)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `moves short instructions into the field name and clears them`() {
        val short = seedField(instructions = "Add your name")
        val justUnderLimit = seedField(instructions = "a".repeat(39))
        val atLimit = seedField(instructions = "a".repeat(40))
        val blank = seedField(instructions = "   ")
        val fields = listOf(short, justUnderLimit, atLimit, blank)
        val before = snapshot(fields)

        runBackfill(dryRun = false)

        val after = snapshot(fields)
        assertThat(after.mapValues { it.value.fieldName to it.value.instructions }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                short.token to ("Add your name" to ""),
                justUnderLimit.token to ("a".repeat(39) to ""),
                atLimit.token to (englishDefault to "a".repeat(40)),
                blank.token to (englishDefault to "   "),
            ),
        )
        for ((token, row) in after) {
            val original = before.getValue(token)
            assertThat(row.copy(fieldName = original.fieldName, instructions = original.instructions))
                .isEqualTo(original)
            assertThat(userFieldNameTranslation(token)).isEqualTo(LocaleKey.ENGLISH to row.fieldName)
            assertThat(userInstructionsTranslation(token)).isEqualTo(LocaleKey.ENGLISH to row.instructions)
        }
        val logged = TestInfoAppender.takeLastMessagesContaining("Setting field name from instructions")
        assertThat(logged.map { message -> listOf(short, justUnderLimit).single { it.token.id in message }.token })
            .containsExactlyInAnyOrder(short.token, justUnderLimit.token)
    }

    @Test
    fun `writes the French default as the French user source for a French-authored field`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val field = seedField(instructions = LONG_INSTRUCTIONS, brand = frenchBrand, localeKey = LocaleKey.FRENCH)
        val frenchDefault = defaultFor(LocaleKey.FRENCH)

        runBackfill(dryRun = false, brandToken = frenchBrand.token)

        assertThat(snapshot(listOf(field)).getValue(field.token).fieldName).isEqualTo(frenchDefault)
        assertThat(userFieldNameTranslation(field.token)).isEqualTo(LocaleKey.FRENCH to frenchDefault)
    }

    @Test
    fun `writes French short instructions as the French user source for a French-authored field`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val field = seedField(instructions = "Ajoutez votre nom", brand = frenchBrand, localeKey = LocaleKey.FRENCH)

        runBackfill(dryRun = false, brandToken = frenchBrand.token)

        assertThat(snapshot(listOf(field)).getValue(field.token).fieldName).isEqualTo("Ajoutez votre nom")
        assertThat(userFieldNameTranslation(field.token)).isEqualTo(LocaleKey.FRENCH to "Ajoutez votre nom")
        assertThat(userInstructionsTranslation(field.token)).isEqualTo(LocaleKey.FRENCH to "")
    }

    @Test
    fun `a second run changes nothing`() {
        val fields = listOf(seedField(instructions = "Add your name"), seedField(instructions = LONG_INSTRUCTIONS))
        runBackfill(dryRun = false)
        val afterFirstRun = snapshot(fields)

        runBackfill(dryRun = false)

        assertThat(snapshot(fields)).isEqualTo(afterFirstRun)
        assertThat(fields.map { userFieldNameTranslation(it.token) }).containsExactly(
            LocaleKey.ENGLISH to "Add your name",
            LocaleKey.ENGLISH to englishDefault,
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a dry run logs what it would set and changes nothing`() {
        val short = seedField(instructions = "Add your name")
        val long = seedField(instructions = LONG_INSTRUCTIONS)
        val before = snapshot(listOf(short, long))

        runBackfill(dryRun = true)

        assertThat(snapshot(listOf(short, long))).isEqualTo(before)
        assertThat(userFieldNameTranslation(short.token)).isNull()
        assertThat(userFieldNameTranslation(long.token)).isNull()
        assertThat(TestInfoAppender.takeLastMessagesContaining("Would set default field name \"$englishDefault\""))
            .singleElement()
            .asString()
            .contains(long.token.id)
        assertThat(TestInfoAppender.takeLastMessagesContaining("Would set field name from instructions \"Add your name\""))
            .singleElement()
            .asString()
            .contains(short.token.id)
    }

    @Test
    fun `a pilot run only touches the listed products`() {
        val listed = seedField(instructions = "Add your name")
        val unlisted = seedField(instructions = "Add your name")

        runBackfill(dryRun = false, productTokens = listOf(listed.productToken))

        val after = snapshot(listOf(listed, unlisted))
        assertThat(after.getValue(listed.token).fieldName).isEqualTo("Add your name")
        assertThat(after.getValue(unlisted.token).fieldName).isNull()
    }

    @Test
    fun `a brand-scoped run leaves other brands untouched`() {
        val otherBrand = brandBuilderProvider.get().build()
        val inBrand = seedField(instructions = "Add your name")
        val outOfBrand = seedField(instructions = "Add your name", brand = otherBrand)

        runBackfill(dryRun = false)

        val after = snapshot(listOf(inBrand, outOfBrand))
        assertThat(after.getValue(inBrand.token).fieldName).isEqualTo("Add your name")
        assertThat(after.getValue(outOfBrand.token).fieldName).isNull()
    }

    private fun runBackfill(
        dryRun: Boolean,
        productTokens: List<Token<PRODUCT>> = listOf(),
        brandToken: Token<BRAND> = brand.token,
    ) {
        backfila.runBackfill<UnnamedTextCustomizationFieldNameBackfill, _>(
            params = UnnamedTextCustomizationFieldNameBackfill.Parameters(
                brandTokens = brandToken.id,
                productTokens = productTokens.joinToString(",") { it.id },
            ),
            dryRun = dryRun,
        )
    }

    private fun defaultFor(localeKey: LocaleKey): String =
        stringTranslator.get(localeKey, ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY)

    private fun seedField(
        fieldName: String? = null,
        instructions: String,
        brand: BrandEvent = this.brand,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): SeededField = seedFields(
        FieldSeed(fieldName = fieldName, instructions = instructions),
        brand = brand,
        localeKey = localeKey,
    ).single()

    private fun seedFields(
        vararg fields: FieldSeed,
        brand: BrandEvent = this.brand,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): List<SeededField> {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            fields.map { field ->
                val dbCustomization = customizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = field.type,
                        active = field.active,
                        instructions = field.instructions,
                    ),
                    localeKey = localeKey,
                )
                if (field.fieldName != null) {
                    dbCustomization.setFieldName(session, field.fieldName, localeKey)
                }
                session.update(dbCustomization)
                SeededField(productToken = productToken, token = dbCustomization.token)
            }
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

    private data class FieldSeed(
        val type: CustomizationType = CustomizationType.TEXT,
        val active: Boolean = true,
        val fieldName: String? = null,
        val instructions: String = "",
    )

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

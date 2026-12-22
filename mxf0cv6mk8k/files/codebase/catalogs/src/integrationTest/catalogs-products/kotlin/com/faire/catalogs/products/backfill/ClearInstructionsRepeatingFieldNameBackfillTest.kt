package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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

private const val CLEARING_MESSAGE = "Clearing customization instructions that repeat the field name"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ClearInstructionsRepeatingFieldNameBackfillTest {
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
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        TestInfoAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `clears instructions that repeat the field name and leaves the rest`() {
        val exact = seedField(fieldName = "Your name", instructions = "Your name")
        val whitespace = seedField(fieldName = "Your name", instructions = "  Your   name ")
        val inactive = seedField(fieldName = "Initials", instructions = "Initials", active = false)
        val differentCase = seedField(fieldName = "Your name", instructions = "your name")
        val different = seedField(fieldName = "Your name", instructions = "Add the name to engrave")
        val unnamed = seedField(fieldName = null, instructions = "Your name")
        val fields = listOf(exact, whitespace, inactive, differentCase, different, unnamed)
        val before = snapshot(fields)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false)

        val after = snapshot(fields)
        val cleared = listOf(exact, whitespace, inactive).map { it.token }
        for ((token, row) in after) {
            val original = before.getValue(token)
            if (token in cleared) {
                assertThat(row).isEqualTo(original.copy(instructions = ""))
                assertThat(userInstructionsTranslation(token)).isEqualTo(LocaleKey.ENGLISH to "")
            } else {
                assertThat(row).isEqualTo(original)
            }
        }
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>().filter { it.instructions.isEmpty() }.map { it.token })
            .containsExactlyInAnyOrderElementsOf(cleared)
        assertThat(takeLoggedMetadata()).containsExactlyInAnyOrder(
            clearingMetadata(exact, active = true, exactMatch = true, dryRun = false),
            clearingMetadata(whitespace, active = true, exactMatch = false, dryRun = false),
            clearingMetadata(inactive, active = false, exactMatch = true, dryRun = false),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a dry run logs what it would clear and changes nothing`() {
        val field = seedField(fieldName = "Your name", instructions = "Your name")
        val before = snapshot(listOf(field))
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = true)

        assertThat(snapshot(listOf(field))).isEqualTo(before)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
        assertThat(takeLoggedMetadata()).containsExactly(
            clearingMetadata(field, active = true, exactMatch = true, dryRun = true),
        )
    }

    @Test
    fun `a second run changes nothing`() {
        val field = seedField(fieldName = "Your name", instructions = "Your name")
        runBackfill(dryRun = false)
        val afterFirstRun = snapshot(listOf(field))
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false)

        assertThat(snapshot(listOf(field))).isEqualTo(afterFirstRun)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
    }

    @Test
    fun `a pilot run only touches the listed products`() {
        val listed = seedField(fieldName = "Your name", instructions = "Your name")
        val unlisted = seedField(fieldName = "Your name", instructions = "Your name")

        runBackfill(dryRun = false, productTokens = listOf(listed.productToken))

        val after = snapshot(listOf(listed, unlisted))
        assertThat(after.getValue(listed.token).instructions).isEmpty()
        assertThat(after.getValue(unlisted.token).instructions).isEqualTo("Your name")
    }

    @Test
    fun `a brand-scoped run leaves other brands untouched`() {
        val inBrand = seedField(fieldName = "Your name", instructions = "Your name")
        val outOfBrand = seedField(
            fieldName = "Your name",
            instructions = "Your name",
            brand = brandBuilderProvider.get().build(),
        )

        runBackfill(dryRun = false)

        val after = snapshot(listOf(inBrand, outOfBrand))
        assertThat(after.getValue(inBrand.token).instructions).isEmpty()
        assertThat(after.getValue(outOfBrand.token).instructions).isEqualTo("Your name")
    }

    private fun runBackfill(
        dryRun: Boolean,
        productTokens: List<Token<PRODUCT>> = listOf(),
        brandToken: Token<BRAND> = brand.token,
    ) {
        backfila.runBackfill<ClearInstructionsRepeatingFieldNameBackfill, _>(
            params = ClearInstructionsRepeatingFieldNameBackfill.Parameters(
                brandTokens = brandToken.id,
                productTokens = productTokens.joinToString(",") { it.id },
            ),
            dryRun = dryRun,
        )
    }

    private fun seedField(
        fieldName: String?,
        instructions: String,
        active: Boolean = true,
        brand: BrandEvent = this.brand,
    ): SeededField {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        return transactor.callPrimary { session ->
            val dbCustomization = customizationFactory.create(
                session = session,
                dbProduct = ProductQueries.findByToken(session, productToken),
                productCustomization = ProductCustomization(
                    type = CustomizationType.TEXT,
                    active = active,
                    instructions = instructions,
                ),
                localeKey = LocaleKey.ENGLISH,
            )
            if (fieldName != null) {
                dbCustomization.setFieldName(session, fieldName, LocaleKey.ENGLISH)
            }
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

    private fun userInstructionsTranslation(token: Token<PRODUCT_CUSTOMIZATION>): Pair<LocaleKey, String>? =
        transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findByToken(session, token)
                .localizedData
                .map { it.instructionsTranslation }
                .singleOrNull { it.source == TranslationSource.USER }
                ?.let { it.localeKey to it.text }
        }

    private fun clearingMetadata(
        field: SeededField,
        active: Boolean,
        exactMatch: Boolean,
        dryRun: Boolean,
    ): Map<String, Any> = CustomLogDetails.metadata(
        "productToken" to field.productToken.id,
        "customizationToken" to field.token.id,
        "active" to active,
        "exactMatch" to exactMatch,
        "localeKey" to LocaleKey.ENGLISH.toString(),
        "dryRun" to dryRun,
    )

    private fun takeLoggedMetadata(): List<Map<String, Any>> =
        TestInfoAppender.takeLastEntriesContaining { it.message == CLEARING_MESSAGE }.map { entry ->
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

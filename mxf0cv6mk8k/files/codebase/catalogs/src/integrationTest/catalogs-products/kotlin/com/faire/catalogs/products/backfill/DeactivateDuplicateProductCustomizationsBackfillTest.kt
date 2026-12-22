package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.geo.GeoConstraint
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INSTRUCTIONS = "Add the name you would like engraved"
private const val FEE_CENTS = 500L
private val LEGACY_CREATED_AT = DateTime(2022, 6, 1, 0, 0, DateTimeZone.UTC)
private val M2_CREATED_AT = DateTime(2025, 6, 1, 0, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DeactivateDuplicateProductCustomizationsBackfillTest {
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
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        clock.setNow(LEGACY_CREATED_AT)
        brand = brandBuilderProvider.get().build()
        TestInfoAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `keeps the oldest of identical copies and deactivates the rest without touching anything else`() {
        val seed = CopySeed(required = true, minOrderQuantity = 6, retailerInputMaxChars = 30, feeCents = FEE_CENTS)
        val identical = seedProduct(
            seed,
            seed.copy(instructions = "  $INSTRUCTIONS "),
            seed.copy(instructions = "$INSTRUCTIONS\r\n\n"),
        )
        val deleted = seedProduct(CopySeed(fieldName = "Engraving"), CopySeed(fieldName = "Engraving \n"))
        brandUserTesterFactory.signUp(brand).deleteProduct(deleted.productToken.id)
        val copies = identical.copyTokens + deleted.copyTokens
        val before = snapshot(copies)
        assertThat(before.getValue(identical.copyTokens[2]).instructions).isEqualTo("$INSTRUCTIONS\r\n\n")
        assertThat(before.getValue(deleted.copyTokens[1]).fieldName).isEqualTo("Engraving \n")

        runBackfill(dryRun = false)

        val after = snapshot(copies)
        assertThat(after.mapValues { it.value.active }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                identical.copyTokens[0] to true,
                identical.copyTokens[1] to false,
                identical.copyTokens[2] to false,
                deleted.copyTokens[0] to true,
                deleted.copyTokens[1] to false,
            ),
        )
        assertThat(after.mapValues { it.value.copy(active = true) }).isEqualTo(before)
        assertThat(after.getValue(identical.copyTokens[2]).additionalCharges).containsExactly(usaFee(FEE_CENTS))
        val logged = takeLoggedMetadata("Deactivating duplicate customizations")
        assertThat(logged).hasSize(2)
        assertThat(logged).contains(
            CustomLogDetails.metadata(
                "productToken" to identical.productToken.id,
                "keptCustomizationToken" to identical.copyTokens[0].id,
                "deactivatedCustomizationTokens" to listOf(identical.copyTokens[1].id, identical.copyTokens[2].id),
                "openCartAnswers" to 0L,
                "dryRun" to false,
            ),
        )
    }

    @Test
    fun `keeps the copy with the most open cart answers, then the oldest`() {
        val mostAnswered = seedProduct(CopySeed(), CopySeed(), CopySeed())
        val tied = seedProduct(CopySeed(), CopySeed(), CopySeed())

        runBackfill(
            dryRun = false,
            openCartAnswerCounts = mapOf(
                mostAnswered.copyTokens[1] to 1,
                mostAnswered.copyTokens[2] to 4,
                tied.copyTokens[1] to 2,
                tied.copyTokens[2] to 2,
            ),
        )

        assertThat(activeByToken(mostAnswered.copyTokens + tied.copyTokens)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                mostAnswered.copyTokens[0] to false,
                mostAnswered.copyTokens[1] to false,
                mostAnswered.copyTokens[2] to true,
                tied.copyTokens[0] to false,
                tied.copyTokens[1] to true,
                tied.copyTokens[2] to false,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `leaves copies that differ in any setting for the brand to review`() {
        val base = CopySeed(minOrderQuantity = 6, feeCents = FEE_CENTS)
        val differing = listOf(
            seedProduct(base, base.copy(instructions = "Add the initials you would like engraved")),
            seedProduct(base, base.copy(fieldName = "Engraving")),
            seedProduct(base, base.copy(required = true)),
            seedProduct(base, base.copy(minOrderQuantity = 12)),
            seedProduct(base, base.copy(retailerInputMaxChars = 30)),
            seedProduct(base, base.copy(feeCents = 1_000)),
            seedProduct(base, base.copy(feeCents = null)),
        )

        runBackfill(dryRun = false)

        assertThat(activeByToken(differing.flatMap { it.copyTokens }).values).containsOnly(true)
        assertThat(takeLoggedMetadata("Skipping product with differing duplicate customizations"))
            .containsExactlyInAnyOrderElementsOf(
                differing.map { product ->
                    CustomLogDetails.metadata(
                        "productToken" to product.productToken.id,
                        "customizationTokens" to product.copyTokens.map { it.id },
                        "dryRun" to false,
                    )
                },
            )
    }

    @Test
    fun `leaves products without several active legacy text copies alone`() {
        val untouched = listOf(
            seedProduct(CopySeed()),
            seedProduct(CopySeed(), CopySeed(createdAt = M2_CREATED_AT)),
            seedProduct(CopySeed(), CopySeed(type = CustomizationType.LIST)),
            seedProduct(CopySeed(), CopySeed(active = false)),
        )
        val copies = untouched.flatMap { it.copyTokens }
        val before = snapshot(copies)

        runBackfill(dryRun = false)

        assertThat(snapshot(copies)).isEqualTo(before)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a dry run logs what it would do and changes nothing`() {
        val product = seedProduct(CopySeed(), CopySeed())
        val before = snapshot(product.copyTokens)

        runBackfill(dryRun = true)

        assertThat(snapshot(product.copyTokens)).isEqualTo(before)
        assertThat(takeLoggedMetadata("Deactivating duplicate customizations")).containsExactly(
            CustomLogDetails.metadata(
                "productToken" to product.productToken.id,
                "keptCustomizationToken" to product.copyTokens[0].id,
                "deactivatedCustomizationTokens" to listOf(product.copyTokens[1].id),
                "openCartAnswers" to 0L,
                "dryRun" to true,
            ),
        )
    }

    @Test
    fun `a second run changes nothing`() {
        val product = seedProduct(CopySeed(), CopySeed(), CopySeed())
        runBackfill(dryRun = false)
        val afterFirstRun = snapshot(product.copyTokens)

        runBackfill(dryRun = false, openCartAnswerCounts = mapOf(product.copyTokens[2] to 1))

        assertThat(snapshot(product.copyTokens)).isEqualTo(afterFirstRun)
    }

    @Test
    fun `a pilot run only touches the listed products`() {
        val listed = seedProduct(CopySeed(), CopySeed())
        val unlisted = seedProduct(CopySeed(), CopySeed())

        runBackfill(dryRun = false, productTokens = listOf(listed.productToken))

        assertThat(activeByToken(listed.copyTokens + unlisted.copyTokens)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                listed.copyTokens[0] to true,
                listed.copyTokens[1] to false,
                unlisted.copyTokens[0] to true,
                unlisted.copyTokens[1] to true,
            ),
        )
    }

    @Test
    fun `refuses to start with malformed answer counts`() {
        val product = seedProduct(CopySeed(), CopySeed())
        val before = snapshot(product.copyTokens)

        assertThatThrownBy {
            backfila.runBackfill<DeactivateDuplicateProductCustomizationsBackfill, _>(
                params = DeactivateDuplicateProductCustomizationsBackfill.Parameters(
                    brandTokens = brand.token.id,
                    openCartAnswerCounts = product.copyTokens[1].id,
                ),
                dryRun = false,
            )
        }.hasRootCauseMessage(
            "Expected token:value with a non-negative value but got \"${product.copyTokens[1].id}\"",
        )
        assertThat(snapshot(product.copyTokens)).isEqualTo(before)
    }

    private fun runBackfill(
        dryRun: Boolean,
        productTokens: List<Token<PRODUCT>> = listOf(),
        openCartAnswerCounts: Map<Token<PRODUCT_CUSTOMIZATION>, Int> = mapOf(),
    ) {
        backfila.runBackfill<DeactivateDuplicateProductCustomizationsBackfill, _>(
            params = DeactivateDuplicateProductCustomizationsBackfill.Parameters(
                brandTokens = brand.token.id,
                productTokens = productTokens.joinToString(",") { it.id },
                openCartAnswerCounts = openCartAnswerCounts.entries.joinToString(",") { (token, count) ->
                    "${token.id}:$count"
                },
            ),
            dryRun = dryRun,
        )
    }

    private fun seedProduct(vararg copies: CopySeed): SeededProduct {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val copyTokens = copies.mapIndexed { index, copy ->
            clock.setNow(copy.createdAt.plusMinutes(index))
            transactor.callPrimary { session ->
                val dbProduct = ProductQueries.findByToken(session, productToken)
                val dbCustomization = customizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = copy.type,
                        active = copy.active,
                        instructions = copy.instructions,
                        required = copy.required,
                        minOrderQuantity = copy.minOrderQuantity,
                        retailerInputMaxChars = copy.retailerInputMaxChars,
                        additionalCharges = listOfNotNull(
                            copy.feeCents?.let {
                                ProductCustomizationAdditionalCharge(
                                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                    additionalCharge = FaireMoney(amountCents = it, currency = "USD"),
                                )
                            },
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                if (copy.fieldName != null) {
                    dbCustomization.setFieldName(session, copy.fieldName, LocaleKey.ENGLISH)
                }
                session.update(dbCustomization)
                dbCustomization.token
            }
        }
        clock.setNow(LEGACY_CREATED_AT)
        return SeededProduct(productToken = productToken, copyTokens = copyTokens)
    }

    private fun takeLoggedMetadata(message: String): List<Map<String, Any>> =
        TestInfoAppender.takeLastEntriesContaining { it.message == message }.map { entry ->
            entry.metadata.filterKeys { it.startsWith(LogMetadataKeys.CUSTOM_LOG_DETAILS_PREFIX) }
        }

    private fun activeByToken(tokens: List<Token<PRODUCT_CUSTOMIZATION>>): Map<Token<PRODUCT_CUSTOMIZATION>, Boolean> =
        snapshot(tokens).mapValues { it.value.active }

    private fun snapshot(tokens: List<Token<PRODUCT_CUSTOMIZATION>>): Map<Token<PRODUCT_CUSTOMIZATION>, CopyRow> =
        transactor.callPrimaryReadOnly { session ->
            tokens.associateWith { token ->
                val dbCustomization = ProductCustomizationQueries.findByToken(session, token)
                CopyRow(
                    active = dbCustomization.active,
                    instructions = dbCustomization.instructions,
                    fieldName = dbCustomization.fieldName,
                    required = dbCustomization.required,
                    minOrderQuantity = dbCustomization.minOrderQuantity.quantity,
                    retailerInputMaxChars = dbCustomization.retailerInputMaxChars,
                    orderIndex = dbCustomization.orderIndex,
                    additionalCharges = dbCustomization.additionalChargeAmounts.map { it.geoConstraint to it.chargeAmount },
                )
            }
        }

    private fun usaFee(cents: Long): Pair<GeoConstraint, FaireMoney> =
        GeoConstraints.USA_GEOCONSTRAINT to FaireMoney(amountCents = cents, currency = "USD")

    private data class CopySeed(
        val type: CustomizationType = CustomizationType.TEXT,
        val active: Boolean = true,
        val instructions: String = INSTRUCTIONS,
        val fieldName: String? = null,
        val required: Boolean = false,
        val minOrderQuantity: Long = 0,
        val retailerInputMaxChars: Long? = null,
        val feeCents: Long? = null,
        val createdAt: DateTime = LEGACY_CREATED_AT,
    )

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val copyTokens: List<Token<PRODUCT_CUSTOMIZATION>>,
    )

    private data class CopyRow(
        val active: Boolean,
        val instructions: String,
        val fieldName: String?,
        val required: Boolean,
        val minOrderQuantity: Long,
        val retailerInputMaxChars: Long,
        val orderIndex: Int,
        val additionalCharges: List<Pair<GeoConstraint, FaireMoney>>,
    )
}

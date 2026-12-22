package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.ProductCustomizationOrderIndexTestFixtures
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductCustomizationOrderIndexBackfillTest {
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
    fun `reorders tied customizations into the requested order and publishes the new indexes`() {
        val product = seedProduct(active = listOf(true, false, true))
        val first = product.customizationTokens[0]
        val second = product.customizationTokens[1]
        val third = product.customizationTokens[2]
        val requestedOrder = listOf(third, first, second)
        eventBus.clearEvents<ProductCustomizationEvent>()
        eventBus.clearEvents<ProductEvent>()

        runBackfill(dryRun = false, products = listOf(product), order = requestedOrder)

        assertThat(storedOrder(product.productToken)).containsExactlyElementsOf(requestedOrder)
        assertThat(orderIndexes(product.customizationTokens)).containsExactlyInAnyOrderEntriesOf(
            requestedOrder.withIndex().associate { (index, token) -> token to index },
        )
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>().associate { it.token to it.orderIndex })
            .containsExactlyInAnyOrderEntriesOf(mapOf(first to 1, second to 2))
        assertThat(eventBus.takeEvents<ProductEvent>().last().customizations.map { it.token })
            .containsExactlyElementsOf(requestedOrder)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips and logs products it cannot safely reorder`() {
        val missingOne = seedProduct(active = listOf(true, true, true))
        val duplicateIndexes = seedProduct(active = listOf(true, true))
        val alreadyOrdered = seedProduct(active = listOf(true, true), tied = false)
        val products = listOf(missingOne, duplicateIndexes, alreadyOrdered)
        val tokens = products.flatMap { it.customizationTokens }
        val before = orderIndexes(tokens)

        runBackfill(
            dryRun = false,
            products = products,
            indexByToken = positions(missingOne.customizationTokens.take(2).reversed()) +
                duplicateIndexes.customizationTokens.associateWith { 0 } +
                positions(alreadyOrdered.customizationTokens.reversed()),
        )

        assertThat(orderIndexes(tokens)).isEqualTo(before)
        assertThat(takeLoggedMetadata("Skipping product customization reorder")).containsExactlyInAnyOrder(
            skipMetadata(missingOne, "MISSING_FROM_REQUESTED_ORDER", listOf(missingOne.customizationTokens[2])),
            skipMetadata(duplicateIndexes, "DUPLICATE_REQUESTED_INDEXES"),
            skipMetadata(alreadyOrdered, "NO_TIED_ORDER_INDEX"),
        )
    }

    @Test
    fun `leaves products that are not listed untouched`() {
        val listed = seedProduct(active = listOf(true, true))
        val unlisted = seedProduct(active = listOf(true, true))
        val unlistedBefore = orderIndexes(unlisted.customizationTokens)

        runBackfill(
            dryRun = false,
            products = listOf(listed),
            order = listed.customizationTokens.reversed() + unlisted.customizationTokens.reversed(),
        )

        assertThat(storedOrder(listed.productToken)).containsExactlyElementsOf(listed.customizationTokens.reversed())
        assertThat(orderIndexes(unlisted.customizationTokens)).isEqualTo(unlistedBefore)
    }

    @Test
    fun `a dry run changes nothing and a second run publishes nothing`() {
        val product = seedProduct(active = listOf(true, true))
        val requestedOrder = product.customizationTokens.reversed()
        val before = orderIndexes(product.customizationTokens)

        runBackfill(dryRun = true, products = listOf(product), order = requestedOrder)
        assertThat(orderIndexes(product.customizationTokens)).isEqualTo(before)

        runBackfill(dryRun = false, products = listOf(product), order = requestedOrder)
        val afterFirstRun = orderIndexes(product.customizationTokens)
        eventBus.clearEvents<ProductCustomizationEvent>()
        runBackfill(dryRun = false, products = listOf(product), order = requestedOrder)

        assertThat(orderIndexes(product.customizationTokens)).isEqualTo(afterFirstRun)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
    }

    @Test
    fun `refuses to start with malformed order indexes`() {
        val product = seedProduct(active = listOf(true, true))

        assertThatThrownBy {
            backfila.runBackfill<ProductCustomizationOrderIndexBackfill, _>(
                params = ProductCustomizationOrderIndexBackfill.Parameters(
                    productTokens = product.productToken.id,
                    customizationOrderIndexes = product.customizationTokens[0].id,
                ),
                dryRun = false,
            )
        }.hasRootCauseMessage(
            "Expected token:value with a non-negative value but got \"${product.customizationTokens[0].id}\"",
        )
    }

    private fun runBackfill(
        dryRun: Boolean,
        products: List<SeededProduct>,
        order: List<Token<PRODUCT_CUSTOMIZATION>>,
    ) = runBackfill(dryRun = dryRun, products = products, indexByToken = positions(order))

    private fun runBackfill(
        dryRun: Boolean,
        products: List<SeededProduct>,
        indexByToken: Map<Token<PRODUCT_CUSTOMIZATION>, Int>,
    ) {
        backfila.runBackfill<ProductCustomizationOrderIndexBackfill, _>(
            params = ProductCustomizationOrderIndexBackfill.Parameters(
                productTokens = products.joinToString(",") { it.productToken.id },
                customizationOrderIndexes = indexByToken.entries.joinToString(",") { "${it.key.id}:${it.value}" },
            ),
            dryRun = dryRun,
        )
    }

    private fun positions(order: List<Token<PRODUCT_CUSTOMIZATION>>): Map<Token<PRODUCT_CUSTOMIZATION>, Int> =
        order.withIndex().associate { (index, token) -> token to index }

    private fun skipMetadata(
        product: SeededProduct,
        reason: String,
        missingTokens: List<Token<PRODUCT_CUSTOMIZATION>> = listOf(),
    ): Map<String, Any> = CustomLogDetails.metadata(
        "productToken" to product.productToken.id,
        "reason" to reason,
        "missingCustomizationTokens" to missingTokens.map { it.id },
        "dryRun" to false,
    )

    private fun seedProduct(active: List<Boolean>, tied: Boolean = true): SeededProduct {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val customizationTokens = active.map { isActive ->
            transactor.callPrimary { session ->
                customizationFactory.create(
                    session = session,
                    dbProduct = ProductQueries.findByToken(session, productToken),
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        active = isActive,
                        instructions = "Add the name you would like engraved",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                ).token
            }
        }
        if (tied) {
            transactor.callPrimary { session ->
                ProductCustomizationOrderIndexTestFixtures.tieOrderIndexes(
                    session = session,
                    dbProduct = ProductQueries.findByToken(session, productToken),
                )
            }
        }
        return SeededProduct(productToken = productToken, customizationTokens = customizationTokens)
    }

    private fun storedOrder(productToken: Token<PRODUCT>): List<Token<PRODUCT_CUSTOMIZATION>> =
        transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getCustomizationsIncludingInactive().map { it.token }
        }

    private fun orderIndexes(tokens: List<Token<PRODUCT_CUSTOMIZATION>>): Map<Token<PRODUCT_CUSTOMIZATION>, Int> =
        transactor.callPrimaryReadOnly { session ->
            tokens.associateWith { ProductCustomizationQueries.findByToken(session, it).orderIndex }
        }

    private fun takeLoggedMetadata(message: String): List<Map<String, Any>> =
        TestInfoAppender.takeLastEntriesContaining { it.message == message }.map { entry ->
            entry.metadata.filterKeys { it.startsWith(LogMetadataKeys.CUSTOM_LOG_DETAILS_PREFIX) }
        }

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val customizationTokens: List<Token<PRODUCT_CUSTOMIZATION>>,
    )
}

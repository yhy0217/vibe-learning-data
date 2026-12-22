package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender.LogData
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_REPAIR_LOG_MESSAGE = "Repairing product option variations from the variation map"
private const val CELL_REWRITE_LOG_MESSAGE = "Planning product option variation cell rewrite"
private const val CELL_DROP_LOG_MESSAGE = "Planning product option variation cell drop"
private const val OPTION_SKIP_LOG_MESSAGE = "Skipping deleted option variation repair"
private const val PRODUCT_SKIP_LOG_MESSAGE = "Skipping product option variation repair"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsRepairProductOptionVariationsBackfillTest {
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
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.ITALIAN)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dry run does not write and wet run remaps stale pov rows through setVariations`() {
        val product = createGoldProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        corruptGoldOption(productToken)
        val optionToken = optionToken(productToken)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
        )

        TestInfoAppender.reset()
        runBackfill(productToken, dryRun = true)
        assertGoldCellRewriteLogs(productToken, optionToken, dryRun = true)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
        )

        TestInfoAppender.reset()
        runBackfill(productToken, dryRun = false)
        assertGoldCellRewriteLogs(productToken, optionToken, dryRun = false)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductQueries.findByToken(session, productToken).getNonDeletedOptions().single()
            assertThat(dbOption.getUntranslatedName()).isEqualTo("MARRONE / MATRIMONIALE - 260X260")
        }
    }

    @Test
    fun `deleted option with no pov is a no-op and does not skip live repairs`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(session, deletedOption, listOf())
            deletedOption.states.delete()
            session.update(deletedOption)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.optionsIncludingDeleted.single { it.token == liveToken },
                newVariations = englishBrownMatrimonial(),
            )
        }

        eventBus.clearAllEvents()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf(),
            expectLinked = false,
            expectDeleted = true,
        )
        assertNoOptionEvent(deletedToken)
    }

    @Test
    fun `deleted unresolved option does not skip live resolved repairs`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.optionsIncludingDeleted.single { it.token == liveToken },
                newVariations = englishBrownMatrimonial(),
            )
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = listOf(
                    ProductVariation(name = "DoesNotExist", value_ = "Anywhere"),
                    ProductVariation(name = "AlsoMissing", value_ = "Nowhere"),
                ),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf("DoesNotExist" to "Anywhere", "AlsoMissing" to "Nowhere"),
            expectLinked = false,
            expectDeleted = true,
        )
    }

    @Test
    fun `live unresolved still skips the product including deleted resolved options`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.optionsIncludingDeleted.single { it.token == liveToken },
                newVariations = listOf(
                    ProductVariation(name = "DoesNotExist", value_ = "Anywhere"),
                    ProductVariation(name = "AlsoMissing", value_ = "Nowhere"),
                ),
            )
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = englishBrownMatrimonial(),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = listOf("DoesNotExist" to "Anywhere", "AlsoMissing" to "Nowhere"),
            expectLinked = false,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
            expectDeleted = true,
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips remapping a deleted option whose planned tuple is occupied by a live option`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = englishGrayMatrimonial(),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        TestInfoAppender.reset()
        eventBus.clearAllEvents()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianGrigioMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf("Color" to "GRAY", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
            expectDeleted = true,
        )
        assertNoOptionEvent(deletedToken)
        val skipLogs = TestInfoAppender.takeEntries().filter { it.message == OPTION_SKIP_LOG_MESSAGE }
        assertThat(skipLogs).hasSize(1)
        with(skipLogs.single().metadata) {
            assertThat(this).containsEntry(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
            assertThat(this).containsEntry(
                CustomLogDetails.key("result"),
                CatalogsRepairProductOptionVariationsBackfillOptionMetric.Result.SKIPPED_DELETED_TUPLE_OCCUPIED.name,
            )
            assertThat(this).containsEntry(CustomLogDetails.key("optionToken"), deletedToken.id)
            assertThat(this).containsEntry(CustomLogDetails.key("optionDeleted"), true)
            assertThat(this).containsEntry(CustomLogDetails.key("collidesWith"), liveToken.id)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips remapping a deleted option whose planned tuple matches a stale live option remap`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.optionsIncludingDeleted.single { it.token == liveToken },
                newVariations = englishBrownMatrimonial(),
            )
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = englishBrownMatrimonial(),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        TestInfoAppender.reset()
        eventBus.clearAllEvents()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
            expectDeleted = true,
        )
        assertNoOptionEvent(deletedToken)
        val skipLogs = TestInfoAppender.takeEntries().filter { it.message == OPTION_SKIP_LOG_MESSAGE }
        assertThat(skipLogs).hasSize(1)
        with(skipLogs.single().metadata) {
            assertThat(this).containsEntry(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
            assertThat(this).containsEntry(
                CustomLogDetails.key("result"),
                CatalogsRepairProductOptionVariationsBackfillOptionMetric.Result.SKIPPED_DELETED_TUPLE_OCCUPIED.name,
            )
            assertThat(this).containsEntry(CustomLogDetails.key("optionToken"), deletedToken.id)
            assertThat(this).containsEntry(CustomLogDetails.key("optionDeleted"), true)
            assertThat(this).containsEntry(CustomLogDetails.key("collidesWith"), liveToken.id)
        }
    }

    @Test
    fun `already linked deleted option does not emit an option event`() {
        val productToken = createGoldProduct().token!!.toToken<PRODUCT>()
        val optionToken = optionToken(productToken)
        transactor.callPrimary { session ->
            val dbOption = ProductQueries.findByToken(session, productToken).optionsIncludingDeleted.single()
            dbOption.states.delete()
            session.update(dbOption)
        }

        eventBus.clearAllEvents()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = optionToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = true,
        )
        assertNoOptionEvent(optionToken)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `remaps a deleted resolved option when no other option occupies the planned tuple`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = englishBrownMatrimonial(),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        TestInfoAppender.reset()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianGrigioMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = true,
        )
        val rewriteLogs = TestInfoAppender.takeEntries().filter { it.message == CELL_REWRITE_LOG_MESSAGE }
        assertThat(rewriteLogs.map { cellChangeKey(it) }).containsExactlyInAnyOrder(
            "Color|BROWN|Colore|MARRONE",
            "Size|MATRIMONIAL - 260X260|Misura|MATRIMONIALE - 260X260",
        )
        for (log in rewriteLogs) {
            assertThat(log.metadata).containsEntry(CustomLogDetails.key("optionDeleted"), true)
            assertThat(log.metadata).containsEntry(CustomLogDetails.key("optionToken"), deletedToken.id)
        }
    }

    @Test
    fun `deleted same-option collision does not skip live resolved repairs`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val liveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val deletedToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.optionsIncludingDeleted.single { it.token == liveToken },
                newVariations = englishBrownMatrimonial(),
            )
            val deletedOption = dbProduct.optionsIncludingDeleted.single { it.token == deletedToken }
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = deletedOption,
                newVariations = listOf(
                    ProductVariation(name = "Colore", value_ = "GRIGIO"),
                    ProductVariation(name = "Color", value_ = "BROWN"),
                ),
            )
            deletedOption.states.delete()
            session.update(deletedOption)
        }

        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = liveToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = deletedToken,
            expectedCells = listOf("Colore" to "GRIGIO", "Color" to "BROWN"),
            expectLinked = null,
            expectDeleted = true,
        )
    }

    @Test
    fun `skips a resolved option when the product also has an unresolved option`() {
        val product = createGoldProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbOption = dbProduct.getNonDeletedOptions().single()
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbOption,
                newVariations = listOf(
                    ProductVariation(name = "Color", value_ = "BROWN"),
                    ProductVariation(name = "DoesNotExist", value_ = "Anywhere"),
                ),
            )
        }

        runBackfill(productToken, dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val variations = ProductQueries.findByToken(session, productToken)
                .getNonDeletedOptions()
                .single()
                .getOrderedVariations()
            assertThat(variations.map { it.name to it.value }).containsExactlyInAnyOrder(
                "Color" to "BROWN",
                "DoesNotExist" to "Anywhere",
            )
            assertThat(variations).allMatch { it.productVariationMapEntryValue == null }
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips the product when a stale live option plans the same tuple as another live option`() {
        val productToken = createGoldProductWithGrayAndBrown().token!!.toToken<PRODUCT>()
        val linkedLiveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val staleLiveToken = optionTokenForCells(
            productToken,
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.getNonDeletedOptions().single { it.token == staleLiveToken },
                newVariations = listOf(
                    ProductVariation(name = "Color", value_ = "BROWN"),
                    ProductVariation(name = "Size", value_ = "MATRIMONIAL - 260X260"),
                ),
            )
        }

        TestInfoAppender.reset()
        eventBus.clearAllEvents()
        runBackfill(productToken, dryRun = false)

        assertOptionVariationState(
            productToken = productToken,
            optionToken = linkedLiveToken,
            expectedCells = italianMarroneMatrimoniale(),
            expectLinked = true,
            expectDeleted = false,
        )
        assertOptionVariationState(
            productToken = productToken,
            optionToken = staleLiveToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
            expectDeleted = false,
        )
        assertNoOptionEvent(linkedLiveToken)
        assertNoOptionEvent(staleLiveToken)
        val skipLogs = TestInfoAppender.takeEntries().filter { it.message == PRODUCT_SKIP_LOG_MESSAGE }
        assertThat(skipLogs).hasSize(1)
        with(skipLogs.single().metadata) {
            assertThat(this).containsEntry(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
            assertThat(this).containsEntry(
                CustomLogDetails.key("result"),
                CatalogsRepairProductOptionVariationsBackfillMetric.Result.SKIPPED_COLLISION.name,
            )
            assertThat(this.getValue(CustomLogDetails.key("collidesWith")))
                .isIn(linkedLiveToken.id, staleLiveToken.id)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `deletes a stale row when the catalog-locale cell already exists on the option`() {
        val product = createGoldProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbOption = dbProduct.getNonDeletedOptions().single()
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbOption,
                newVariations = listOf(
                    ProductVariation(name = "Colore", value_ = "MARRONE"),
                    ProductVariation(name = "Misura", value_ = "MATRIMONIALE - 260X260"),
                    ProductVariation(name = "Color", value_ = "BROWN"),
                ),
            )
        }
        val optionToken = optionToken(productToken)

        TestInfoAppender.reset()
        runBackfill(productToken, dryRun = false)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
        val dropLogs = TestInfoAppender.takeEntries().filter { it.message == CELL_DROP_LOG_MESSAGE }
        assertThat(dropLogs).hasSize(1)
        assertCellChangeLog(
            log = dropLogs.single(),
            productToken = productToken,
            optionToken = optionToken,
            dryRun = false,
            oldName = "Color",
            oldValue = "BROWN",
            newName = "Colore",
            newValue = "MARRONE",
            dropped = true,
        )
    }

    @Test
    fun `does not repair products omitted from the token list`() {
        val included = createGoldProduct()
        val excluded = createGoldProduct()
        val includedToken = included.token!!.toToken<PRODUCT>()
        val excludedToken = excluded.token!!.toToken<PRODUCT>()
        corruptGoldOption(includedToken)
        corruptGoldOption(excludedToken)

        runBackfill(includedToken, dryRun = false)

        assertVariationState(
            productToken = includedToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
        assertVariationState(
            productToken = excludedToken,
            expectedCells = listOf("Color" to "BROWN", "Size" to "MATRIMONIAL - 260X260"),
            expectLinked = false,
        )
    }

    @Test
    fun `includeAllProducts repairs all non-soft-deleted products`() {
        val first = createGoldProduct()
        val second = createGoldProduct()
        val firstToken = first.token!!.toToken<PRODUCT>()
        val secondToken = second.token!!.toToken<PRODUCT>()
        corruptGoldOption(firstToken)
        corruptGoldOption(secondToken)

        backfila.runBackfill<CatalogsRepairProductOptionVariationsBackfill, _>(
            dryRun = false,
            params = CatalogsRepairProductOptionVariationsBackfill.Parameters(includeAllProducts = true),
        )

        assertVariationState(
            productToken = firstToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
        assertVariationState(
            productToken = secondToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
    }

    @Test
    fun `rejects blank productTokens when includeAllProducts is false`() {
        assertThatThrownBy {
            backfila.runBackfill<CatalogsRepairProductOptionVariationsBackfill, _>(
                dryRun = true,
                params = CatalogsRepairProductOptionVariationsBackfill.Parameters(),
            )
        }.isIllegalArgumentException(CatalogsRepairProductOptionVariationsBackfill.Parameters.SELECTION_REQUIRED_MESSAGE)
    }

    @Test
    fun `rejects productTokens together with includeAllProducts`() {
        val productToken = createGoldProduct().token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            backfila.runBackfill<CatalogsRepairProductOptionVariationsBackfill, _>(
                dryRun = true,
                params = CatalogsRepairProductOptionVariationsBackfill.Parameters(
                    productTokens = productToken.id,
                    includeAllProducts = true,
                ),
            )
        }.isIllegalArgumentException(CatalogsRepairProductOptionVariationsBackfill.Parameters.SELECTION_REQUIRED_MESSAGE)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `wet run restores the join for case-only name mismatches`() {
        val product = createGoldProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = optionToken(productToken)
        val oldIds = corruptCaseOnlyNameOption(productToken)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("colore" to "MARRONE", "misura" to "MATRIMONIALE - 260X260"),
            expectLinked = false,
        )

        TestInfoAppender.reset()
        runBackfill(productToken, dryRun = false)

        assertVariationState(
            productToken = productToken,
            expectedCells = listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
            expectLinked = true,
        )
        transactor.callPrimaryReadOnly { session ->
            val variations = ProductQueries.findByToken(session, productToken)
                .getNonDeletedOptions()
                .single()
                .getOrderedVariations()
            assertThat(variations.map { it.id }).doesNotContainAnyElementsOf(oldIds)
        }
        val rewriteLogs = TestInfoAppender.takeEntries().filter { it.message == CELL_REWRITE_LOG_MESSAGE }
        assertThat(rewriteLogs.map { cellChangeKey(it) }).containsExactlyInAnyOrder(
            "colore|MARRONE|Colore|MARRONE",
            "misura|MATRIMONIALE - 260X260|Misura|MATRIMONIALE - 260X260",
        )
        for (log in rewriteLogs) {
            val oldName = log.metadata.getValue(CustomLogDetails.key("oldName")) as String
            val oldValue = log.metadata.getValue(CustomLogDetails.key("oldValue")) as String
            val newName = log.metadata.getValue(CustomLogDetails.key("newName")) as String
            val newValue = log.metadata.getValue(CustomLogDetails.key("newValue")) as String
            assertCellChangeLog(
                log = log,
                productToken = productToken,
                optionToken = optionToken,
                dryRun = false,
                oldName = oldName,
                oldValue = oldValue,
                newName = newName,
                newValue = newValue,
                dropped = false,
            )
        }
    }

    private fun createGoldProduct(): Product {
        return productBuilderProvider.get()
            .setLocaleKey(LocaleKey.ITALIAN)
            .addProductOptions(
                ProductOption(
                    variations = italianMarroneMatrimoniale().map { (name, value) ->
                        ProductVariation(name = name, value_ = value)
                    },
                ),
            )
            .build(brand)
    }

    private fun createGoldProductWithGrayAndBrown(): Product {
        return productBuilderProvider.get()
            .setLocaleKey(LocaleKey.ITALIAN)
            .addProductOptions(
                ProductOption(
                    variations = italianMarroneMatrimoniale().map { (name, value) ->
                        ProductVariation(name = name, value_ = value)
                    },
                ),
                ProductOption(
                    variations = italianGrigioMatrimoniale().map { (name, value) ->
                        ProductVariation(name = name, value_ = value)
                    },
                ),
            )
            .build(brand)
    }

    private fun corruptCaseOnlyNameOption(
        productToken: Token<PRODUCT>,
    ): List<Id<DbCatalogProductOptionVariation>> {
        return transactor.callPrimary { session ->
            val dbOption = ProductQueries.findByToken(session, productToken).getNonDeletedOptions().single()
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbOption,
                newVariations = listOf(
                    ProductVariation(name = "tmpColor", value_ = "tmpBrown"),
                    ProductVariation(name = "tmpSize", value_ = "tmpSize"),
                ),
            )
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbOption,
                newVariations = listOf(
                    ProductVariation(name = "colore", value_ = "MARRONE"),
                    ProductVariation(name = "misura", value_ = "MATRIMONIALE - 260X260"),
                ),
            )
            dbOption.getOrderedVariations().map { it.id }
        }
    }

    private fun corruptGoldOption(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            setEnglishTranslations(session, dbProduct)
            dbProductOptionFactory.setVariations(
                session = session,
                dbProductOption = dbProduct.getNonDeletedOptions().single(),
                newVariations = listOf(
                    ProductVariation(name = "Color", value_ = "BROWN"),
                    ProductVariation(name = "Size", value_ = "MATRIMONIAL - 260X260"),
                ),
            )
        }
    }

    private fun setEnglishTranslations(session: WriteSession, dbProduct: DbCatalogProduct) {
        for (entry in dbProduct.variationMap.entries) {
            val englishName = when (entry.name.normalizedName) {
                "Colore" -> "Color"
                "Misura" -> "Size"
                else -> continue
            }
            entry.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
                .nameTranslation
                .setText(session, englishName)

            for (value in entry.valueEntries) {
                val englishValue = when (value.value) {
                    "MARRONE" -> "BROWN"
                    "GRIGIO" -> "GRAY"
                    "MATRIMONIALE - 260X260" -> "MATRIMONIAL - 260X260"
                    else -> continue
                }
                value.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
                    .valueTranslation
                    .setText(session, englishValue)
            }
        }
    }

    private fun assertVariationState(
        productToken: Token<PRODUCT>,
        expectedCells: List<Pair<String, String>>,
        expectLinked: Boolean,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val variations = ProductQueries.findByToken(session, productToken)
                .getNonDeletedOptions()
                .single()
                .getOrderedVariations()
            assertThat(variations.map { it.name to it.value }).containsExactlyInAnyOrderElementsOf(expectedCells)
            assertThat(variations).allMatch { (it.productVariationMapEntryValue != null) == expectLinked }
        }
    }

    private fun runBackfill(productToken: Token<PRODUCT>, dryRun: Boolean) {
        backfila.runBackfill<CatalogsRepairProductOptionVariationsBackfill, _>(
            dryRun = dryRun,
            params = CatalogsRepairProductOptionVariationsBackfill.Parameters(productToken),
        )
    }

    private fun optionToken(productToken: Token<PRODUCT>): Token<PRODUCT_OPTION> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getNonDeletedOptions().single().token
        }
    }

    private fun assertGoldCellRewriteLogs(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        dryRun: Boolean,
    ) {
        val entries = TestInfoAppender.takeEntries()
        assertThat(entries.map { it.message }).contains(PRODUCT_REPAIR_LOG_MESSAGE)
        val rewriteLogs = entries.filter { it.message == CELL_REWRITE_LOG_MESSAGE }
        assertThat(rewriteLogs).hasSize(2)
        assertThat(rewriteLogs.map { cellChangeKey(it) }).containsExactlyInAnyOrder(
            "Color|BROWN|Colore|MARRONE",
            "Size|MATRIMONIAL - 260X260|Misura|MATRIMONIALE - 260X260",
        )
        for (log in rewriteLogs) {
            val oldName = log.metadata.getValue(CustomLogDetails.key("oldName")) as String
            val oldValue = log.metadata.getValue(CustomLogDetails.key("oldValue")) as String
            val newName = log.metadata.getValue(CustomLogDetails.key("newName")) as String
            val newValue = log.metadata.getValue(CustomLogDetails.key("newValue")) as String
            assertCellChangeLog(
                log = log,
                productToken = productToken,
                optionToken = optionToken,
                dryRun = dryRun,
                oldName = oldName,
                oldValue = oldValue,
                newName = newName,
                newValue = newValue,
                dropped = false,
            )
        }
    }

    private fun assertCellChangeLog(
        log: LogData,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        dryRun: Boolean,
        oldName: String,
        oldValue: String,
        newName: String,
        newValue: String,
        dropped: Boolean,
    ) {
        with(log.metadata) {
            assertThat(this).containsEntry(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
            assertThat(this).containsEntry(CustomLogDetails.key("dryRun"), dryRun)
            assertThat(this).containsEntry(CustomLogDetails.key("optionToken"), optionToken.id)
            assertThat(this).containsEntry(CustomLogDetails.key("oldName"), oldName)
            assertThat(this).containsEntry(CustomLogDetails.key("oldValue"), oldValue)
            assertThat(this).containsEntry(CustomLogDetails.key("newName"), newName)
            assertThat(this).containsEntry(CustomLogDetails.key("newValue"), newValue)
            assertThat(this).containsEntry(CustomLogDetails.key("dropped"), dropped)
            assertThat(this).containsEntry(CustomLogDetails.key("optionDeleted"), false)
        }
    }

    private fun assertOptionVariationState(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        expectedCells: List<Pair<String, String>>,
        expectLinked: Boolean?,
        expectDeleted: Boolean,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductQueries.findByToken(session, productToken)
                .optionsIncludingDeleted
                .single { it.token == optionToken }
            val variations = dbOption.getOrderedVariations()
            assertThat(dbOption.states.isDeleted).isEqualTo(expectDeleted)
            assertThat(variations.map { it.name to it.value }).containsExactlyInAnyOrderElementsOf(expectedCells)
            if (expectLinked != null && expectedCells.isNotEmpty()) {
                assertThat(variations).allMatch { (it.productVariationMapEntryValue != null) == expectLinked }
            }
        }
    }

    private fun optionTokenForCells(
        productToken: Token<PRODUCT>,
        cells: List<Pair<String, String>>,
    ): Token<PRODUCT_OPTION> {
        val expectedCells = cells.toSet()
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken)
                .getNonDeletedOptions()
                .single { option ->
                    option.getOrderedVariations().mapToSet { it.name to it.value } == expectedCells
                }
                .token
        }
    }

    private fun assertNoOptionEvent(optionToken: Token<PRODUCT_OPTION>) {
        assertThat(
            eventBus.listPublishedEvents<ProductOptionEvent>().asSequence()
                .filter { it.token == optionToken }
                .toList(),
        ).isEmpty()
    }

    private fun englishBrownMatrimonial(): List<ProductVariation> {
        return listOf(
            ProductVariation(name = "Color", value_ = "BROWN"),
            ProductVariation(name = "Size", value_ = "MATRIMONIAL - 260X260"),
        )
    }

    private fun englishGrayMatrimonial(): List<ProductVariation> {
        return listOf(
            ProductVariation(name = "Color", value_ = "GRAY"),
            ProductVariation(name = "Size", value_ = "MATRIMONIAL - 260X260"),
        )
    }

    private fun italianMarroneMatrimoniale(): List<Pair<String, String>> {
        return listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260")
    }

    private fun italianGrigioMatrimoniale(): List<Pair<String, String>> {
        return listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260")
    }

    private fun cellChangeKey(log: LogData): String {
        return listOf("oldName", "oldValue", "newName", "newValue")
            .joinToString("|") { log.metadata.getValue(CustomLogDetails.key(it)) as String }
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpClass() {
            Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        }
    }
}

package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.inventory_signals.metrics.RecomputeProductInventorySignalsMetric
import com.faire.catalogs.products.sync.jobs.RecomputeProductInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.DbEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.sql.SQLException

/**
 * Unit tests for [RecomputeProductInventorySignalsJobHandler]. Covers the happy path, skip-if-unchanged,
 * existing-row update, the early no-op when the product is not found, and that soft-deleted options
 * are excluded from the rollup. The signal queries are `object`s and are intercepted with `mockkObject`.
 */
@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class RecomputeProductInventorySignalsJobHandlerTest {

    private val transactor: Transactor = mockk()
    private val writeSession: WriteSession = mockk(relaxed = true)
    private val computationService: InventorySignalComputationService = mockk(relaxed = true)

    private val productToken = Token.generate<PRODUCT>()

    /**
     * Captures every entity passed to [WriteSession.save] / [WriteSession.update] so tests can assert which
     * rows are written without using `verify` (disallowed by the project's `DoNotImportMockKMockingFunctionality`
     * rule).
     */
    private val persistedEntities: MutableList<DbEntity> = mutableListOf()

    private lateinit var handler: RecomputeProductInventorySignalsJobHandler
    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUp() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestInfoAppender.reset()

        mockkObject(ProductQueries)
        mockkObject(ProductInventorySignalsQueries)
        mockkObject(ProductOptionInventorySignalsQueries)

        // Default: no existing product signals row. Individual tests may override.
        every { ProductInventorySignalsQueries.findByTokenOrNull(writeSession, productToken) } returns null

        // Default: no option signals rows. Individual tests may override.
        every { ProductOptionInventorySignalsQueries.findByTokens(writeSession, any()) } returns listOf()

        every { transactor.callPrimary<Unit>(any(), any()) } answers {
            secondArg<(WriteSession) -> Unit>().invoke(writeSession)
        }

        every { writeSession.save(any<DbEntity>()) } answers {
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }
        every { writeSession.update(any<DbEntity>()) } answers {
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }

        handler = RecomputeProductInventorySignalsJobHandler(
            transactor = transactor,
            computationService = computationService,
            transitionRecorder = mockk(relaxed = true),
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductQueries)
        unmockkObject(ProductInventorySignalsQueries)
        unmockkObject(ProductOptionInventorySignalsQueries)
        Logger.filterLogLevel = previousLogLevel
        TestInfoAppender.reset()
    }

    @Test
    fun `handle writes new product signal row when none exists`() {
        val product = mockProductWithOptions(
            writeSession,
            optionStatuses = listOf(ProductOptionInventoryStatus.IN_STOCK, ProductOptionInventoryStatus.LOW_STOCK),
            optionSellingFast = listOf(true, false),
        )
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns product
        every { computationService.recomputeInventoryStatusForProduct(any()) } returns ProductInventoryStatus.IN_STOCK
        every { computationService.recomputeSellingFastForProduct(any()) } returns true

        val result = handler.handle(RecomputeProductInventorySignalsJob(productToken))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(persistedEntities).hasSize(1)
        with(persistedEntities.single() as DbCatalogProductInventorySignals) {
            assertThat(token).isEqualTo(productToken)
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
            assertThat(isSellingFast).isTrue()
        }

        assertThatMetric(RecomputeProductInventorySignalsMetric)
            .withLabels(RecomputeProductInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue false)
            .hasCountOf(1)
        assertThat(TestInfoAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `handle updates existing row when rollup result differs`() {
        val existing = mockk<DbCatalogProductInventorySignals>(relaxed = true) {
            every { inventoryStatus } returns ProductInventoryStatus.IN_STOCK
            every { isSellingFast } returns false
        }
        every { ProductInventorySignalsQueries.findByTokenOrNull(writeSession, productToken) } returns existing

        val product = mockProductWithOptions(
            writeSession,
            optionStatuses = listOf(ProductOptionInventoryStatus.LOW_STOCK),
            optionSellingFast = listOf(false),
        )
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns product
        every { computationService.recomputeInventoryStatusForProduct(any()) } returns ProductInventoryStatus.LOW_STOCK
        every { computationService.recomputeSellingFastForProduct(any()) } returns false

        handler.handle(RecomputeProductInventorySignalsJob(productToken))

        assertThat(persistedEntities).hasSize(1)
        assertThat(persistedEntities.single()).isSameAs(existing)

        assertThatMetric(RecomputeProductInventorySignalsMetric)
            .withLabels(RecomputeProductInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue false)
            .hasCountOf(1)
    }

    @Test
    fun `handle skips write when rollup result equals existing row (skip-if-unchanged)`() {
        val existing = mockk<DbCatalogProductInventorySignals>(relaxed = true) {
            every { inventoryStatus } returns ProductInventoryStatus.IN_STOCK
            every { isSellingFast } returns true
        }
        every { ProductInventorySignalsQueries.findByTokenOrNull(writeSession, productToken) } returns existing

        val product = mockProductWithOptions(
            writeSession,
            optionStatuses = listOf(ProductOptionInventoryStatus.IN_STOCK),
            optionSellingFast = listOf(true),
        )
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns product
        every { computationService.recomputeInventoryStatusForProduct(any()) } returns ProductInventoryStatus.IN_STOCK
        every { computationService.recomputeSellingFastForProduct(any()) } returns true

        handler.handle(RecomputeProductInventorySignalsJob(productToken))

        assertThat(persistedEntities).isEmpty()

        assertThatMetric(RecomputeProductInventorySignalsMetric)
            .withLabels(RecomputeProductInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue true)
            .hasCountOf(1)
        assertThat(TestInfoAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `handle is no-op when product not found`() {
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns null

        val result = handler.handle(RecomputeProductInventorySignalsJob(productToken))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(persistedEntities).isEmpty()
    }

    @Test
    fun `handle excludes soft-deleted options from rollup`() {
        val capturedStatuses = mutableListOf<ProductOptionInventoryStatus>()
        every { computationService.recomputeInventoryStatusForProduct(any()) } answers {
            capturedStatuses += firstArg<List<ProductOptionInventoryStatus>>()
            ProductInventoryStatus.IN_STOCK
        }
        every { computationService.recomputeSellingFastForProduct(any()) } returns false

        val nonDeletedToken = Token.generate<PRODUCT_OPTION>()
        val nonDeletedSignal = DbCatalogProductOptionInventorySignals(
            productOptionToken = nonDeletedToken,
            inventoryStatus = ProductOptionInventoryStatus.IN_STOCK,
            isSellingFast = false,
        )
        val nonDeleted = mockk<DbCatalogProductOption>(relaxed = true) {
            every { token } returns nonDeletedToken
        }
        val deleted = mockk<DbCatalogProductOption>(relaxed = true)
        val product = mockk<DbCatalogProduct>(relaxed = true) {
            every { token } returns productToken
            every { getNonDeletedOptions() } returns listOf(nonDeleted)
            every { optionsIncludingDeleted } returns listOf(nonDeleted, deleted)
        }
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns product
        every { ProductOptionInventorySignalsQueries.findByTokens(writeSession, setOf(nonDeletedToken)) } returns
            listOf(nonDeletedSignal)

        handler.handle(RecomputeProductInventorySignalsJob(productToken))

        // Defends the filter: a regression that iterates optionsIncludingDeleted would include the
        // deleted option's token in the lookup and could pass OUT_OF_STOCK into capturedStatuses.
        assertThat(capturedStatuses).containsExactly(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `handle excludes non-deleted options without a persisted signal row from the rollup`() {
        val capturedStatuses = mutableListOf<ProductOptionInventoryStatus>()
        every { computationService.recomputeInventoryStatusForProduct(any()) } answers {
            capturedStatuses += firstArg<List<ProductOptionInventoryStatus>>()
            ProductInventoryStatus.IN_STOCK
        }
        every { computationService.recomputeSellingFastForProduct(any()) } returns false

        val withSignalToken = Token.generate<PRODUCT_OPTION>()
        val withoutSignalToken = Token.generate<PRODUCT_OPTION>()
        val withSignal = mockk<DbCatalogProductOption>(relaxed = true) {
            every { token } returns withSignalToken
        }
        val withoutSignal = mockk<DbCatalogProductOption>(relaxed = true) {
            every { token } returns withoutSignalToken
        }
        val product = mockk<DbCatalogProduct>(relaxed = true) {
            every { token } returns productToken
            every { getNonDeletedOptions() } returns listOf(withSignal, withoutSignal)
        }
        every { ProductQueries.findByTokenOrNull(writeSession, productToken) } returns product

        val signalRow = DbCatalogProductOptionInventorySignals(
            productOptionToken = withSignalToken,
            inventoryStatus = ProductOptionInventoryStatus.IN_STOCK,
            isSellingFast = false,
        )
        every {
            ProductOptionInventorySignalsQueries.findByTokens(
                writeSession,
                setOf(withSignalToken, withoutSignalToken),
            )
        } returns listOf(signalRow) // withoutSignalToken intentionally absent

        handler.handle(RecomputeProductInventorySignalsJob(productToken))

        // The option without a persisted signal row contributes nothing to the rollup; only IN_STOCK reaches
        // the computation service. The KDoc's "sibling-without-signal-row trade-off" paragraph is the
        // behavior this test pins.
        assertThat(capturedStatuses).containsExactly(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `handle returns JobRun retry on PK collision`() {
        val cv = ConstraintViolationException(
            "duplicate entry",
            SQLException(),
            "product_inventory_signals_pkey",
        )
        every { transactor.callPrimary<Unit>(any(), any()) } throws cv

        with(handler.handle(RecomputeProductInventorySignalsJob(productToken))) {
            assertThat(retry).isTrue()
            assertThat(cause).isSameAs(cv)
        }
    }

    @Test
    fun `handle rethrows constraint violations that are not the PK collision`() {
        val checkCv = ConstraintViolationException(
            "check failed",
            SQLException(),
            "chk_product_inventory_signals_inventory_status",
        )
        every { transactor.callPrimary<Unit>(any(), any()) } throws checkCv

        assertThatThrownBy {
            handler.handle(RecomputeProductInventorySignalsJob(productToken))
        }.isSameAs(checkCv)
    }

    /**
     * Builds a mocked product whose [DbCatalogProduct.getNonDeletedOptions] returns options with the given
     * status/sellingFast pairs, and registers it for [ProductQueries.findByTokenOrNull] lookup. Takes [session]
     * as the first parameter to satisfy `MustHaveTypedSessionWithDbEntity` (the helper returns a DbEntity) and
     * actually uses it to bind the lookup, so no `@Suppress` is required.
     */
    private fun mockProductWithOptions(
        session: WriteSession,
        optionStatuses: List<ProductOptionInventoryStatus>,
        optionSellingFast: List<Boolean>,
    ): DbCatalogProduct {
        val optionTokensAndSignals: List<Pair<Token<PRODUCT_OPTION>, DbCatalogProductOptionInventorySignals>> =
            optionStatuses.zip(optionSellingFast).map { (status, sellingFast) ->
                val optionToken = Token.generate<PRODUCT_OPTION>()
                val signal = DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionToken,
                    inventoryStatus = status,
                    isSellingFast = sellingFast,
                )
                optionToken to signal
            }
        val options: List<DbCatalogProductOption> = optionTokensAndSignals.map { (optionToken, _) ->
            mockk(relaxed = true) {
                every { token } returns optionToken
            }
        }
        every {
            ProductOptionInventorySignalsQueries.findByTokens(session, optionTokensAndSignals.mapToSet { it.first })
        } returns optionTokensAndSignals.map { it.second }
        val product = mockk<DbCatalogProduct>(relaxed = true) {
            every { token } returns productToken
            every { getNonDeletedOptions() } returns options
        }
        every { ProductQueries.findByTokenOrNull(session, productToken) } returns product
        return product
    }
}

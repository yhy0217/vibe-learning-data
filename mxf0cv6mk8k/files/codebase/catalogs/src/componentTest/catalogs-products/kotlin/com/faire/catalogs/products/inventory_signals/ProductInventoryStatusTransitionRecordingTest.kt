package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERTS_ENABLED_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_TARGET_STATUSES
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransitionTable
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionRecorder
import com.faire.catalogs.products.inventory_signals.service.ProductInventorySignalRecomputer
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ProductInventoryStatusTransitionRecordingTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductInventoryStatusTransitionRecordingTest {

    @MiskTestModule
    private val module = ProductInventoryStatusTransitionRecordingTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var computationService: InventorySignalComputationService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transitionRecorder: InventoryAlertTransitionRecorder

    @Inject
    private lateinit var catalogProductFetcher: CatalogProductFetcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .build(brand)
        productToken = product.token!!.toToken()
        optionToken = product.options[0].token!!.toToken()
    }

    @Test
    fun `in stock to out of stock records one transition`() {
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.OUT_OF_STOCK)

        recompute(recordAlertTransition = true)

        val transitions = loadTransitions()
        assertThat(transitions).hasSize(1)
        with(transitions.single()) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(productToken).isEqualTo(this@ProductInventoryStatusTransitionRecordingTest.productToken)
            assertThat(fromStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
            assertThat(toStatus).isEqualTo(ProductInventoryStatus.OUT_OF_STOCK)
            assertThat(notifiedAt).isNull()
            assertThat(reason).isNull()
        }
    }

    @Test
    fun `first computation records nothing`() {
        seedOptionStatus(ProductOptionInventoryStatus.OUT_OF_STOCK)

        recompute(recordAlertTransition = true)

        assertThat(loadTransitions()).isEmpty()
    }

    @Test
    fun `low stock is ignored with default targets`() {
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.LOW_STOCK)

        recompute(recordAlertTransition = true)

        assertThat(loadTransitions()).isEmpty()
    }

    @Test
    fun `low stock is recorded when targets include it`() {
        settingsMutator.writeSingleValue(
            INVENTORY_ALERT_TARGET_STATUSES,
            listOf(
                ProductInventoryStatus.LOW_STOCK.name,
                ProductInventoryStatus.OUT_OF_STOCK.name,
            ),
        )
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.LOW_STOCK)

        recompute(recordAlertTransition = true)

        assertThat(loadTransitions().map { it.toStatus }).containsExactly(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `toggle off records nothing`() {
        settingsMutator.writeSingleValue(INVENTORY_ALERTS_ENABLED_261006, false)
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.OUT_OF_STOCK)

        recompute(recordAlertTransition = true)

        assertThat(loadTransitions()).isEmpty()
    }

    @Test
    fun `interactive path records nothing`() {
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.OUT_OF_STOCK)

        recompute(recordAlertTransition = false)

        assertThat(loadTransitions()).isEmpty()
    }

    @Test
    fun `selling fast only change records nothing`() {
        seedStoredStatus(ProductInventoryStatus.IN_STOCK)
        seedOptionStatus(ProductOptionInventoryStatus.IN_STOCK, isSellingFast = true)

        recompute(recordAlertTransition = true)

        assertThat(loadTransitions()).isEmpty()
    }

    private fun seedStoredStatus(status: ProductInventoryStatus) {
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = status,
            )
        }
    }

    private fun seedOptionStatus(status: ProductOptionInventoryStatus, isSellingFast: Boolean = false) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionToken,
                    inventoryStatus = status,
                    isSellingFast = isSellingFast,
                ),
            )
        }
    }

    private fun recompute(recordAlertTransition: Boolean) {
        transactor.callPrimary { session ->
            ProductInventorySignalRecomputer.recomputeAndUpsert(
                session = session,
                dbProduct = catalogProductFetcher.findMutableByToken(session, productToken),
                computationService = computationService,
                transitionRecorder = transitionRecorder.takeIf { recordAlertTransition },
            )
        }
    }

    private fun loadTransitions(): List<TransitionRow> =
        transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
                addEq(transitions.productToken, productToken)
            }.list().map { it.toRow() }
        }

    private fun DbProductInventoryStatusTransition.toRow() = TransitionRow(
        brandToken = brandToken,
        productToken = productToken,
        fromStatus = fromStatus,
        toStatus = toStatus,
        notifiedAt = notifiedAt,
        reason = reason,
    )

    private data class TransitionRow(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val fromStatus: ProductInventoryStatus,
        val toStatus: ProductInventoryStatus,
        val notifiedAt: DateTime?,
        val reason: ProductInventoryStatusTransitionReason?,
    )
}

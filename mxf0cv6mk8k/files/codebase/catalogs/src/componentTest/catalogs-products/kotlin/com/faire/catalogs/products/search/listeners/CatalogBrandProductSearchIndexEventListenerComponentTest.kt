package com.faire.catalogs.products.search.listeners

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.dormant_status_sync.ProductDormantStatusUpsertJob
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.products.deleteProductOption
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.listeners.service.BrandProductSearchIndexUpdateScopeResolver
import com.faire.catalogs.products.search.listeners.service.CatalogBrandProductSearchIndexEventListener
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityJobHandler
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.products.createAdminDelistedProduct
import com.faire.products.updateAdminDelistedProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.gson.JsonPrimitive
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Component test for [CatalogBrandProductSearchIndexEventListener].
 *
 * Field-level mapping from a changed Hibernate property name to the resulting [UpdateScope] is covered directly,
 * with full branch coverage, by the unit test on [BrandProductSearchIndexUpdateScopeResolver]. The cases here each
 * keep exactly one wiring test per entity-type/event-type dispatch branch of the listener (proving the branch is
 * still called), plus the cross-component routing and orchestration behaviors that genuinely need real
 * collaborators.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogBrandProductSearchIndexEventListenerComponentTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var inventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var fulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory

    @Inject
    private lateinit var importedEntityJobHandler: ImportedEntityJobHandler

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var adminUserTester: AdminUserTester

    @BeforeEach
    fun setUp() {
        // This class covers the async Hibernate-listener path, so clear the synchronous sources (brand-portal writes
        // would otherwise refresh in-request and stand the listener down). Tests that need the sync route opt in.
        settingsMutator.writeSingleValue(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES, listOf())

        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester
        product = testScenario.product
        productToken = product.token!!.toToken<PRODUCT>()

        brandProductSearchIndexWork.reset()
    }

    @RunJobs
    @Test
    fun `update on name records a refresh`() {
        brandUserTester.updateProduct(
            product = product.copy(
                name = "Updated Product",
            ),
        )

        assertRefreshRecordedFor(productToken)
    }

    @RunJobs
    @Test
    fun `soft-deleting a product option records a refresh`() {
        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("color", "red")),
                ),
                ProductOption(
                    variations = listOf(ProductVariation("color", "blue")),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        brandProductSearchIndexWork.reset()

        brandUserTester.deleteProductOption(product.token!!, product.options[0].token!!)

        assertRefreshRecordedFor(productToken)
    }

    @Test
    fun `creating a fulfillment strategy records a refresh`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        brandProductSearchIndexWork.reset()

        transactor.callPrimary { session ->
            fulfillmentStrategyFactory.create(
                session = session,
                productOptionToken = optionToken,
                productToken = productToken,
                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            )
        }

        assertRefreshRecordedFor(productToken)
    }

    @Test
    fun `updating a fulfillment strategy records a refresh`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            fulfillmentStrategyFactory.create(
                session = session,
                productOptionToken = optionToken,
                productToken = productToken,
                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            )
        }

        brandProductSearchIndexWork.reset()

        transactor.callPrimary { session ->
            val dbFulfillmentStrategy = ProductOptionFulfillmentStrategyQueries
                .findByOptionTokens(session, listOf(optionToken)).singleOrNull()!!
            dbFulfillmentStrategy.updateFulfillmentStrategy(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            session.update(dbFulfillmentStrategy)
        }

        assertRefreshRecordedFor(productToken)
    }

    @RunJobs
    @Test
    fun `creating a delisted product records a refresh`() {
        val testProduct = productBuilderProvider.get().build(brand)
        val testProductToken = testProduct.token!!.toToken<PRODUCT>()
        brandProductSearchIndexWork.reset()

        serviceEventFixture.createAdminDelistedProduct(
            productToken = testProductToken,
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Mispriced resold product",
        )

        assertRefreshRecordedFor(testProductToken)
    }

    @RunJobs
    @Test
    fun `relisting a product records a refresh`() {
        val testProduct = productBuilderProvider.get().build(brand)
        val testProductToken = testProduct.token!!.toToken<PRODUCT>()

        // delisted product
        serviceEventFixture.createAdminDelistedProduct(
            productToken = testProductToken,
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Mispriced resold product",
        )
        brandProductSearchIndexWork.reset()

        // relist the product by setting relistedAt
        serviceEventFixture.updateAdminDelistedProduct(testProductToken, clock.currentDateTime()) { event ->
            event.copy(
                relistedAt = clock.currentDateTime(),
                relistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
                relistComment = "Appeal granted",
            )
        }

        // should trigger FULL scope to ensure ES document gets recreated
        assertRefreshRecordedFor(testProductToken)
    }

    @RunJobs
    @Test
    fun `inserting DbCatalogProductInventorySignals records a refresh`() {
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.IN_STOCK,
                isSellingFast = true,
            )
        }

        assertRefreshRecordedFor(productToken)
    }

    @RunJobs
    @Test
    fun `deleting DbCatalogProductInventorySignals records a refresh`() {
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.IN_STOCK,
                isSellingFast = true,
            )
        }
        brandProductSearchIndexWork.reset()

        transactor.callPrimary { session ->
            val signal = ProductInventorySignalsQueries.findByToken(session, productToken)
            session.delete(signal)
        }

        assertRefreshRecordedFor(productToken)
    }

    @RunJobs
    @Test
    fun `updating DbCatalogProductInventorySignals inventoryStatus records a refresh`() {
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.IN_STOCK,
                isSellingFast = false,
            )
        }
        brandProductSearchIndexWork.reset()

        transactor.callPrimary { session ->
            val signal = ProductInventorySignalsQueries.findByToken(session, productToken)
            signal.updateInventorySignals(
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = false,
            )
        }

        assertRefreshRecordedFor(productToken)
    }

    @RunJobs
    @Test
    fun `records a second refresh when the inline inventory-signal orchestrator fires`() {
        val optionWithInventoryUpdate = product.options.single()
            .toBrandProductOptionUpdate(
                updateMask = FieldMaskBuilder.build(BrandProductOptionUpdate::availableUnits),
            )
            .copy(availableUnits = 42L)

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder.build(BrandProductUpdate::name, BrandProductUpdate::options),
                name = "Updated Product For Twin Test",
                options = listOf(optionWithInventoryUpdate),
            ),
        )

        assertThat(brandProductSearchIndexWork.refreshesFor(productToken)).hasSize(2)
    }

    /**
     * A blank per-option `updateMask` still applies `availableUnits` in `updateExistingOptions`
     * (because `FieldMaskTree` treats an empty mask as "all fields"), so the post-commit orchestrator
     * fires on the inventory change and writes the signal rows in its own transaction, which records its own
     * refresh alongside the listener's refresh for the option write.
     */
    @RunJobs
    @Test
    fun `records the orchestrator refresh when option mask is blank but inventory field changes`() {
        val optionWithBlankMask = product.options.single()
            .toBrandProductOptionUpdate(updateMask = FieldMaskBuilder.build<BrandProductOptionUpdate>())
            .copy(availableUnits = 42L)

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder.build(BrandProductUpdate::options),
                options = listOf(optionWithBlankMask),
            ),
        )

        assertThat(brandProductSearchIndexWork.refreshesFor(productToken)).hasSize(2)
    }

    @RunJobs
    @Test
    fun `inserting a dormant status records a refresh`() {
        syncDormantStatus(isDormantEligible = true, computedAt = DateTime(clock.currentTimeMillis()))

        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    @RunJobs
    @Test
    fun `inserting a non-eligible dormant status publishes nothing because the document already defaults to false`() {
        syncDormantStatus(isDormantEligible = false, computedAt = DateTime(clock.currentTimeMillis()))

        assertThat(brandProductSearchIndexWork.refreshedProducts()).isEmpty()
    }

    @RunJobs
    @Test
    fun `deleting a non-eligible dormant status publishes nothing`() {
        syncDormantStatus(isDormantEligible = false, computedAt = DateTime(clock.currentTimeMillis()))

        deleteDormantStatus()

        assertThat(brandProductSearchIndexWork.refreshedProducts()).isEmpty()
    }

    @RunJobs
    @Test
    fun `re-syncing an unchanged dormant eligibility with a newer computedAt publishes nothing`() {
        val firstComputedAt = DateTime(clock.currentTimeMillis())
        syncDormantStatus(isDormantEligible = true, computedAt = firstComputedAt)
        brandProductSearchIndexWork.reset()

        syncDormantStatus(isDormantEligible = true, computedAt = firstComputedAt.plusDays(1))

        assertThat(dormantStatusComputedAt()).isEqualTo(firstComputedAt.plusDays(1))
        assertThat(brandProductSearchIndexWork.refreshedProducts()).isEmpty()
    }

    @RunJobs
    @Test
    fun `flipping dormant eligibility records a refresh`() {
        val firstComputedAt = DateTime(clock.currentTimeMillis())
        syncDormantStatus(isDormantEligible = false, computedAt = firstComputedAt)
        brandProductSearchIndexWork.reset()

        syncDormantStatus(isDormantEligible = true, computedAt = firstComputedAt.plusDays(1))

        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    @RunJobs
    @Test
    fun `deleting a dormant status records a refresh`() {
        syncDormantStatus(isDormantEligible = true, computedAt = DateTime(clock.currentTimeMillis()))
        brandProductSearchIndexWork.reset()

        deleteDormantStatus()

        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    private fun deleteDormantStatus() {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.delete(ProductDormantStatusQueries.findByToken(session, productToken))
            }
        }
    }

    private fun syncDormantStatus(isDormantEligible: Boolean, computedAt: DateTime) {
        clock.setNow(maxOf(clock.currentDateTime(), computedAt))
        importedEntityJobHandler.handle(
            ProductDormantStatusUpsertJob(
                records = listOf(
                    mapOf(
                        "product_token" to JsonPrimitive(productToken.id),
                        "is_dormant_eligible" to JsonPrimitive(isDormantEligible),
                        "computed_at" to JsonPrimitive(computedAt.toString()),
                    ),
                ),
            ),
        )
    }

    private fun dormantStatusComputedAt(): DateTime = transactor.callPrimaryReadOnly { session ->
        ProductDormantStatusQueries.findByToken(session, productToken).computedAt
    }

    private fun assertRefreshRecordedFor(productToken: Token<PRODUCT>) {
        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }
}

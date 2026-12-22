package com.faire.catalogs.products.fulfillment

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.jobs.ResetFbfOffboardedBrandOptionsJob
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val WAREHOUSE_ON_HAND_UNITS = 12L
private const val BRAND_ON_HAND_UNITS = 7L

private object ResetFbfOffboardedBrandOptionsJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ResetFbfOffboardedBrandOptionsJobHandlerTest {
    @MiskTestModule
    private val module = ResetFbfOffboardedBrandOptionsJobHandlerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var onHandProductInventoryService: OnHandProductInventoryService

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        jobPublisher.runJobs(shouldRunJobs = false)
    }

    @Test
    fun `job resets faire fulfilled options of the brand to fulfilled by brand with zero on-hand`() {
        val brand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val faireFulfilledOptionToken = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val brandFulfilledOptionToken = product.options[1].token!!.toToken<PRODUCT_OPTION>()
        val otherBrandOptionToken = productBuilderProvider.get().build(otherBrand)
            .options.single().token!!.toToken<PRODUCT_OPTION>()
        setUpOption(faireFulfilledOptionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)
        setUpOption(brandFulfilledOptionToken, FULFILLED_BY_BRAND, BRAND_ON_HAND_UNITS)
        setUpOption(otherBrandOptionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        assertOption(faireFulfilledOptionToken, FULFILLED_BY_BRAND, Quantity.Zero)
        assertOption(brandFulfilledOptionToken, FULFILLED_BY_BRAND, Quantity(BRAND_ON_HAND_UNITS))
        assertOption(otherBrandOptionToken, FULFILLED_BY_FAIRE, Quantity(WAREHOUSE_ON_HAND_UNITS))
    }

    @Test
    fun `job resets every option when the brand has more than one page`() {
        val brand = serviceEventFixture.createBrand()
        val sizes = (1..ResetFbfOffboardedBrandOptionsJobHandler.RESET_PAGE_SIZE + 1).map { "Size $it" }
        val optionTokens = productBuilderProvider.get()
            .addVariations("size", *sizes.toTypedArray())
            .build(brand)
            .options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        for (optionToken in optionTokens) {
            setUpOption(optionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)
        }

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        for (optionToken in optionTokens) {
            assertOption(optionToken, FULFILLED_BY_BRAND, Quantity.Zero)
        }
    }

    @Test
    fun `job leaves options untouched when the brand is back on fbf`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val optionToken = productBuilderProvider.get().build(brand)
            .options.single().token!!.toToken<PRODUCT_OPTION>()
        setUpOption(optionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        assertOption(optionToken, FULFILLED_BY_FAIRE, Quantity(WAREHOUSE_ON_HAND_UNITS))
    }

    @Test
    fun `job leaves options untouched when the brand is back to pre-enrolled`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.PRE_ENROLLED,
        )
        val optionToken = productBuilderProvider.get().build(brand)
            .options.single().token!!.toToken<PRODUCT_OPTION>()
        setUpOption(optionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        assertOption(optionToken, FULFILLED_BY_FAIRE, Quantity(WAREHOUSE_ON_HAND_UNITS))
    }

    @Test
    fun `job keeps multi-location options on that strategy and zeroes only the faire location`() {
        val brand = serviceEventFixture.createBrand()
        val faireLocationToken = createFaireLocation(brand.token)
        val optionToken = productBuilderProvider.get().build(brand)
            .options.single().token!!.toToken<PRODUCT_OPTION>()
        setUpMultiLocationOption(optionToken, faireLocationToken)

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        assertMultiLocationOption(optionToken, brand.token, faireLocationToken)
    }

    @Test
    fun `job resets every multi-location option when the brand has more than one page`() {
        val brand = serviceEventFixture.createBrand()
        val faireLocationToken = createFaireLocation(brand.token)
        val sizes = (1..ResetFbfOffboardedBrandOptionsJobHandler.RESET_PAGE_SIZE + 1).map { "Size $it" }
        val optionTokens = productBuilderProvider.get()
            .addVariations("size", *sizes.toTypedArray())
            .build(brand)
            .options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        for (optionToken in optionTokens) {
            setUpMultiLocationOption(optionToken, faireLocationToken)
        }

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        for (optionToken in optionTokens) {
            assertMultiLocationOption(optionToken, brand.token, faireLocationToken)
        }
    }

    @Test
    fun `job resets single-location faire fulfilled options of a brand with a faire location`() {
        val brand = serviceEventFixture.createBrand()
        createFaireLocation(brand.token)
        val optionToken = productBuilderProvider.get().build(brand)
            .options.single().token!!.toToken<PRODUCT_OPTION>()
        setUpOption(optionToken, FULFILLED_BY_FAIRE, WAREHOUSE_ON_HAND_UNITS)

        runJob(ResetFbfOffboardedBrandOptionsJob(brandToken = brand.token))

        assertOption(optionToken, FULFILLED_BY_BRAND, Quantity.Zero)
    }

    private fun runJob(job: ResetFbfOffboardedBrandOptionsJob) {
        jobPublisher.publish(job)
        jobPublisher.processJobsOfType(ResetFbfOffboardedBrandOptionsJob::class.java)
    }

    private fun setUpOption(
        optionToken: Token<PRODUCT_OPTION>,
        strategy: ProductOptionFulfillmentStrategy,
        onHandUnits: Long,
    ) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            val dbExistingStrategy = ProductOptionFulfillmentStrategyQueries
                .findByOptionTokens(session, listOf(optionToken)).singleOrNull()
            if (dbExistingStrategy != null) {
                dbExistingStrategy.updateFulfillmentStrategy(strategy)
                session.update(dbExistingStrategy)
            } else {
                fulfillmentStrategyFactory.create(
                    session = session,
                    productOptionToken = optionToken,
                    productToken = dbOption.productToken,
                    fulfillmentStrategy = strategy,
                )
            }
            onHandProductInventoryService.resetOnHandUnitsInSession(
                session = session,
                brandToken = dbOption.brandToken,
                productToken = dbOption.productToken,
                productOptionToken = optionToken,
                onHandQuantity = Quantity(onHandUnits),
                changeSource = ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            )
        }
    }

    private fun assertOption(
        optionToken: Token<PRODUCT_OPTION>,
        expectedStrategy: ProductOptionFulfillmentStrategy,
        expectedOnHand: InventoryQuantity,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val strategy = ProductOptionFulfillmentStrategyQueries
                .findByOptionTokens(session, listOf(optionToken)).singleOrNull()
            assertThat(strategy?.fulfillmentStrategy).isEqualTo(expectedStrategy)
            val quantities = inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken))
            assertThat(quantities.getValue(optionToken).onHand).isEqualTo(expectedOnHand)
        }
    }

    private fun createFaireLocation(brandToken: Token<BRAND>): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }
    }

    private fun setUpMultiLocationOption(
        optionToken: Token<PRODUCT_OPTION>,
        faireLocationToken: Token<INVENTORY_LOCATION>,
    ) {
        setUpOption(optionToken, FULFILLED_BY_FAIRE_MULTI_LOCATION, BRAND_ON_HAND_UNITS)
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            onHandProductInventoryService.resetOnHandUnitsInSession(
                session = session,
                brandToken = dbOption.brandToken,
                productToken = dbOption.productToken,
                productOptionToken = optionToken,
                onHandQuantity = Quantity(WAREHOUSE_ON_HAND_UNITS),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
                inventoryLocationToken = faireLocationToken,
            )
        }
    }

    private fun assertMultiLocationOption(
        optionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        faireLocationToken: Token<INVENTORY_LOCATION>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val strategy = ProductOptionFulfillmentStrategyQueries
                .findByOptionTokens(session, listOf(optionToken)).singleOrNull()
            assertThat(strategy?.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
            val brandLocationToken = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.BRAND,
            )!!.token
            assertThat(onHandAt(session, optionToken, faireLocationToken)).isEqualTo(Quantity.Zero)
            assertThat(onHandAt(session, optionToken, brandLocationToken)).isEqualTo(Quantity(BRAND_ON_HAND_UNITS))
        }
    }

    private fun onHandAt(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): InventoryQuantity {
        return ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
            session = session,
            productOptionTokens = listOf(optionToken),
            inventoryLocationToken = inventoryLocationToken,
        ).single().replicatedOnHandUnits
    }
}

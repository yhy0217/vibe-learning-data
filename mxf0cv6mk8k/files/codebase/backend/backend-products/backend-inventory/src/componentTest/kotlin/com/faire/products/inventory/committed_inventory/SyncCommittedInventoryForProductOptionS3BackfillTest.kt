package com.faire.products.inventory.committed_inventory

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import app.cash.backfila.embedded.Backfila
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.commitInventory
import com.faire.catalogs.products.inventory.commitLocationInventory
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnv
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.OrderItemDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationCommittedInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import com.google.inject.util.Modules
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

private const val CSV_FILE_NAME = "sync_committed_inventory_product_option_tokens.csv"

/**
 * System under test: [SyncCommittedInventoryForProductOptionS3Backfill].
 *
 * Product options are seeded with committed units but no unfulfilled order items, so the expected
 * committed units are 0 and each synced option produces a single negative adjustment. The
 * order-item arithmetic itself lives in [CommittedInventorySyncer] and is covered by
 * [SyncCommittedInventoryForBrandBackfillTest]; these tests cover what is specific to the S3
 * variant -- which product options the CSV records resolve to, and how the parameters are applied.
 */
@TagProductArea(ProductArea.INVENTORY)
internal class SyncCommittedInventoryForProductOptionS3BackfillTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBackendProductOptionInventoryUnit::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationCommittedInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(FakeFaireBackfilaModule)
        .addModules(S3DatasourceBackfillModule.create<SyncCommittedInventoryForProductOptionS3Backfill>())
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                }
            },
        )
        .withClassUnderTest(SyncCommittedInventoryForProductOptionS3Backfill::class, S3Client::class)
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    @Inject
    private lateinit var orderItemDbSeeder: OrderItemDbSeeder

    @Test
    fun `only syncs the product options listed in the S3 file`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val listed = seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 4L)
        seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 7L)

        uploadToS3(listed.id)

        val jobs = runBackfill()

        assertThat(jobs).hasSize(1)
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(listed to -4L))
    }

    @Test
    fun `syncs product options belonging to different brands`() {
        val firstBrandToken = brandDbSeeder.seed()
        val firstOption = seedOptionWithStaleCommittedUnits(
            brandToken = firstBrandToken,
            productToken = seedProduct(firstBrandToken),
            committedUnits = 4L,
        )
        val secondBrandToken = brandDbSeeder.seed()
        val secondOption = seedOptionWithStaleCommittedUnits(
            brandToken = secondBrandToken,
            productToken = seedProduct(secondBrandToken),
            committedUnits = 7L,
        )

        uploadToS3("${firstOption.id}\n${secondOption.id}")

        val jobs = runBackfill()

        assertThat(jobs).hasSize(2)
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(firstOption to -4L, secondOption to -7L))
    }

    @Test
    fun `syncs committed inventory per location for brands with a FAIRE-managed inventory location`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val optionToken = seedProductOption(brandToken, productToken)
        val brandLocationToken = brandLocationToken(brandToken)
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedOrderItem(brandToken, productToken, optionToken, quantity = 3L, inventoryLocationToken = faireLocationToken)
        seedOrderItem(brandToken, productToken, optionToken, quantity = 4L, inventoryLocationToken = brandLocationToken)
        seedOrderItem(brandToken, productToken, optionToken, quantity = 2L, inventoryLocationToken = null)
        commitLocationInventory(brandToken, productToken, optionToken, brandLocationToken, committedUnits = 3L)
        commitLocationInventory(brandToken, productToken, optionToken, faireLocationToken, committedUnits = 0L)

        uploadToS3(optionToken.id)

        val jobs = runBackfill()

        assertThat(jobs.committedAdjustmentsByLocation()).isEqualTo(
            mapOf(
                (optionToken to brandLocationToken) to 3L,
                (optionToken to faireLocationToken) to 3L,
            ),
        )
        assertThat(jobs.map { it.changeSource?.createdWith }).containsOnly(Product.CreatedWith.ORDER_MANAGEMENT)
        assertThat(jobs.map { it.idempotenceToken }).doesNotHaveDuplicates()
    }

    @Test
    fun `adjusts committed inventory at the FAIRE-managed location to 0`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val optionToken = seedProductOption(brandToken, productToken)
        val brandLocationToken = brandLocationToken(brandToken)
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        commitLocationInventory(brandToken, productToken, optionToken, brandLocationToken, committedUnits = 0L)
        commitLocationInventory(brandToken, productToken, optionToken, faireLocationToken, committedUnits = 6L)

        uploadToS3(optionToken.id)

        val jobs = runBackfill()

        assertThat(jobs.committedAdjustmentsByLocation()).isEqualTo(mapOf((optionToken to faireLocationToken) to -6L))
    }

    @Test
    fun `skips locations with no committed inventory row for the option`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val optionToken = seedProductOption(brandToken, productToken)
        val brandLocationToken = brandLocationToken(brandToken)
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedOrderItem(brandToken, productToken, optionToken, quantity = 3L, inventoryLocationToken = faireLocationToken)
        commitLocationInventory(brandToken, productToken, optionToken, brandLocationToken, committedUnits = 0L)

        uploadToS3(optionToken.id)

        val jobs = runBackfill()

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `publishes a separate job for each product option of the same product`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val first = seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 4L)
        val second = seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 7L)

        uploadToS3("${first.id}\n${second.id}")

        val jobs = runBackfill()

        assertThat(jobs).hasSize(2)
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(first to -4L, second to -7L))
    }

    @Test
    fun `scopes the idempotence token to a single product option`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val first = seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 4L)
        val second = seedOptionWithStaleCommittedUnits(brandToken, productToken, committedUnits = 7L)

        uploadToS3("${first.id}\n${second.id}")

        val jobs = runBackfill()

        assertThat(jobs.single { it.adjustments.single().productOptionToken == first }.idempotenceToken)
            .contains(first.id)
            .doesNotContain(second.id)
    }

    @Test
    fun `adjusts against the committed units catalogs holds rather than the local replica`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken)
        val optionToken = seedOptionWithStaleCommittedUnits(
            brandToken = brandToken,
            productToken = productToken,
            committedUnits = 4L,
        )
        divergeReplicatedCommittedUnits(brandToken, productToken, optionToken, replicatedCommittedUnits = 9L)

        uploadToS3(optionToken.id)

        val jobs = runBackfill()

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(optionToken to -4L))
    }

    @Test
    fun `adjusts on hand inventory by the same amount as committed when updateOnHandInventory is true`() {
        val brandToken = brandDbSeeder.seed()
        val optionToken = seedOptionWithStaleCommittedUnits(
            brandToken = brandToken,
            productToken = seedProduct(brandToken),
            committedUnits = 4L,
        )

        uploadToS3(optionToken.id)

        val jobs = runBackfill(updateOnHandInventory = true)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(optionToken to -4L))
        assertThat(jobs.onHandAdjustments()).isEqualTo(mapOf(optionToken to -4L))
    }

    @Test
    fun `does not adjust inventory for dry run`() {
        val brandToken = brandDbSeeder.seed()
        val optionToken = seedOptionWithStaleCommittedUnits(
            brandToken = brandToken,
            productToken = seedProduct(brandToken),
            committedUnits = 4L,
        )

        uploadToS3(optionToken.id)

        val jobs = runBackfill(dryRun = true)

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `skips blank and invalid records and syncs a duplicated product option once`() {
        val brandToken = brandDbSeeder.seed()
        val optionToken = seedOptionWithStaleCommittedUnits(
            brandToken = brandToken,
            productToken = seedProduct(brandToken),
            committedUnits = 4L,
        )

        uploadToS3(
            """
            ${optionToken.id}

            not-a-product-option-token
            ${optionToken.id}
            """.trimIndent(),
        )

        val jobs = runBackfill()

        assertThat(jobs).hasSize(1)
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(optionToken to -4L))
    }

    @Test
    fun `skips product option tokens that are not in the database`() {
        uploadToS3(Token.generate<PRODUCT_OPTION>().id)

        val jobs = runBackfill()

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `fails when the CSV file name is blank`() {
        uploadToS3("")

        assertThatThrownBy { runBackfill(csvFileName = " ") }
            .isIllegalArgumentException("productOptionTokensCsvFileName must not be blank")
    }

    private fun runBackfill(
        csvFileName: String = CSV_FILE_NAME,
        updateOnHandInventory: Boolean = false,
        dryRun: Boolean = false,
    ): List<AdjustProductInventoryJob> {
        backfila.runBackfill<
            SyncCommittedInventoryForProductOptionS3Backfill,
            SyncCommittedInventoryForProductOptionS3Backfill.Parameters,
            >(
            params = SyncCommittedInventoryForProductOptionS3Backfill.Parameters(
                productOptionTokensCsvFileName = csvFileName,
                updateOnHandInventory = updateOnHandInventory,
            ),
            dryRun = dryRun,
        )
        return jobPublisher.takePublishedJobs()
    }

    private fun uploadToS3(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun seedProduct(brandToken: Token<BRAND>): Token<PRODUCT> =
        serviceEventFixture.createProduct(brandToken = brandToken).token

    private fun seedProductOption(brandToken: Token<BRAND>, productToken: Token<PRODUCT>): Token<PRODUCT_OPTION> =
        serviceEventFixture.createProductOption(brandToken = brandToken, productToken = productToken).token

    private fun brandLocationToken(brandToken: Token<BRAND>): Token<INVENTORY_LOCATION> =
        serviceEventFixture.getInventoryLocations(brandToken)
            .single { it.managedBy == InventoryLocationManagedBy.BRAND }
            .token

    private fun seedOrderItem(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerDbSeeder.seed().retailerToken(),
            brandToken,
            BrandOrderSeed(state = BrandOrder.State.NEW, inventoryLocationToken = inventoryLocationToken),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            state = OrderItem.State.WAITING_ON_ORDER,
            type = OrderItem.Type.PRODUCT,
        )
    }

    private fun commitLocationInventory(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        committedUnits: Long,
    ) {
        serviceEventFixture.commitLocationInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            quantity = InventoryQuantity.Quantity(committedUnits),
        )
    }

    /**
     * Commits inventory for a product option that has no unfulfilled order items, which is the
     * state the backfill exists to repair.
     */
    private fun seedOptionWithStaleCommittedUnits(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        committedUnits: Long,
    ): Token<PRODUCT_OPTION> {
        val productOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
        ).token

        serviceEventFixture.commitInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            quantity = InventoryQuantity.Quantity(committedUnits),
        )

        return productOptionToken
    }

    /**
     * Moves the local replica away from the value catalogs holds, standing in for a replica that has
     * not caught up with a committed-inventory change yet.
     */
    private fun divergeReplicatedCommittedUnits(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        replicatedCommittedUnits: Long,
    ) {
        eventBus.simulatePublish(
            LocationCommittedInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = Token.generate(),
                version = 0,
                committedQuantity = InventoryQuantity.Quantity(replicatedCommittedUnits),
            ),
        )
    }

    private fun List<AdjustProductInventoryJob>.committedAdjustments(): Map<Token<PRODUCT_OPTION>, Long> =
        flatMap { it.adjustments }.associate { it.productOptionToken to it.committedAdjustment!!.quantity }

    private fun List<AdjustProductInventoryJob>.committedAdjustmentsByLocation():
        Map<Pair<Token<PRODUCT_OPTION>, Token<INVENTORY_LOCATION>?>, Long> =
        flatMap { it.adjustments }.associate {
            (it.productOptionToken to it.inventoryLocationToken) to it.committedAdjustment!!.quantity
        }

    private fun List<AdjustProductInventoryJob>.onHandAdjustments(): Map<Token<PRODUCT_OPTION>, Long> =
        flatMap { it.adjustments }.associate { it.productOptionToken to it.onHandAdjustment!!.quantity }
}

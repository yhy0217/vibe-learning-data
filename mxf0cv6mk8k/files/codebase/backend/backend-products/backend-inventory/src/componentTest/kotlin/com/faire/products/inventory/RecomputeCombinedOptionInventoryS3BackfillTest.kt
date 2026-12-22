package com.faire.products.inventory

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import app.cash.backfila.embedded.Backfila
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnv
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationCommittedInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.product.inventory.ProductOptionInventoryUnitQueries
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

private const val CSV_FILE_NAME = "recompute_combined_option_inventory_product_option_tokens.csv"

@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeCombinedOptionInventoryS3BackfillTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendProductOptionInventoryUnit::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationCommittedInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(FakeFaireBackfilaModule)
        .addModules(S3DatasourceBackfillModule.create<RecomputeCombinedOptionInventoryS3Backfill>())
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .withClassUnderTest(RecomputeCombinedOptionInventoryS3Backfill::class, S3Client::class)
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var unsafeTransactor: UnsafeTransactor

    @Test
    fun `re-sums the listed product options from their location replicas`() {
        val listed = seedOptionWithTwoLocations()
        val unlisted = seedOptionWithTwoLocations()
        driftCombinedRow(listed)
        driftCombinedRow(unlisted)

        uploadToS3(listed.id)
        runBackfill()

        assertCombinedRow(listed, onHandUnits = 30, committedUnits = 4)
        assertCombinedRow(unlisted, onHandUnits = 31, committedUnits = 5)
    }

    @Test
    fun `skips blank, invalid and unknown records`() {
        val optionToken = seedOptionWithTwoLocations()
        driftCombinedRow(optionToken)

        uploadToS3(
            """
            ${optionToken.id}

            not-a-product-option-token
            ${Token.generate<PRODUCT_OPTION>().id}
            ${optionToken.id}
            """.trimIndent(),
        )
        runBackfill()

        assertCombinedRow(optionToken, onHandUnits = 30, committedUnits = 4)
    }

    @Test
    fun `does not recompute for dry run`() {
        val optionToken = seedOptionWithTwoLocations()
        driftCombinedRow(optionToken)

        uploadToS3(optionToken.id)
        runBackfill(dryRun = true)

        assertCombinedRow(optionToken, onHandUnits = 31, committedUnits = 5)
    }

    @Test
    fun `fails when the CSV file name is blank`() {
        uploadToS3("")

        assertThatThrownBy { runBackfill(csvFileName = " ") }
            .isIllegalArgumentException("productOptionTokensCsvFileName must not be blank")
    }

    private fun runBackfill(csvFileName: String = CSV_FILE_NAME, dryRun: Boolean = false) {
        backfila.runBackfill<
            RecomputeCombinedOptionInventoryS3Backfill,
            RecomputeCombinedOptionInventoryS3Backfill.Parameters,
            >(
            params = RecomputeCombinedOptionInventoryS3Backfill.Parameters(
                productOptionTokensCsvFileName = csvFileName,
            ),
            dryRun = dryRun,
        )
    }

    private fun uploadToS3(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun seedOptionWithTwoLocations(): Token<PRODUCT_OPTION> {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedLocation(optionToken, onHandUnits = 10, committedUnits = 1)
        seedLocation(optionToken, onHandUnits = 20, committedUnits = 3)
        return optionToken
    }

    private fun seedLocation(optionToken: Token<PRODUCT_OPTION>, onHandUnits: Long, committedUnits: Long) {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val locationToken = Token.generate<INVENTORY_LOCATION>()
        eventBus.simulatePublish(
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Quantity(onHandUnits),
            ),
        )
        eventBus.simulatePublish(
            LocationCommittedInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                version = 0,
                committedQuantity = InventoryQuantity.Quantity(committedUnits),
            ),
        )
    }

    private fun driftCombinedRow(optionToken: Token<PRODUCT_OPTION>) {
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            session.unsafeExecuteNativeUpdate(
                """
                UPDATE `product_option_inventory_units`
                SET `replicated_in_stock_units` = 31, `reserved_units` = 5
                WHERE `product_option_token` = '$optionToken'
                """.trimIndent(),
            )
        }
    }

    private fun assertCombinedRow(optionToken: Token<PRODUCT_OPTION>, onHandUnits: Long, committedUnits: Long) {
        transactor.callReplicaReadOnly { session ->
            with(ProductOptionInventoryUnitQueries.findByToken(session, optionToken)) {
                assertThat(replicatedOnHandUnits).isQuantity(onHandUnits)
                assertThat(replicatedCommittedUnits).isQuantity(committedUnits)
            }
        }
    }
}

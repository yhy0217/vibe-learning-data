package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnvModule
import com.faire.core.inject.typeLiteral
import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.SecretString
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import com.faire.shipping.ShippingAppConfig
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentSyncSettingsDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettings
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.shipbob.FakeShippingCoreShipbobModule
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentAuthenticationService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.portkey.FakePortkeyModule
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobInventoryLevelItem
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val DEFAULT_NORMAL_VENDOR_INVENTORY_ID = 12345
private const val DEFAULT_NORMAL_SKU = "po_option_1"
private const val BRAND_ACCESS_TOKEN = "test-shipbob-token"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryJobHandlerPrepackSyncTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<ShippingAppConfig>(SHIPPING_APP_NAME, TESTING)
            install(ConfigModule.create(SHIPPING_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = SHIPPING_APP_NAME,
                    webConfig = config.web,
                    installJobPublisher = true,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(
                TestMySqlModule(
                    SHIPPING_APP_NAME,
                    migrationResourcePath = "db/migration/com/faire/backend",
                ),
            )
            install(InitializingServiceModule<TestMigratorService>())
            install(FakeEnvModule)
            install(FakeShippingCoreShipbobModule)
            install(FakePortkeyModule)
            install(EntitiesModule(DbFulfillmentSyncSettings::class, DbFulfillmentProductVendorMatches::class))
            bind<Transactor>().annotatedWith<CrdbDefaultCustom>().to<Transactor>()
            bind(typeLiteral<MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>>())
                .toInstance(mutableSetOf())
            bind<SecretConfigVars>().to<FakeSecretConfigVars>()
            bind<FulfillmentAuthenticationService>().toInstance(
                mockk {
                    every { getAccessToken(any(), FulfillmentVendor.SHIPBOB) } returns
                        SecretString(BRAND_ACCESS_TOKEN)
                },
            )
            bind<FulfillmentVendorClient>().to<ShipbobFulfillmentVendorClient>()
        }
    }

    @Inject
    private lateinit var handler: FulfillmentSyncInventoryJobHandler

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fulfillmentSyncSettingsDbSeeder: FulfillmentSyncSettingsDbSeeder

    @Inject
    private lateinit var fulfillmentProductVendorMatchDbSeeder: FulfillmentProductVendorMatchDbSeeder

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `handler sets hasPrepackSyncConfig false when brand has no prepack config`() {
        shipbobServiceApi.addInventoryLevel(normalInventoryLevel())

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        val pageJob = jobPublisher.publishedJobs<FulfillmentSyncInventoryPageJob>().single()
        assertThat(pageJob.hasPrepackSyncConfig).isFalse()
        assertThat(jobPublisher.publishedJobs<FulfillmentSyncPrepackInventoryJob>()).isEmpty()
    }

    @Test
    fun `handler sets hasPrepackSyncConfig false when prepack config row exists with enabled false`() {
        fulfillmentSyncSettingsDbSeeder.seed(brandToken = brandToken, enabled = false)
        shipbobServiceApi.addInventoryLevel(normalInventoryLevel())

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        val pageJob = jobPublisher.publishedJobs<FulfillmentSyncInventoryPageJob>().single()
        assertThat(pageJob.hasPrepackSyncConfig).isFalse()
        assertThat(jobPublisher.publishedJobs<FulfillmentSyncPrepackInventoryJob>()).isEmpty()
    }

    @Test
    fun `handler includes pack SKUs in page jobs and does not publish prepack jobs directly`() {
        fulfillmentSyncSettingsDbSeeder.seed(brandToken = brandToken, enabled = true)
        val streamProductToken = Token.generate<PRODUCT>()
        val packMatchToken = fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = "10001",
            productToken = streamProductToken,
            vendorProductId = "pack-prod-1",
            prepackRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L)),
        )

        shipbobServiceApi.addInventoryLevel(
            inventoryLevel(
                inventoryId = 10001,
                sku = "pack-${packMatchToken.id}",
                onHandQuantity = 4,
            ),
        )
        shipbobServiceApi.addInventoryLevel(
            inventoryLevel(
                inventoryId = 10002,
                sku = "pack-of-6",
                onHandQuantity = 8,
            ),
        )
        shipbobServiceApi.addInventoryLevel(normalInventoryLevel(inventoryId = 10003))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        val pageJobs = jobPublisher.publishedJobs<FulfillmentSyncInventoryPageJob>()
        assertThat(pageJobs).hasSize(1)
        with(pageJobs.single()) {
            assertThat(pageIndex).isEqualTo(0)
            assertThat(vendorInventoryIds).containsExactly("10001", "10002", "10003")
            assertThat(hasPrepackSyncConfig).isTrue()
        }
        assertThat(jobPublisher.publishedJobs<FulfillmentSyncPrepackInventoryJob>()).isEmpty()
    }

    private fun normalInventoryLevel(
        inventoryId: Int = DEFAULT_NORMAL_VENDOR_INVENTORY_ID,
    ): ShipbobInventoryLevelItem = inventoryLevel(
        inventoryId = inventoryId,
        sku = DEFAULT_NORMAL_SKU,
        onHandQuantity = 10,
        committedQuantity = 2,
    )

    private fun inventoryLevel(
        inventoryId: Int,
        sku: String,
        onHandQuantity: Int,
        committedQuantity: Int = 0,
    ): ShipbobInventoryLevelItem = ShipbobInventoryLevelItem(
        inventoryId = inventoryId,
        name = sku,
        sku = sku,
        totalOnHandQuantity = onHandQuantity,
        totalCommittedQuantity = committedQuantity,
        totalFulfillableQuantity = onHandQuantity - committedQuantity,
        totalSellableQuantity = onHandQuantity - committedQuantity,
        totalBackorderedQuantity = 0,
        totalAwaitingQuantity = 0,
        totalExceptionQuantity = 0,
        totalInternalTransferQuantity = 0,
    )
}

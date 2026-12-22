package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.cluster.lock.GlobalLock
import com.faire.common.TestRandomsModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnvModule
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.NoopGlobalLock
import com.faire.persistence.ReadSession
import com.faire.persistence.SecretString
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.FakePrepackCatalogsServiceClient
import com.faire.shipping.fulfillment.FakeWireAdapterModule
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentSyncSettingsDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.shipbob.FakeShippingCoreShipbobModule
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentAuthenticationService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.portkey.FakePortkeyModule
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val PRODUCT_NAME = "Gingham Lounge Shorts"
private const val PREPACK_NAME = "Regular"
private const val SHARED_VARIATION_LABEL = "Red"
private const val BRAND_CODE_PREFIX = "GLS-RED-"
private const val OPTION_S_QUANTITY = 2L
private const val OPTION_M_QUANTITY = 4L
private const val BRAND_ACCESS_TOKEN = "test-shipbob-token"
private const val SEEDED_VENDOR_PRODUCT_ID = "shipbob-product-1"
private const val SEEDED_VENDOR_INVENTORY_ID = "shipbob-inventory-1"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncProductPrepacksJobHandlerPersistenceTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeEnvModule,
            FakeShippingCoreShipbobModule,
            FakePortkeyModule,
            FakeWireAdapterModule,
            TestRandomsModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<GlobalLock>().to<NoopGlobalLock>()
                    bind<SecretConfigVars>().to<FakeSecretConfigVars>()
                    bind<FulfillmentAuthenticationService>().toInstance(
                        mockk {
                            every { getAccessToken(any(), FulfillmentVendor.SHIPBOB) } returns
                                SecretString(BRAND_ACCESS_TOKEN)
                        },
                    )
                    bind<FulfillmentVendorClient>().to<ShipbobFulfillmentVendorClient>()
                    bind<CatalogsServiceClient>().to<FakePrepackCatalogsServiceClient>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var handler: FulfillmentSyncProductPrepacksJobHandler

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var syncSettingsSeeder: FulfillmentSyncSettingsDbSeeder

    @Inject
    private lateinit var vendorMatchSeeder: FulfillmentProductVendorMatchDbSeeder

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var prepackCatalogsServiceClient: FakePrepackCatalogsServiceClient

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionS = Token.generate<PRODUCT_OPTION>()
    private val optionM = Token.generate<PRODUCT_OPTION>()
    private val optionL = Token.generate<PRODUCT_OPTION>()

    @Before
    fun setUp() {
        syncSettingsSeeder.seed(brandToken = brandToken, configType = FulfillmentConfigType.PRODUCT_SYNC)
        syncSettingsSeeder.seed(brandToken = brandToken, configType = FulfillmentConfigType.PREPACK_SYNC)

        prepackCatalogsServiceClient.products = listOf(buildProduct())
        prepackCatalogsServiceClient.prepacks = listOf(buildPublishedPrepack())
        prepackCatalogsServiceClient.fulfillmentStrategiesByOptionToken = mapOf(
            optionS to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            optionM to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            optionL to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
        )
    }

    @Test
    fun `creates new prepack vendor match row in database for live recipe`() {
        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        val createdProduct = shipbobServiceApi.getLastCreatedProduct()
        val createdVariant = createdProduct.variants.single()
        val expectedProductToken = productToken
        transactor.callPrimaryReadOnly { session ->
            val dbPersisted = findPrepackMatches(session).single()
            with(dbPersisted) {
                assertThat(createdVariant.sku).isEqualTo("pack-${token.id}")
                assertThat(productToken).isEqualTo(expectedProductToken)
                assertThat(productOptionToken).isNull()
                assertThat(prepackRecipe).isEqualTo(PrepackRecipe(mapOf(optionS to 2L, optionM to 4L)))
                assertThat(isDeleted).isFalse()
                assertThat(vendorProductId).isEqualTo(createdProduct.id.toString())
                assertThat(vendorInventoryId).isEqualTo(createdVariant.inventory.inventoryId.toString())
            }
        }
    }

    @Test
    fun `soft-deletes retired prepack and restores it when republished with zero ShipBob creates`() {
        val initialSyncedAt = clock.currentDateTime().minusDays(2)
        val retiredToken = vendorMatchSeeder.seed(
            vendorInventoryId = SEEDED_VENDOR_INVENTORY_ID,
            productToken = productToken,
            vendorProductId = SEEDED_VENDOR_PRODUCT_ID,
            syncedAt = initialSyncedAt,
            prepackRecipe = PrepackRecipe(mapOf(optionS to 2L, optionM to 4L)),
        )
        prepackCatalogsServiceClient.prepacks = listOf()

        val deleteResult = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(deleteResult)
        assertThat(shipbobServiceApi.getCreateProductRequests()).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            val dbDeletedMatch = findPrepackMatches(session).single()
            with(dbDeletedMatch) {
                assertThat(token).isEqualTo(retiredToken)
                assertThat(isDeleted).isTrue()
            }
        }

        clock.advance(5_000L)
        prepackCatalogsServiceClient.prepacks = listOf(buildPublishedPrepack())

        val restoreResult = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(restoreResult)
        assertThat(shipbobServiceApi.getCreateProductRequests()).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            val dbRestoredMatch = findPrepackMatches(session).single()
            with(dbRestoredMatch) {
                assertThat(token).isEqualTo(retiredToken)
                assertThat(isDeleted).isFalse()
                assertThat(lastSyncedAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    private fun findPrepackMatches(session: ReadSession): List<DbFulfillmentProductVendorMatches> {
        return FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productTokens = listOf(productToken),
            includeDeleted = true,
        )
    }

    private fun assertSucceededWithoutRetry(result: JobRun) {
        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(retry).isFalse()
        }
    }

    private fun buildProduct(): Product {
        return Product(
            token = productToken.id,
            name = PRODUCT_NAME,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            options = listOf(
                buildProductOption(optionS, "S"),
                buildProductOption(optionM, "M"),
                buildProductOption(optionL, "L"),
            ),
        )
    }

    private fun buildProductOption(token: Token<PRODUCT_OPTION>, size: String): ProductOption {
        return ProductOption(
            token = token.id,
            brandCode = "$BRAND_CODE_PREFIX$size",
            tariffCode = "6104.62",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variations = listOf(
                ProductVariation(name = "Color", value_ = SHARED_VARIATION_LABEL, type = ProductVariationType.COLOR),
                ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
            ),
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    wholesalePrice = FaireMoney(amountCents = 1000L),
                ),
            ),
        )
    }

    private fun buildPublishedPrepack(): ProductCollection {
        return ProductCollection(
            token = "pc_published",
            name = PREPACK_NAME,
            state = ProductCollection.State.PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(productOptionToken = optionS.id, quantity = OPTION_S_QUANTITY, ordering = 1),
                ProductCollectionItem(productOptionToken = optionM.id, quantity = OPTION_M_QUANTITY, ordering = 2),
            ),
        )
    }
}

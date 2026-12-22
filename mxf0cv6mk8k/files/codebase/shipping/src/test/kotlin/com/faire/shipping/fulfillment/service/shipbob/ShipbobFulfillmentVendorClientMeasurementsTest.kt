package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.VendorProductMeasurement
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobDimension
import com.faire.vendor.shipbob.models.ShipbobWeight
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UPDATED_SINCE = "2026-09-01T00:00:00Z"
private const val MEASURED_PRODUCT_COUNT = 3
private const val MEASURED_SKU_PREFIX = "SKU-"
private const val MEASURED_INVENTORY_ID_BASE = 100L
private const val MEASURED_LENGTH_BASE = 10.0
private const val MEASURED_WIDTH = 8.0
private const val MEASURED_HEIGHT = 4.0
private const val MEASURED_DIMENSION_UNIT = "inch"
private const val MEASURED_DIMENSION_SOURCE = "ShipbobScan"
private const val NON_WAREHOUSE_DIMENSION_SOURCE = "Merchant"
private const val MEASURED_WEIGHT_VALUE = 2.5
private const val MEASURED_WEIGHT_UNIT = "lb"
private const val UNMEASURED_SKU = "SKU-plain"
private const val UNMEASURED_INVENTORY_ID = 300L

private val MEASURED_DIMENSION = ShipbobDimension(
    length = MEASURED_LENGTH_BASE,
    width = MEASURED_WIDTH,
    height = MEASURED_HEIGHT,
    unit = MEASURED_DIMENSION_UNIT,
    source = MEASURED_DIMENSION_SOURCE,
    isLocked = true,
)
private val MEASURED_WEIGHT = ShipbobWeight(
    weight = MEASURED_WEIGHT_VALUE,
    unit = MEASURED_WEIGHT_UNIT,
)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientMeasurementsTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val secretConfigVars = mockk<SecretConfigVars>(relaxed = true)
    private val settings = mockk<Settings>()
    private val shipbobCustomsDescriptionAiSummarizer = mockk<ShipbobCustomsDescriptionAiSummarizer>(relaxed = true)
    private val gson = ShipbobGson.create()
    private val env = FakeEnv()
    private val clock = TestClock()
    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(any(), any()) } returns SecretString("access-token")
        shipbobFulfillmentVendorClient = createShipbobFulfillmentVendorClient(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
            shipbobServiceApi = shipbobServiceApi,
            fulfillmentAuthenticationService = fulfillmentAuthenticationService,
            orderRequestConverter = ShipbobOrderRequestConverter(),
            secretConfigVars = secretConfigVars,
            settings = settings,
            shipbobCustomsDescriptionAiSummarizer = shipbobCustomsDescriptionAiSummarizer,
            gson = gson,
            env = env,
            shipbobChannelResolver = ShipbobChannelResolver(shipbobServiceApi, env),
        )
    }

    @Test
    fun `returns all variants across pages with measurements`() {
        addMeasuredProducts(dimension = MEASURED_DIMENSION, weight = MEASURED_WEIGHT)

        val collected = collectMeasurements(pageSize = 2)

        assertThat(collected).hasSize(MEASURED_PRODUCT_COUNT)
        assertThat(collected.map { it.vendorInventoryId }).containsExactly(
            "$MEASURED_INVENTORY_ID_BASE",
            "${MEASURED_INVENTORY_ID_BASE + 1}",
            "${MEASURED_INVENTORY_ID_BASE + 2}",
        )
        with(collected.first()) {
            assertThat(sku).isEqualTo("${MEASURED_SKU_PREFIX}0")
            assertThat(caseMeasurements).isEqualTo(
                Measurements(
                    massUnit = MassUnit.POUNDS,
                    weight = MEASURED_WEIGHT_VALUE,
                    distanceUnit = DistanceUnit.INCHES,
                    length = MEASURED_LENGTH_BASE,
                    width = MEASURED_WIDTH,
                    height = MEASURED_HEIGHT,
                ),
            )
        }
    }

    @Test
    fun `yields null case measurements when ShipBob did not measure the variant in the warehouse`() {
        addMeasuredProducts(dimension = MEASURED_DIMENSION.copy(source = NON_WAREHOUSE_DIMENSION_SOURCE), weight = MEASURED_WEIGHT)

        val collected = collectMeasurements()

        assertThat(collected).hasSize(MEASURED_PRODUCT_COUNT)
        assertThat(collected.map { it.caseMeasurements }).containsOnlyNulls()
    }

    @Test
    fun `forwards updatedSince to every page request`() {
        addMeasuredProducts(dimension = null, weight = null)

        collectMeasurements(updatedSince = UPDATED_SINCE, pageSize = 2)

        val calls = shipbobServiceApi.getListProductsCalls()
        assertThat(calls).hasSize(2)
        assertThat(calls.map { it.lastUpdatedTimestamp }).containsExactly(
            UPDATED_SINCE,
            UPDATED_SINCE,
        )
    }

    @Test
    fun `yields null case measurements for unmeasured variants`() {
        shipbobServiceApi.addProduct(sku = UNMEASURED_SKU, inventoryId = UNMEASURED_INVENTORY_ID)

        val collected = collectMeasurements()

        assertThat(collected).hasSize(1)
        with(collected.single()) {
            assertThat(vendorInventoryId).isEqualTo(UNMEASURED_INVENTORY_ID.toString())
            assertThat(sku).isEqualTo(UNMEASURED_SKU)
            assertThat(caseMeasurements).isNull()
        }
    }

    @Test
    fun `returns an empty list when no products exist`() {
        val collected = collectMeasurements(updatedSince = UPDATED_SINCE)

        assertThat(collected).isEmpty()
    }

    private fun collectMeasurements(
        updatedSince: String? = null,
        pageSize: Int = FulfillmentVendorClient.PAGE_SIZE_DEFAULT,
    ): List<VendorProductMeasurement> {
        val collected = mutableListOf<VendorProductMeasurement>()
        shipbobFulfillmentVendorClient.fetchVendorProductMeasurements(
            brandToken = Token.generate<BRAND>(),
            updatedSince = updatedSince,
            pageSize = pageSize,
        ) { collected.addAll(it) }
        return collected
    }

    private fun addMeasuredProducts(
        dimension: ShipbobDimension?,
        weight: ShipbobWeight?,
    ) {
        repeat(MEASURED_PRODUCT_COUNT) { i ->
            shipbobServiceApi.addProductWithMeasurements(
                sku = "$MEASURED_SKU_PREFIX$i",
                inventoryId = MEASURED_INVENTORY_ID_BASE + i,
                dimension = dimension,
                weight = weight,
            )
        }
    }
}

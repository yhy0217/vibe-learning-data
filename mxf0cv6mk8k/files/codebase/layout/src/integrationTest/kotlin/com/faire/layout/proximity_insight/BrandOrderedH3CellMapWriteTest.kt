package com.faire.layout.proximity_insight

import com.faire.address.LatLong
import com.faire.address.UberH3Index
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proximity_insight.BrandOrderedH3Cell
import com.faire.proximity_insight.BrandOrderedH3CellProvider
import com.faire.proximity_insight.StorefrontH3CellResolver.Companion.H3_RESOLUTION
import com.faire.retailers.RadiusCalculator.H3.h3
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDateUtils
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SAN_FRANCISCO = LatLong(latitude = 37.7749, longitude = -122.4194)
private const val BRAND_MAP_TABLE = "shared.brand_ordered_h3_indexes"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandOrderedH3CellMapWriteTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandOrderedH3CellProvider: BrandOrderedH3CellProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var eventBus: TestEventBus

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTable(
            tableName = BRAND_MAP_TABLE,
            key = DynamoDBKeySchema(partitionKeyName = "brand_token", sortKeyName = "h3_index"),
        )
    }

    @Test
    fun `a qualifying order writes a row for every active storefront cell`() {
        val retailerToken = givenRetailerWithStorefront(SAN_FRANCISCO)
        val brandToken = Token.generate<BRAND>()
        val oakland = LatLong(latitude = 37.8044, longitude = -122.2712)
        givenStorefront(retailerToken, oakland)

        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.PROCESSING,
        )

        assertThat(brandOrderedH3CellProvider.getOrderedCellsOrNullIfUnavailable(brandToken))
            .containsExactlyInAnyOrder(
                BrandOrderedH3Cell(SAN_FRANCISCO.toExpectedCell(), event.createdAt.truncatedToStoredPrecision()),
                BrandOrderedH3Cell(oakland.toExpectedCell(), event.createdAt.truncatedToStoredPrecision()),
            )
    }

    @Test
    fun `a pre-acceptance order writes no rows until it is confirmed`() {
        val retailerToken = givenRetailerWithStorefront(SAN_FRANCISCO)
        val brandToken = Token.generate<BRAND>()

        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
        )
        assertThat(brandOrderedH3CellProvider.getOrderedCellsOrNullIfUnavailable(brandToken)).isEmpty()

        eventBus.simulatePublish(
            event.copy(state = BrandOrder.State.PROCESSING, version = event.version + 1),
        )

        assertThat(brandOrderedH3CellProvider.getOrderedCellsOrNullIfUnavailable(brandToken))
            .containsExactly(
                BrandOrderedH3Cell(SAN_FRANCISCO.toExpectedCell(), event.createdAt.truncatedToStoredPrecision()),
            )
    }

    @Test
    fun `a dynamo write failure propagates after brand-order replication has committed`() {
        val retailerToken = givenRetailerWithStorefront(SAN_FRANCISCO)
        val brandToken = Token.generate<BRAND>()
        faireDynamoDBClient.deleteTable(BRAND_MAP_TABLE)

        assertThatThrownBy {
            testSetupHelper.createBrandOrder(
                retailerToken = retailerToken,
                brandToken = brandToken,
                state = BrandOrder.State.PROCESSING,
            )
        }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining(BRAND_MAP_TABLE)

        val brandOrderToken = eventBus.listPublishedEvents<BrandOrderEvent>().single().token
        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, brandOrderToken)
            }.uniqueResult()!!
            assertThat(dbBrandOrder.brandToken).isEqualTo(brandToken)
        }
    }

    private fun givenRetailerWithStorefront(storefrontLatLong: LatLong): Token<RETAILER> {
        val retailerToken = testSetupHelper.createRetailer().token
        givenStorefront(retailerToken, storefrontLatLong)
        return retailerToken
    }

    private fun givenStorefront(retailerToken: Token<RETAILER>, storefrontLatLong: LatLong) {
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            latitude = storefrontLatLong.latitude,
            longitude = storefrontLatLong.longitude,
            retailerToken = retailerToken,
        )
        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            storefrontAddressToken = addressToken,
        )
    }
}

private fun LatLong.toExpectedCell(): UberH3Index {
    return UberH3Index(h3.h3ToString(h3.latLngToCell(latitude!!, longitude!!, H3_RESOLUTION)))
}

private fun DateTime.truncatedToStoredPrecision(): DateTime {
    return DynamoDateUtils.toDateTime(DynamoDateUtils.fromDateTime(this))
}

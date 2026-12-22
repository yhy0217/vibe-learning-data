package com.faire.shipments.insurance.actions

import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.shipping.ShipmentInsurance.Status
import com.faire.shipments.brand_orders.ShipmentServiceException.Type.NON_UNIQUE_VENDOR_REFERENCE
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.BuyShipmentInsuranceRpcRequest
import com.faire.shipping.proto.BuyShipmentInsuranceRpcResponse
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BuyShipmentInsuranceRPCActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var buyShippingInsuranceRPCAction: BuyShipmentInsuranceRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    lateinit var shipmentTokens: MutableList<Token<TokenType.SHIPMENT>>

    private lateinit var brandToken: Token<TokenType.BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        shipmentTokens = mutableListOf()
        transactor.callPrimary { session ->
            for (i in 1..2) {
                val shipmentToken = dbShipmentFactory.create(
                    session = session,
                    vendorReference = "s_$i",
                    easyPostShipmentId = "shp_$i",
                    brandOwnerToken = brandToken,
                ).token
                shipmentTokens.add(shipmentToken)
            }
        }
    }

    @Test
    fun `BuyShipmentInsurance sets insurance cost and value of goods`() {
        val request = BuyShipmentInsuranceRpcRequest(
            shipmentTokens = shipmentTokens.map { it.id },
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, USD),
                "s_2" to moneyOf(120_00L, USD),
            ),
        )
        val response = buyShipmentInsurance(request)

        with(response.shipmentInsuranceResults.single { it.shipmentVendorReference == "s_1" }) {
            assertThat(costMinor).isEqualTo(1_00L)
            assertThat(status).isEqualTo(Status.ACTIVE)
        }

        with(response.shipmentInsuranceResults.single { it.shipmentVendorReference == "s_2" }) {
            assertThat(costMinor).isEqualTo(1_20L)
            assertThat(status).isEqualTo(Status.ACTIVE)
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment1 = ShippingShipmentQueries.findByToken(session, shipmentTokens[0])
            assertThat(dbShipment1.valueOfGoods).isEqualToUSD(100_00L)

            val dbShipment2 = ShippingShipmentQueries.findByToken(session, shipmentTokens[1])
            assertThat(dbShipment2.valueOfGoods).isEqualToUSD(120_00L)
        }
    }

    @Test
    fun `multi-parcel insurance returns failures for failed package insurance`() {
        easyPostServiceApi.failNextBuyShipmentInsuranceWithError(
            EasyPostError.Error(
                code = "SHIPMENT.INSURANCE.UNHANDLED_ERROR",
                message = "An error has occurred.",
                errors = listOf(),
            ),
        )

        val request = BuyShipmentInsuranceRpcRequest(
            shipmentTokens = shipmentTokens.map { it.id },
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, USD),
                "s_2" to moneyOf(120_00L, USD),
            ),
        )
        val response = buyShipmentInsurance(request)

        with(response.shipmentInsuranceResults.first { it.shipmentVendorReference == "s_1" }) {
            assertThat(status).isEqualTo(Status.FAILED)
            assertThat(costMinor).isNull()
            assertThat(costCurrency).isNull()
        }

        with(response.shipmentInsuranceResults.first { it.shipmentVendorReference == "s_2" }) {
            assertThat(status).isEqualTo(Status.ACTIVE)
            assertThat(costMinor).isEqualTo(1_20L)
            assertThat(costCurrency).isEqualTo(USD.toString())
        }

        // check and clear errors from the failing API call
        val shipmentInsuranceError = TestErrorAppender
            .takeLastMessageContaining("Error purchasing insurance for shipment")
        assertThat(shipmentInsuranceError).isNotNull()

        val loggedEasyPostError = TestErrorAppender.takeLastMessageContaining("SHIPMENT.INSURANCE.UNHANDLED_ERROR")
        assertThat(loggedEasyPostError).isNotNull()
    }

    @Test
    fun `purchasing insurance on an order with duplicate vendor references produces a valid error`() {
        // create shipments with duplicate vendor references
        shipmentTokens = mutableListOf()
        transactor.callPrimary { session ->
            for (i in 1..2) {
                val shipmentToken = dbShipmentFactory.create(
                    session = session,
                    vendorReference = "s_1",
                    easyPostShipmentId = "shp_$i",
                    brandOwnerToken = brandToken,
                ).token
                shipmentTokens.add(shipmentToken)
            }
        }

        // insurance purchase attempt fails
        assertThatThrownBy {
            val request = BuyShipmentInsuranceRpcRequest(
                shipmentTokens = shipmentTokens.map { it.id },
                packageValueByVendorReference = mapOf(
                    "s_1" to moneyOf(100_00L, USD),
                ),
            )
            buyShipmentInsurance(request)
        }.isServiceException(NON_UNIQUE_VENDOR_REFERENCE)
    }

    @Test
    fun `single-parcel insurance is deprecated when multi-parcel insurance is enabled`() {
        val request = BuyShipmentInsuranceRpcRequest(
            shipmentTokens = shipmentTokens.map { it.id },
            shipmentInsuranceCost = moneyOf(1_00L, USD),
            packageValueByVendorReference = mapOf(),
        )
        assertThatThrownBy {
            buyShipmentInsurance(request)
        }.isBadRequest(
            "Single parcel shipmentInsuranceCost is not allowed. " +
                "Please provide a set of vendor references and package values.",
        )
    }

    @Test
    fun `must provide a map of package values for multi-parcel insurance`() {
        val request = BuyShipmentInsuranceRpcRequest(
            shipmentTokens = shipmentTokens.map { it.id },
            packageValueByVendorReference = mapOf(),
        )
        assertThatThrownBy {
            buyShipmentInsurance(request)
        }.isBadRequest("Please provide a set of vendor references and package values.")
    }

    private fun buyShipmentInsurance(
        request: BuyShipmentInsuranceRpcRequest,
    ): BuyShipmentInsuranceRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            buyShippingInsuranceRPCAction.BuyShipmentInsurance(request)
        }
}

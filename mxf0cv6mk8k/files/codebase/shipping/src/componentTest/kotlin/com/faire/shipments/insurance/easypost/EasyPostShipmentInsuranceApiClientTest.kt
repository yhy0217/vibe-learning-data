package com.faire.shipments.insurance.easypost

import com.faire.ChildUser
import com.faire.FaireEntity
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.SimpleTestTransactor
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus
import com.faire.proto.easypost.EasyPostBuyShipmentInsuranceResponse
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsuranceInfo
import com.faire.proto.shipping.ShipmentInsurancePurchaseAttempt
import com.faire.proto.shipping.api.ShipmentInsuranceRate
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.api.EasyPostResponseProcessor
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.WithHigherTimeout
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import retrofit2.Call
import retrofit2.Response

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class EasyPostShipmentInsuranceApiClientTest {

    private val mockSession = mockk<WriteSession>(relaxed = true)
    private val wireAdapterStub = mockk<WireAdapter>(relaxed = true)
    private val moneyChangerStub = mockk<MoneyChanger>()
    private val easyPostResponseProcessorStub = mockk<EasyPostResponseProcessor>()
    private val easyPostServiceApiStub = mockk<EasyPostServiceApi>()
    private val dbShipmentInsurancePurchaseAttemptFactoryStub =
        mockk<DbShipmentInsurancePurchaseAttempt.Factory>()

    private val recordedStatuses = mutableListOf<ShipmentInsurancePurchaseAttemptStatus?>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<Transactor>()
                .annotatedWith(CrdbDefaultCustom::class.java)
                .toInstance(SimpleTestTransactor(mockSession))
            bind<WireAdapter>().toInstance(wireAdapterStub)
            bind<MoneyChanger>().toInstance(moneyChangerStub)
            bind<EasyPostResponseProcessor>().toInstance(easyPostResponseProcessorStub)
            bind<EasyPostServiceApi>().annotatedWith(FaireEntity::class.java).toInstance(easyPostServiceApiStub)
            bind<EasyPostServiceApi>().annotatedWith(WithHigherTimeout::class.java).toInstance(easyPostServiceApiStub)
            bind<EasyPostServiceApi>().annotatedWith(ChildUser::class.java).toInstance(easyPostServiceApiStub)
            bind<DbShipmentInsurancePurchaseAttempt.Factory>().toInstance(dbShipmentInsurancePurchaseAttemptFactoryStub)
        }
    }

    @Inject
    private lateinit var easyPostShipmentInsuranceApiClient: EasyPostShipmentInsuranceApiClient

    @BeforeEach
    fun setUp() {
        recordedStatuses.clear()
        mockkObject(ShippingShipmentQueries)
        every { ShippingShipmentQueries.findByToken(any<ReadSession>(), any<Token<SHIPMENT>>()) } returns
            mockk<DbShippingShipment>()
        every { wireAdapterStub.toWire(any<DbShipmentInsurancePurchaseAttempt>()) } returns ShipmentInsurancePurchaseAttempt()
        every { moneyChangerStub.convert(any<FaireMoney>(), any()) } returns
            FaireMoney(amountCents = 100_00L, currency = "USD")
        // Record every persisted insurance attempt status so tests can assert on the exact set of records written.
        every { dbShipmentInsurancePurchaseAttemptFactoryStub.create(any(), any(), any()) } answers {
            recordedStatuses.add(secondArg())
            mockk<DbShipmentInsurancePurchaseAttempt>()
        }
        val call = mockk<Call<EasyPostBuyShipmentInsuranceResponse>>()
        every { call.execute() } returns Response.success(EasyPostBuyShipmentInsuranceResponse())
        every { easyPostServiceApiStub.buyShipmentInsurance(any(), any()) } returns call
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ShippingShipmentQueries)
    }

    @Test
    fun `should return insurance cost of 1 percent of order amount when insurance cost is over the minimum threshold`() {
        val result = easyPostShipmentInsuranceApiClient.getShipmentInsuranceRate(moneyOf(500_00L, CurrencyUnit.USD))
        assertThat(result).isEqualTo(
            ShipmentInsuranceRate(
                insuranceCost = moneyOf(5_00L, CurrencyUnit.USD),
            ),

        )
    }

    @Test
    fun `should return insurance cost of 1 dollar when calculated insurance cost is below minimum threshold`() {
        val result = easyPostShipmentInsuranceApiClient.getShipmentInsuranceRate(moneyOf(1L, CurrencyUnit.USD))
        assertThat(result).isEqualTo(
            ShipmentInsuranceRate(
                insuranceCost = moneyOf(1_00L, CurrencyUnit.USD),
            ),

        )
    }

    @Test
    fun `buyShipmentInsuranceSafe records a single success and returns insurance info on a successful purchase`() {
        every { easyPostResponseProcessorStub.handleEasyPostResponse<EasyPostBuyShipmentInsuranceResponse>(any(), any()) } returns
            EasyPostBuyShipmentInsuranceResponse(insurance = "100.00")

        val result = buyShipmentInsuranceSafe()

        assertThat(result).isNotNull()
        assertThat(recordedStatuses).containsExactly(ShipmentInsurancePurchaseAttemptStatus.SUCCESS)
    }

    @Test
    fun `buyShipmentInsuranceSafe treats SHIPMENT_INSURANCE_ALREADY_PURCHASED as success with a single success record`() {
        every { easyPostResponseProcessorStub.handleEasyPostResponse<EasyPostBuyShipmentInsuranceResponse>(any(), any()) } throws
            EasyPostShipmentServiceException(EasyPostShipmentServiceException.Type.SHIPMENT_INSURANCE_ALREADY_PURCHASED)

        val result = buyShipmentInsuranceSafe()

        assertThat(result).isNotNull()
        assertThat(recordedStatuses).containsExactly(ShipmentInsurancePurchaseAttemptStatus.SUCCESS)
    }

    @Test
    fun `buyShipmentInsuranceSafe records only a failure and returns null for other mapped EasyPost errors`() {
        every { easyPostResponseProcessorStub.handleEasyPostResponse<EasyPostBuyShipmentInsuranceResponse>(any(), any()) } throws
            EasyPostShipmentServiceException(EasyPostShipmentServiceException.Type.PARAMETERS_INVALID)

        val result = buyShipmentInsuranceSafe()

        assertThat(result).isNull()
        assertThat(recordedStatuses).containsExactly(ShipmentInsurancePurchaseAttemptStatus.FAILURE)
    }

    @Test
    fun `buyShipmentInsuranceSafe records only a failure and returns null for unexpected errors`() {
        every { easyPostResponseProcessorStub.handleEasyPostResponse<EasyPostBuyShipmentInsuranceResponse>(any(), any()) } throws
            RuntimeException("boom")

        val result = buyShipmentInsuranceSafe()

        assertThat(result).isNull()
        assertThat(recordedStatuses).containsExactly(ShipmentInsurancePurchaseAttemptStatus.FAILURE)
    }

    private fun buyShipmentInsuranceSafe(): ShipmentInsuranceInfo? = easyPostShipmentInsuranceApiClient.buyShipmentInsuranceSafe(
        shipmentToken = Token.generate<SHIPMENT>(),
        vendorShipmentId = "shp_123",
        insuranceAmount = FaireMoney(amountCents = 100_00L, currency = "USD"),
        vendorReference = null,
        userType = EasyPostUserType.PARENT_USER,
    )
}

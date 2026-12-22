package com.faire.shipments.service

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.api.isInstanceOf
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.settings.DefaultSettingsModule
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.test.DisableInjectorCache
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_TOKEN = "b_1234567"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
@DisableInjectorCache
internal class RealEasyPostShippingClientEndShipperTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(FakeEasyPostModule)
            install(TestClockModule())
            install(NoopStringTranslatorModule)
            bind<Transactor>().toInstance(FakeTransactor)
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<EasyPostShippingClient>().to<RealEasyPostShippingClient>()
            bind<DbUpsDapCarrierAccountBlackListAddress.Factory>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var easyPostClient: EasyPostShippingClient

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory(), TestWarningAppender.getFactory())
        TestErrorAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    fun `createEndShipper returns an EndShipper`() {
        val endShipper = easyPostClient.createEndShipper(
            request = EasyPostCreateEndShipperRequest(address = USA_ADDRESS.toEasyPostAddress()),
            userToken = BRAND_TOKEN,
        )

        assertThat(endShipper.endShipperId).isNotNull()
        assertThat(endShipper.userToken).isEqualTo(BRAND_TOKEN)
    }

    @Test
    fun `updateEndShipper returns an EndShipper`() {
        val created = easyPostClient.createEndShipper(
            request = EasyPostCreateEndShipperRequest(address = USA_ADDRESS.toEasyPostAddress()),
            userToken = BRAND_TOKEN,
        )

        val updated = easyPostClient.updateEndShipper(
            request = EasyPostUpdateEndShipperRequest(address = USA_ADDRESS_TEXAS.toEasyPostAddress()),
            userToken = BRAND_TOKEN,
            endShipperId = created.endShipperId!!,
        )

        assertThat(updated.endShipperId).isEqualTo(created.endShipperId)
        assertThat(updated.userToken).isEqualTo(BRAND_TOKEN)
    }

    @Test
    fun `createEndShipper throws when the address is invalid`() {
        assertThatThrownBy {
            easyPostClient.createEndShipper(
                request = EasyPostCreateEndShipperRequest(address = null),
                userToken = BRAND_TOKEN,
            )
        }.isInstanceOf<EasyPostShipmentServiceException>()
            .hasFieldOrPropertyWithValue("httpStatus", HttpStatus.Code.BAD_REQUEST)

        assertThat(TestErrorAppender.takeLastMessage()).contains("Unable to verify address")
    }

    @Test
    fun `updateEndShipper throws when failNextUpdateEndShipperWithError is set`() {
        val created = easyPostClient.createEndShipper(
            request = EasyPostCreateEndShipperRequest(address = USA_ADDRESS.toEasyPostAddress()),
            userToken = BRAND_TOKEN,
        )

        easyPostServiceApi.failNextUpdateEndShipperWithError(
            error = EasyPostError.Error(
                code = "PARAMETER.INVALID_TYPE",
                message = "Invalid parameter",
                errors = listOf(),
            ),
        )

        assertThatThrownBy {
            easyPostClient.updateEndShipper(
                request = EasyPostUpdateEndShipperRequest(address = USA_ADDRESS_TEXAS.toEasyPostAddress()),
                userToken = BRAND_TOKEN,
                endShipperId = created.endShipperId!!,
            )
        }.isInstanceOf<EasyPostShipmentServiceException>()

        assertThat(TestWarningAppender.takeLastMessageContaining("Invalid parameter")).isNotNull()
    }

    @Test
    fun `updateEndShipper throws when an EndShipper was not previously created`() {
        assertThatThrownBy {
            easyPostClient.updateEndShipper(
                request = EasyPostUpdateEndShipperRequest(address = USA_ADDRESS.toEasyPostAddress()),
                userToken = BRAND_TOKEN,
                endShipperId = "",
            )
        }.isInstanceOf<EasyPostShipmentServiceException>()

        assertThat(TestWarningAppender.takeLastMessageContaining("Wrong parameter type.")).isNotNull()
    }

    private fun Address.toEasyPostAddress(): EasyPostAddress {
        return EasyPostAddress(
            street1 = address1,
            city = city,
            state = state,
            zip = postalCode,
            country = country,
            phone = "5555555555",
        )
    }
}

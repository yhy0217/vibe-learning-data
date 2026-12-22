package com.faire.shipments.service

import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.settings.DefaultSettingsModule
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.api.EasyPostShippingClient.Companion.CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class RealEasyPostShippingClientParcelDimensionsTest {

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

    @Test
    fun `createOrder rearranges parcel dimensions so length is the longest dimension`() {
        easyPostClient.createOrder(createOrderRequest(parcel = parcel(length = 29f, width = 30f, height = 39f)))

        assertThat(easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()?.parcel)
            .isEqualTo(parcel(length = 39f, width = 30f, height = 29f))
    }

    @Test
    fun `createOrder does not change parcel dimensions when length is already the longest dimension`() {
        val unchangedParcel = parcel(length = 39f, width = 30f, height = 29f)

        easyPostClient.createOrder(createOrderRequest(parcel = unchangedParcel))

        assertThat(easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()?.parcel)
            .isEqualTo(unchangedParcel)
    }

    @Test
    fun `createOrder optimizes dimensions for every shipment parcel`() {
        easyPostClient.createOrder(
            createOrderRequest(
                parcels = listOf(
                    parcel(length = 29f, width = 30f, height = 39f),
                    parcel(length = 20f, width = 25f, height = 22f),
                ),
            ),
        )

        val optimizedParcels = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.map { it.parcel }
        assertThat(optimizedParcels).containsExactly(
            parcel(length = 39f, width = 30f, height = 29f),
            parcel(length = 25f, width = 22f, height = 20f),
        )
    }

    @Test
    fun `createOrder truncates customs item descriptions to CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH`() {
        val tooLongDescription = "a".repeat(CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH + 1)

        easyPostClient.createOrder(
            createOrderRequest(
                parcel = parcel(length = 10f, width = 10f, height = 10f),
                customsInfo = EasyPostCustomsInfo(
                    contents_type = "merchandise",
                    customs_items = listOf(
                        EasyPostCustomsItem(
                            description = tooLongDescription,
                            quantity = 1.0f,
                            value_ = 10.0f,
                            weight = 1.0f,
                            hs_tariff_number = "123456",
                            origin_country = "US",
                        ),
                    ),
                ),
            ),
        )

        val customsItems = easyPostServiceApi.lastCreateOrderRequest!!
            .order!!
            .shipments
            .single()
            .customs_info!!
            .customs_items
        assertThat(customsItems.single().description)
            .isEqualTo("a".repeat(CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH))
    }

    private fun createOrderRequest(
        parcel: EasyPostParcel,
        customsInfo: EasyPostCustomsInfo? = null,
    ): EasyPostCreateOrderRequest {
        return createOrderRequest(parcels = listOf(parcel), customsInfo = customsInfo)
    }

    private fun createOrderRequest(
        parcels: List<EasyPostParcel>,
        customsInfo: EasyPostCustomsInfo? = null,
    ): EasyPostCreateOrderRequest {
        return EasyPostCreateOrderRequest(
            order = EasyPostOrder(
                fromAddress = EasyPostAddress(country = "US"),
                toAddress = EasyPostAddress(country = "US"),
                shipments = parcels.map { parcelValue ->
                    EasyPostShipment(parcel = parcelValue, customs_info = customsInfo)
                },
                carrierAccounts = listOf(),
            ),
            userType = PARENT_USER,
        )
    }

    private fun parcel(length: Float, width: Float, height: Float): EasyPostParcel {
        return EasyPostParcel(
            length = length,
            width = width,
            height = height,
            weight = 10f,
        )
    }
}

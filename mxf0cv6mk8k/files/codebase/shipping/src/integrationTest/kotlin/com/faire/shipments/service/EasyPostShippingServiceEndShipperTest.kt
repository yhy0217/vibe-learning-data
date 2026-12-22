package com.faire.shipments.service

import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_OAKLAND
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.settings.ShippingShipmentSetting.EASYPOST_END_SHIPPER_PER_BRAND_ENABLED
import com.faire.shipments.ShipWithFaireTestHelper
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.DbEasyPostEndShipperTable
import com.faire.vendor.easypost.EasyPostEndShipperQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_COMPANY = "Test Brand"
private const val BRAND_EMAIL = "brand@example.com"
private const val EXISTING_END_SHIPPER_ID = "end_shipper_id"
private const val PHONE_NUMBER = "+1 555-555-555"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingServiceEndShipperTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbEasyPostEndShipperFactory: DbEasyPostEndShipper.Factory

    private val brandToken = Token.generate<BRAND>()
    private val addressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        easyPostServiceApi.reset()

        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES,
            value = listOf(USA, GBR),
        )
    }

    @Test
    fun `uses existing EasyPost EndShipper id when one is found`() {
        transactor.callPrimary { session ->
            dbEasyPostEndShipperFactory.create(
                session = session,
                endShipperId = EXISTING_END_SHIPPER_ID,
                userToken = brandToken.id,
                addressToken = addressToken,
            )
        }

        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS.copy(token = addressToken.id))

        assertThat(easyPostServiceApi.lastCreateEndShipperRequest).isNull()
        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!.end_shipper_id)
            .isEqualTo(EXISTING_END_SHIPPER_ID)
    }

    @Test
    fun `registers a single EasyPost EndShipper per brand across ship-from addresses`() {
        // A rate request does not register an EndShipper every time. The flow is:
        // 1. look up the brand's EndShipper id in easy_post_end_shipper;
        // 2. only on a miss, register a new EndShipper with EasyPost and persist its id;
        // 3. every later request for the brand finds the stored id in step 1 and reuses it.
        // So only the first call below is expected to register one. Concurrent first requests for a brand can
        // still both miss step 1 and each register one; the lookup picks the newest row, so that is tolerated.
        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS.copy(token = addressToken.id))
        val endShipperId = endShipperIdsForBrand(brandToken).single()
        assertThat(easyPostServiceApi.lastCreateEndShipperRequest).isNotNull()

        easyPostServiceApi.clearLastRequests()
        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS_OAKLAND.copy(token = Token.generate<ADDRESS>().id))

        assertThat(easyPostServiceApi.lastCreateEndShipperRequest).isNull()
        assertThat(endShipperIdsForBrand(brandToken)).containsExactly(endShipperId)
        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!.end_shipper_id)
            .isEqualTo(endShipperId)
        with(easyPostServiceApi.getEndShipper(endShipperId).execute().body()!!) {
            assertThat(street1).isEqualTo(USA_ADDRESS.address1)
            assertThat(city).isEqualTo(USA_ADDRESS.city)
            assertThat(state).isEqualTo(USA_ADDRESS.state)
            assertThat(zip).isEqualTo(USA_ADDRESS.postalCode)
        }
    }

    @Test
    fun `registers separate EasyPost EndShippers for brands sharing a ship-from address`() {
        val otherBrandToken = Token.generate<BRAND>()

        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS.copy(token = addressToken.id))
        getShipWithFaireShippingRates(
            brandToken = otherBrandToken,
            senderAddress = USA_ADDRESS.copy(token = addressToken.id),
        )

        val endShipperId = endShipperIdsForBrand(brandToken).single()
        val otherEndShipperId = endShipperIdsForBrand(otherBrandToken).single()
        assertThat(otherEndShipperId).isNotEqualTo(endShipperId)
        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!.end_shipper_id)
            .isEqualTo(otherEndShipperId)
    }

    @Test
    fun `registers an EasyPost EndShipper per ship-from address when per-brand keying is disabled`() {
        settingsMutator.writeSingleValue(EASYPOST_END_SHIPPER_PER_BRAND_ENABLED, false)

        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS.copy(token = addressToken.id))
        val endShipperId = endShipperIdsForBrand(brandToken).single()
        getShipWithFaireShippingRates(senderAddress = USA_ADDRESS_OAKLAND.copy(token = Token.generate<ADDRESS>().id))

        val endShipperIds = endShipperIdsForBrand(brandToken)
        assertThat(endShipperIds).hasSize(2).contains(endShipperId)
        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!.end_shipper_id)
            .isNotEqualTo(endShipperId)
    }

    @Test
    fun `creates an EasyPost EndShipper when one does not exist`() {
        getShipWithFaireShippingRates(
            senderAddress = USA_ADDRESS.copy(token = addressToken.id, phoneNumber = PHONE_NUMBER),
        )

        val createRequest = easyPostServiceApi.lastCreateEndShipperRequest!!
        with(createRequest.address!!) {
            assertThat(name).isEqualTo(BRAND_COMPANY)
            assertThat(company).isEqualTo(BRAND_COMPANY)
            assertThat(street1).isEqualTo(USA_ADDRESS.address1)
            assertThat(street2).isEqualTo(USA_ADDRESS.address2)
            assertThat(city).isEqualTo(USA_ADDRESS.city)
            assertThat(state).isEqualTo(USA_ADDRESS.state)
            assertThat(zip).isEqualTo(USA_ADDRESS.postalCode)
            assertThat(country).isEqualTo(USA_ADDRESS.country)
            assertThat(phone).isEqualTo(PHONE_NUMBER)
            assertThat(email).isEqualTo(BRAND_EMAIL)
        }

        val createdEndShipperId = easyPostServiceApi.lastCreateOrderRequest!!
            .order!!.shipments.single().options!!.end_shipper_id
        assertThat(createdEndShipperId).isNotBlank()

        transactor.callPrimaryReadOnly { session ->
            val dbEasyPostEndShipper = EasyPostEndShipperQueries.getEasyPostEndShipper(
                session = session,
                brandToken = brandToken,
            )!!
            assertThat(dbEasyPostEndShipper.endShipperId).isEqualTo(createdEndShipperId)
            assertThat(dbEasyPostEndShipper.userToken).isEqualTo(brandToken.id)
            assertThat(dbEasyPostEndShipper.addressToken).isEqualTo(addressToken)
        }
    }

    @Test
    fun `does not create an EasyPost EndShipper for non-USA ship-from addresses`() {
        getShipWithFaireShippingRates(
            senderAddress = UK_ADDRESS.copy(token = addressToken.id, phoneNumber = PHONE_NUMBER),
        )

        assertThat(easyPostServiceApi.lastCreateEndShipperRequest).isNull()
        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options?.end_shipper_id)
            .isNull()

        assertThat(endShipperIdsForBrand(brandToken)).isEmpty()
    }

    private fun endShipperIdsForBrand(brandToken: Token<BRAND>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbEasyPostEndShipperTable) { endShippers ->
                addEq(endShippers.userToken, brandToken.id)
                project(endShippers.endShipperId)
            }.list()
        }
    }

    private fun getShipWithFaireShippingRates(senderAddress: Address, brandToken: Token<BRAND> = this.brandToken) {
        shipWithFaireTestHelper.getShipWithFaireShippingRates(
            brandToken = brandToken,
            parcels = listOf(ShipWithFaireTestHelper.DEFAULT_PARCEL),
            senderAddress = senderAddress,
            recipientAddress = USA_ADDRESS_TEXAS,
            contactEmail = BRAND_EMAIL,
            senderCompany = BRAND_COMPANY,
            senderPhoneNumber = PHONE_NUMBER,
        )
    }
}

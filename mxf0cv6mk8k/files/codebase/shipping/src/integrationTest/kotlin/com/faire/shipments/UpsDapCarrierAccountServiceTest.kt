package com.faire.shipments

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.api.ApiException
import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingRate
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapCarrierAccountServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var service: UpsDapCarrierAccountService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<TokenType.BRAND>
    private lateinit var addressToken: Token<TokenType.ADDRESS>
    private lateinit var fromAddress: Address
    private lateinit var toAddress: Address
    private lateinit var canadaAddress: Address
    private val brandEmailAddress = "test-brand@example.com"
    private val userFullName = "Test User"

    @BeforeEach
    fun setUp() {
        val fromAddressToken = shippingAddressSeeder.create(
            name = "From Address",
            address1 = "789 Test St",
            city = "San Francisco",
            state = LegacyStateOrProvince.CA,
            postalCode = "94102",
            country = Country.USA,
        )
        val toAddressToken = shippingAddressSeeder.create(
            name = "To Address",
            address1 = "123 Test St",
            city = "San Francisco",
            state = LegacyStateOrProvince.CA,
            postalCode = "94102",
            country = Country.USA,
        )
        val canadaAddressToken = shippingAddressSeeder.create(
            name = "To Address",
            address1 = "123 Test St",
            city = "Toronto",
            state = LegacyStateOrProvince.ON,
            postalCode = "A1A 1A1",
            country = Country.CAN,
        )
        brandToken = shippingBrandSeeder.create()
        transactor.callPrimary { session ->
            fromAddress = wireAdapter.toWire(ShippingAddressQueries.findByToken(session, fromAddressToken))
            toAddress = wireAdapter.toWire(ShippingAddressQueries.findByToken(session, toAddressToken))
            canadaAddress = wireAdapter.toWire(ShippingAddressQueries.findByToken(session, canadaAddressToken))
        }
        addressToken = fromAddressToken
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)
    }

    @Test
    fun `getCarrierAccount returns null when carrier account does not exist`() {
        assertThat(service.getCarrierAccount(brandToken, addressToken)).isNull()
    }

    @Test
    fun `createCarrierAccount creates a new carrier account`() {
        val result = service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        with(result!!) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.addressToken).isEqualTo(addressToken)
            assertThat(this.carrierAccountId).isNotNull()
            assertThat(this.termsState).isEqualTo(UpsDapTermsState.PENDING)
        }
    }

    @Test
    fun `createCarrierAccount persists UPS account number`() {
        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        val entity = transactor.callReplicaReadOnly { session ->
            BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }

        assertThat(entity!!.accountNumber).isNotBlank()
    }

    @Test
    fun `getCarrierAccount returns carrier account after creation`() {
        val carrierAccountId = service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId

        val result = service.getCarrierAccount(brandToken, addressToken)

        with(result) {
            assertThat(this!!.brandToken).isEqualTo(brandToken)
            assertThat(this.addressToken).isEqualTo(addressToken)
            assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
            assertThat(this.termsState).isEqualTo(UpsDapTermsState.PENDING)
        }
    }

    @Test
    fun `acceptTermsForBrandShippingAddressCarrierAccount sets termsState to ACCEPTED`() {
        val carrierAccountId = service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId

        val result = service.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        with(result) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.addressToken).isEqualTo(addressToken)
            assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
            assertThat(this.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
        }
    }

    @Test
    fun `declineTermsForBrandShippingAddressCarrierAccount sets termsState to DECLINED`() {
        val carrierAccountId = service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        ).carrierAccountId

        val result = service.declineTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        with(result) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.addressToken).isEqualTo(addressToken)
            assertThat(this.carrierAccountId).isEqualTo(carrierAccountId)
            assertThat(this.termsState).isEqualTo(UpsDapTermsState.DECLINED)
        }
    }

    @Test
    fun `acceptTerms and declineTerms can toggle termsState`() {
        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        // Accept terms
        val accepted = service.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )
        assertThat(accepted.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)

        // Decline terms
        val declined = service.declineTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )
        assertThat(declined.termsState).isEqualTo(UpsDapTermsState.DECLINED)

        // Accept again
        val acceptedAgain = service.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )
        assertThat(acceptedAgain.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
    }

    @Test
    fun `acceptTermsForBrandShippingAddressCarrierAccount throws when carrier account does not exist`() {
        assertThatThrownBy {
            service.acceptTermsForBrandShippingAddressCarrierAccount(
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `declineTermsForBrandShippingAddressCarrierAccount throws when carrier account does not exist`() {
        assertThatThrownBy {
            service.declineTermsForBrandShippingAddressCarrierAccount(
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `different brand and address combinations are stored independently`() {
        val anotherAddressToken = shippingAddressSeeder.create()
        val anotherBrandToken = shippingBrandSeeder.create()

        val carrierAccountId1 = service.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName).carrierAccountId
        val carrierAccountId2 = service.createCarrierAccount(brandToken, anotherAddressToken, brandEmailAddress, userFullName).carrierAccountId
        val carrierAccountId3 = service.createCarrierAccount(anotherBrandToken, addressToken, brandEmailAddress, userFullName).carrierAccountId

        val result1 = service.getCarrierAccount(brandToken, addressToken)
        val result2 = service.getCarrierAccount(brandToken, anotherAddressToken)
        val result3 = service.getCarrierAccount(anotherBrandToken, addressToken)

        assertThat(result1!!.carrierAccountId).isEqualTo(carrierAccountId1)
        assertThat(result2!!.carrierAccountId).isEqualTo(carrierAccountId2)
        assertThat(result3!!.carrierAccountId).isEqualTo(carrierAccountId3)

        val result4 = service.getCarrierAccount(anotherBrandToken, anotherAddressToken)
        assertThat(result4).isNull()
    }

    @Test
    fun `isUpsDapCarrier returns false when carrier is not UPS`() {
        val shippingRate = ShippingRate(carrierName = "FedEx", serviceName = "Ground")

        // Should not throw even though carrier account doesn't exist
        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = fromAddress,
            toAddress = toAddress,
            shippingRate = shippingRate,
        )

        assertThat(response).isFalse()
    }

    @Test
    fun `isUpsDapCarrier returns false when shipping rate is null`() {
        // Should not throw
        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = fromAddress,
            toAddress = toAddress,
            shippingRate = null,
        )

        assertThat(response).isFalse()
    }

    @Test
    fun `isUpsDapCarrier returns false when from address is not USA`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        // Should not throw even though carrier account doesn't exist
        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = canadaAddress,
            toAddress = toAddress,
            shippingRate = shippingRate,
        )

        assertThat(response).isFalse()
    }

    @Test
    fun `isUpsDapCarrier returns false when to address is not USA`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        // Should not throw even though carrier account doesn't exist
        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = fromAddress,
            toAddress = canadaAddress,
            shippingRate = shippingRate,
        )

        assertThat(response).isFalse()
    }

    @Test
    fun `isUpsDapCarrier succeeds for USA to international when international UPS DAP is enabled`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, true)
        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )
        service.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = fromAddress,
            toAddress = canadaAddress,
            shippingRate = shippingRate,
        )

        assertThat(response).isTrue()
    }

    @Test
    fun `isUpsDapCarrier throws when from address token is null`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        assertThatThrownBy {
            service.isUpsDapCarrier(
                brandToken = brandToken,
                fromAddress = fromAddress.copy(token = null),
                toAddress = toAddress,
                shippingRate = shippingRate,
            )
        }.isBadRequest("From address token is required for UPS carrier account validation")
    }

    @Test
    fun `isUpsDapCarrier throws when carrier account does not exist for UPS US to US`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        assertThatThrownBy {
            service.isUpsDapCarrier(
                brandToken = brandToken,
                fromAddress = fromAddress,
                toAddress = toAddress,
                shippingRate = shippingRate,
            )
        }.isBadRequest("UPS carrier account not found for brand and address")
    }

    @Test
    fun `isUpsDapCarrier throws when terms state is PENDING for UPS US to US`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        assertThatThrownBy {
            service.isUpsDapCarrier(
                brandToken = brandToken,
                fromAddress = fromAddress,
                toAddress = toAddress,
                shippingRate = shippingRate,
            )
        }.isBadRequest("UPS terms must be accepted before purchasing shipping labels. Current state: PENDING")
    }

    @Test
    fun `isUpsDapCarrier throws when terms state is DECLINED for UPS US to US`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        service.declineTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        assertThatThrownBy {
            service.isUpsDapCarrier(
                brandToken = brandToken,
                fromAddress = fromAddress,
                toAddress = toAddress,
                shippingRate = shippingRate,
            )
        }.isBadRequest("UPS terms must be accepted before purchasing shipping labels. Current state: DECLINED")
    }

    @Test
    fun `isUpsDapCarrier succeeds when terms state is ACCEPTED for UPS US to US`() {
        val shippingRate = ShippingRate(carrierName = "UPSDAPPLATFORM", serviceName = "Ground")

        service.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        service.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        // Should not throw any exception
        val response = service.isUpsDapCarrier(
            brandToken = brandToken,
            fromAddress = fromAddress,
            toAddress = toAddress,
            shippingRate = shippingRate,
        )

        assertThat(response).isTrue()
    }
}

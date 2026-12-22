package com.faire.shipments

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.rates.BuySwfRateResult
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.test.RunJobs
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PARCEL = Parcel(
    dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
    weight = Weight(weightValue = 5.0, weightUnit = MassUnit.OUNCES),
)
private const val UPS_DAP_GROUND_SAVER_EASYPOST = "UPSGroundsaverGreaterThan1lb"
private const val BRAND_EMAIL = "brand@example.com"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class EasyPostClientUpsDapTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    private lateinit var brandOrderToken: Token<BRAND_ORDER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandEmailAddress: String
    private lateinit var userFullName: String
    private lateinit var defaultShippingAddress: Address
    private lateinit var originAddressToken: Token<ADDRESS>
    private lateinit var destinationAddressToken: Token<ADDRESS>

    @BeforeEach
    fun setup() {
        brandToken = Token.generate()
        brandOrderToken = Token.generate()
        originAddressToken = Token.generate()
        destinationAddressToken = Token.generate()
        brandEmailAddress = BRAND_EMAIL
        userFullName = "Test Brand"
        defaultShippingAddress = USA_ADDRESS.copy(token = originAddressToken.id)

        shippingBrandSeeder.create(token = brandToken)
        shippingAddressSeeder.create(originAddressToken)
        shippingAddressSeeder.create(destinationAddressToken)

        // Setup available rates for UPS DAP and FedEx (in-memory fake config, must stay in @Before)
        easyPostServiceApi.availableRateBuilders = mapOf(
            "UPSDAPPLATFORM" to EasyPostRate(
                carrier = "UPSDAPPLATFORM",
                service = "Ground",
                rate = "12.0",
                retail_rate = "12.0",
                list_rate = "12.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ups_dap_carrier_account_id",
                id = "UPSDAPPLATFORM",
            ),
            "FEDEX" to EasyPostRate(
                carrier = "FEDEX",
                service = "FEDEX_GROUND",
                rate = "10.0",
                retail_rate = "10.0",
                list_rate = "10.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "fedex_carrier_account_id",
                id = "FEDEX",
            ),
        )
    }

    @Test
    @RunJobs
    fun `should successfully buy UPS label when UPS DAP account is ACCEPTED`() {
        val addressToken = defaultShippingAddress.token!!.toToken<ADDRESS>()

        // Create and accept UPS DAP carrier account
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        // Get shipping rates
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find UPS rate
        val upsRate = shippingRatesResponse.rates.first { it.carrierName == "UPSDAPPLATFORM" }

        // Buy UPS shipping label
        val response = buyShipWithFaireShippingRate(
            brandOrderToken = brandOrderToken.id,
            rate = upsRate,
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Verify the purchase was successful
        assertThat(response.purchasedParcels).isNotEmpty()
        assertThat(response.purchasedParcels.first().trackingCode).isNotNull()
        assertThat(response.carrier).isEqualTo("UPSDAPPLATFORM")

        // Verify buyOrder was called (label was bought)
        assertThat(easyPostServiceApi.boughtShipments).isNotEmpty()
        val boughtShipment = easyPostServiceApi.boughtShipments.last().first
        assertThat(boughtShipment.selected_rate?.carrier).isEqualTo("UPSDAPPLATFORM")
    }

    @Test
    @RunJobs
    fun `should expose UPS DAP Ground Saver service id and buy with EasyPost service id`() {
        easyPostServiceApi.availableRateBuilders = mapOf(
            "UPSDAPPLATFORM_GROUND_SAVER" to EasyPostRate(
                carrier = "UPSDAPPLATFORM",
                service = UPS_DAP_GROUND_SAVER_EASYPOST,
                rate = "12.0",
                retail_rate = "12.0",
                list_rate = "12.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ups_dap_carrier_account_id",
                id = "UPSDAPPLATFORM_GROUND_SAVER",
            ),
        )

        val addressToken = defaultShippingAddress.token!!.toToken<ADDRESS>()
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        val groundSaverRate = shippingRatesResponse.rates.single {
            it.carrierName == "UPSDAPPLATFORM" && it.serviceName == UPS_DAP_GROUND_SAVER_EASYPOST
        }

        val response = buyShipWithFaireShippingRate(
            brandOrderToken = brandOrderToken.id,
            rate = groundSaverRate,
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        assertThat(response.purchasedParcels).isNotEmpty()
        assertThat(response.purchasedParcels.first().trackingCode).isNotNull()
        assertThat(response.carrier).isEqualTo("UPSDAPPLATFORM")
        assertThat(response.service).isEqualTo(UPS_DAP_GROUND_SAVER_EASYPOST)

        assertThat(easyPostServiceApi.boughtShipments).isNotEmpty()
        val boughtShipment = easyPostServiceApi.boughtShipments.last().first
        assertThat(boughtShipment.selected_rate?.carrier).isEqualTo("UPSDAPPLATFORM")
        assertThat(boughtShipment.selected_rate?.service).isEqualTo(UPS_DAP_GROUND_SAVER_EASYPOST)
    }

    @Test
    @RunJobs
    fun `should successfully buy UPS label when UPS DAP is disabled`() {
        // Disable UPS DAP setting
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        // Setup available rates for UPS DAP and FedEx
        easyPostServiceApi.availableRateBuilders = mapOf(
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "Ground",
                rate = "12.0",
                retail_rate = "12.0",
                list_rate = "12.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ups_carrier_account_id",
                id = "UPS",
            ),
            "FEDEX" to EasyPostRate(
                carrier = "FEDEX",
                service = "FEDEX_GROUND",
                rate = "10.0",
                retail_rate = "10.0",
                list_rate = "10.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "fedex_carrier_account_id",
                id = "FEDEX",
            ),
        )

        // Get shipping rates
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find UPS rate
        val upsRate = shippingRatesResponse.rates.first { it.carrierName == "UPS" }

        // Buy UPS shipping label
        val response = buyShipWithFaireShippingRate(
            brandOrderToken = brandOrderToken.id,
            rate = upsRate,
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Verify the purchase was successful
        assertThat(response.purchasedParcels).isNotEmpty()
        assertThat(response.purchasedParcels.first().trackingCode).isNotNull()
        assertThat(response.carrier).isEqualTo("UPS")

        // Verify buyOrder was called (label was bought)
        assertThat(easyPostServiceApi.boughtShipments).isNotEmpty()
        val boughtShipment = easyPostServiceApi.boughtShipments.last().first
        assertThat(boughtShipment.selected_rate?.carrier).isEqualTo("UPS")
    }

    @Test
    @RunJobs
    fun `should fail to buy UPS label when UPS DAP account is PENDING`() {
        // Enable UPS DAP setting
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val addressToken = defaultShippingAddress.token!!.toToken<ADDRESS>()

        // Create carrier account but DO NOT accept terms (leaving it in PENDING state)
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)

        // Get shipping rates (using USA addresses for both sender and recipient)
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find UPS rate
        val upsRate = shippingRatesResponse.rates.first { it.carrierName == "UPSDAPPLATFORM" }

        // Try to buy UPS shipping label - should fail (validation only applies to US->US shipments)
        assertThatThrownBy {
            buyShipWithFaireShippingRate(
                brandOrderToken = brandOrderToken.id,
                rate = upsRate,
                senderAddress = defaultShippingAddress,
                recipientAddress = USA_ADDRESS,
            )
        }.isBadRequest("UPS terms must be accepted before purchasing shipping labels. Current state: PENDING")
    }

    @Test
    @RunJobs
    fun `should fail to buy UPS label when UPS DAP account is DECLINED`() {
        // Enable UPS DAP setting
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val addressToken = defaultShippingAddress.token!!.toToken<ADDRESS>()

        // Create and decline UPS DAP carrier account
        upsDapCarrierAccountService.createCarrierAccount(brandToken, addressToken, brandEmailAddress, userFullName)

        // Get shipping rates (using USA addresses for both sender and recipient)
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find UPS rate
        val upsRate = shippingRatesResponse.rates.first { it.carrierName == "UPSDAPPLATFORM" }
        upsDapCarrierAccountService.declineTermsForBrandShippingAddressCarrierAccount(brandToken, addressToken)

        // Try to buy UPS shipping label - should fail (validation only applies to US->US shipments)
        assertThatThrownBy {
            buyShipWithFaireShippingRate(
                brandOrderToken = brandOrderToken.id,
                rate = upsRate,
                senderAddress = defaultShippingAddress,
                recipientAddress = USA_ADDRESS,
            )
        }.isBadRequest("UPS terms must be accepted before purchasing shipping labels. Current state: DECLINED")
    }

    @Test
    @RunJobs
    fun `should successfully buy FedEx label when UPS DAP is enabled`() {
        // Get shipping rates
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find FedEx rate
        val fedExRate = shippingRatesResponse.rates.first { it.carrierName == "FEDEX" }

        // Buy FedEx shipping label
        val response = buyShipWithFaireShippingRate(
            brandOrderToken = brandOrderToken.id,
            rate = fedExRate,
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Verify the purchase was successful
        assertThat(response.purchasedParcels).isNotEmpty()
        assertThat(response.purchasedParcels.first().trackingCode).isNotNull()
        assertThat(response.carrier).isEqualTo("FEDEX")

        // Verify buyOrder was called (label was bought)
        assertThat(easyPostServiceApi.boughtShipments).isNotEmpty()
        val boughtShipment = easyPostServiceApi.boughtShipments.last().first
        assertThat(boughtShipment.selected_rate?.carrier).isEqualTo("FEDEX")
    }

    @Test
    @RunJobs
    fun `should successfully buy FedEx label when UPS DAP is disabled`() {
        // Disable UPS DAP setting (but buying FedEx, so shouldn't matter)
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        // Get shipping rates
        val shippingRatesResponse = getShipWithFaireShippingRates(
            brandOrderToken = brandOrderToken.id,
            parcels = listOf(PARCEL),
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Find FedEx rate
        val fedExRate = shippingRatesResponse.rates.first { it.carrierName == "FEDEX" }

        // Buy FedEx shipping label
        val response = buyShipWithFaireShippingRate(
            brandOrderToken = brandOrderToken.id,
            rate = fedExRate,
            senderAddress = defaultShippingAddress,
            recipientAddress = USA_ADDRESS,
        )

        // Verify the purchase was successful
        assertThat(response.purchasedParcels).isNotEmpty()
        assertThat(response.purchasedParcels.first().trackingCode).isNotNull()
        assertThat(response.carrier).isEqualTo("FEDEX")

        // Verify buyOrder was called (label was bought)
        assertThat(easyPostServiceApi.boughtShipments).isNotEmpty()
        val boughtShipment = easyPostServiceApi.boughtShipments.last().first
        assertThat(boughtShipment.selected_rate?.carrier).isEqualTo("FEDEX")
    }

    private fun getShipWithFaireShippingRates(
        brandOrderToken: String,
        parcels: List<Parcel>,
        senderAddress: Address,
        recipientAddress: Address,
    ): GetShipWithFaireShippingRatesResponse = shipWithFaireTestHelper.getShipWithFaireShippingRates(
        brandToken = brandToken,
        parcels = parcels,
        senderAddress = senderAddress,
        recipientAddress = recipientAddress,
        externalReference = brandOrderToken,
        contactEmail = brandEmailAddress,
        contactName = userFullName,
    )

    private fun buyShipWithFaireShippingRate(
        brandOrderToken: String,
        rate: ShippingRate,
        senderAddress: Address,
        recipientAddress: Address,
    ): BuySwfRateResult = shipWithFaireTestHelper.buyShipWithFaireShippingRate(
        brandToken = brandToken,
        rate = rate,
        originAddressToken = senderAddress.token!!.toToken(),
        destinationAddressToken = recipientAddress.token?.toToken() ?: destinationAddressToken,
        primaryBrandOrderToken = brandOrderToken.toToken<BRAND_ORDER>(),
    )
}

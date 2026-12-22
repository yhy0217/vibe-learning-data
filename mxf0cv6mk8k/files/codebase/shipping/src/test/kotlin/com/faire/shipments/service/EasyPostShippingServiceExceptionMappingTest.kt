package com.faire.shipments.service

import com.faire.address.AddressFixtures.ITALY_ADDRESS_MILAN
import com.faire.address.AddressFixtures.SPAIN_ADDRESS
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.EasyPostSetting
import com.faire.settings.FakeSettings
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostEndShipperIdResolver
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.eclipse.jetty.http.HttpStatus
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.io.InterruptedIOException

private const val EASYPOST_ORDER_ID = "order_123"
private const val SERVICE_NAME = "Ground"
private const val CARRIER_NAME = "UPS"
private const val DEBUG_MESSAGE = "easyPostCode=SHIPMENT.POSTAGE.FAILURE; easyPostMessage=Rate mismatch during purchase"
private const val VENDOR_CARRIER_ACCOUNT_ID = "ca_123"

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingServiceExceptionMappingTest {
    private val brandToken = Token.generate<BRAND>()
    private val easyPostClient: EasyPostShippingClient = mockk()
    private val settings = FakeSettings.create(definitions = setOf(EasyPostSetting))
    private val service = EasyPostShippingService(
        shipWithFaireService = mockk<ShipWithFaireService>(),
        easyPostClient = easyPostClient,
        settings = settings,
        transactor = mockk<Transactor>(),
        dbEasyPostEndShipperFactory = mockk<DbEasyPostEndShipper.Factory>(),
        easyPostEndShipperIdResolver = mockk<EasyPostEndShipperIdResolver>(),
        gson = Gson(),
        stringTranslator = NoopStringTranslator(),
        transliterationService = mockk(relaxed = true),
    )

    @Test
    fun `buy shipping rate maps EasyPost exception to shipping service exception`() {
        val easyPostException = stubBuyOrderFailure(EasyPostShipmentServiceException.Type.RATE_MISMATCH)

        assertThatThrownBy {
            service.buyShippingRate(buyShippingRateData(), brandToken)
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                with(exception) {
                    assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_REFETCH_RATES)
                    assertThat(localizedMessage).isEqualTo(easyPostException.localizedMessage)
                    assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
                }
            }
    }

    @Test
    fun `buy shipping rate maps EasyPost display message exception`() {
        val easyPostException = stubBuyOrderFailure(EasyPostShipmentServiceException.Type.UNKNOWN)

        assertThatThrownBy {
            service.buyShippingRate(buyShippingRateData(), brandToken)
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                with(exception) {
                    assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
                    assertThat(localizedMessage).isEqualTo(easyPostException.localizedMessage)
                    assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
                    assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
                }
            }
    }

    @Test
    fun `buy shipping rate maps timeout to shipping service exception`() {
        every {
            easyPostClient.buyOrder(
                easyPostOrderId = EASYPOST_ORDER_ID,
                service = SERVICE_NAME,
                carrier = CARRIER_NAME,
                userType = EasyPostUserType.PARENT_USER,
                brandToken = brandToken,
            )
        } throws InterruptedIOException("timeout")

        assertThatThrownBy {
            service.buyShippingRate(buyShippingRateData(), brandToken)
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                with(exception) {
                    assertThat(type).isEqualTo(ShippingServiceException.Type.BUY_LABEL_TIMEOUT)
                    assertThat(localizedMessage?.localizationKey)
                        .isEqualTo(ShippingServiceException.Type.BUY_LABEL_TIMEOUT.localizationKey)
                    assertThat(debugMessage).isEqualTo("timeout")
                }
            }
    }

    @Test
    fun `get shipping rates maps EasyPost exception to shipping service exception`() {
        val easyPostException = EasyPostShipmentServiceException(
            type = EasyPostShipmentServiceException.Type.UNKNOWN,
            debugMessage = DEBUG_MESSAGE,
            httpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )
        every {
            easyPostClient.createOrder(any(), brandToken)
        } throws easyPostException

        assertThatThrownBy {
            service.getShippingRates(
                validatedAddresses = validatedAddresses(),
                customsItemData = listOf(),
                parcels = listOf(parcel()),
                brandCurrency = CurrencyUnit.USD,
                invoiceNumber = null,
                isReturn = false,
                shippingPreferences = ShippingPreferences(),
                containsAlcohol = false,
                brandToken = brandToken,
                carriers = listOf(shipWithFaireCarrierAccount()),
                dtfsBillingAccount = null,
                orderContext = orderShippingContext(),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                with(exception) {
                    assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
                    assertThat(localizedMessage).isEqualTo(easyPostException.localizedMessage)
                    assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
                    assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
                }
            }
    }

    private fun stubBuyOrderFailure(type: EasyPostShipmentServiceException.Type): EasyPostShipmentServiceException {
        val exception = EasyPostShipmentServiceException(
            type = type,
            debugMessage = DEBUG_MESSAGE,
            httpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )
        every {
            easyPostClient.buyOrder(
                easyPostOrderId = EASYPOST_ORDER_ID,
                service = SERVICE_NAME,
                carrier = CARRIER_NAME,
                userType = EasyPostUserType.PARENT_USER,
                brandToken = brandToken,
            )
        } throws exception
        return exception
    }

    private fun buyShippingRateData(): BuyShippingRateData {
        return BuyShippingRateData(
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = EASYPOST_ORDER_ID,
            apiVendorParcelId = null,
            apiVendorRateId = null,
            serviceName = SERVICE_NAME,
            carrierName = CARRIER_NAME,
            shippingAndHandlingCost = null,
            userType = EasyPostUserType.PARENT_USER,
        )
    }

    private fun validatedAddresses(): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = ExpandedAddress(
                address = ITALY_ADDRESS_MILAN,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
            toAddress = ExpandedAddress(
                address = SPAIN_ADDRESS,
                company = "Faire",
                email = null,
                phoneNumber = null,
            ),
        )
    }

    private fun parcel(): Parcel {
        return Parcel(
            dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
            weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
        )
    }

    private fun shipWithFaireCarrierAccount(): ShipWithFaireCarrierAccount {
        return ShipWithFaireCarrierAccount(
            vendor = ShippingApiVendor.EASYPOST,
            vendorCarrierAccountId = VENDOR_CARRIER_ACCOUNT_ID,
            carrier = ShipmentCarrier.UPS.easyPostName,
        )
    }

    private fun orderShippingContext(): OrderShippingContext {
        return OrderShippingContext(
            externalReference = "external_reference",
            currency = CurrencyUnit.USD,
            shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
            receiverInformation = ShipmentReceiverInformation(userIdentifier = "r_test", emailAddress = null),
        )
    }
}

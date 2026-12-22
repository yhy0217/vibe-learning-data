package com.faire.shipments.service

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.email.EmailAddress
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostShipment.Options.DeliveryConfirmation
import com.faire.proto.easypost.EasyPostShipment.Options.DutyPayment
import com.faire.proto.easypost.EasyPostShipment.Options.Incoterms.DAP
import com.faire.proto.easypost.EasyPostShipment.Options.Incoterms.DDU
import com.faire.proto.easypost.EasyPostShipment.Options.Notification
import com.faire.proto.easypost.EasyPostTaxIdentifier.Entity.RECEIVER
import com.faire.proto.easypost.EasyPostTaxIdentifier.Entity.SENDER
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.CarrierService
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DtfBillingAccount
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.ENABLED_EASYPOST_TAX_ID_TYPES_221110
import com.faire.shipments.ShipmentCarrier.DHL_EXPRESS
import com.faire.shipments.ShipmentCarrier.FEDEX
import com.faire.shipments.ShipmentCarrier.UPS_SUREPOST
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.ShippingServiceException.Type
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateOrder.Companion.OPTION_DELIVERY_CONFIRMATION
import com.faire.shipments.shipping_rates.data.ShippingRateOrder.Companion.OPTION_INCOTERM
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostCarrierOptions.DEFAULT_CARRIER_OPTIONS
import com.faire.vendor.easypost.EasyPostEndShipperIdResolver
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.api.EasyPostShippingClient.Companion.EASYPOST_COMMERCIAL_INVOICE_LETTERHEAD
import com.faire.vendor.easypost.api.EasyPostShippingClient.Companion.EASYPOST_COMMERCIAL_INVOICE_SIGNATURE
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit
import java.io.InterruptedIOException

private val logger = Logger.getLogger(ProductArea.SHIPPING)
private val apiVendor: ShippingApiVendor = ShippingApiVendor.EASYPOST
private val EASYPOST_FAIRE_TO_EMAIL = "shipping-notifications@faire.com"

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingService @Inject constructor(
    private val shipWithFaireService: ShipWithFaireService,
    private val easyPostClient: EasyPostShippingClient,
    private val settings: Settings,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbEasyPostEndShipperFactory: DbEasyPostEndShipper.Factory,
    private val easyPostEndShipperIdResolver: EasyPostEndShipperIdResolver,
    private val gson: Gson,
    private val stringTranslator: StringTranslator,
    private val transliterationService: TransliterationService,
) : ShippingRateService {
    override fun getShippingRates(
        validatedAddresses: ValidatedAddresses,
        customsItemData: List<CustomsItemData>,
        parcels: List<Parcel>,
        brandCurrency: CurrencyUnit,
        invoiceNumber: String?,
        isReturn: Boolean,
        shippingPreferences: ShippingPreferences,
        containsAlcohol: Boolean,
        brandToken: Token<BRAND>,
        carriers: List<ShipWithFaireCarrierAccount>?,
        dtfsBillingAccount: DtfBillingAccount?,
        orderContext: OrderShippingContext,
        userType: EasyPostUserType,
    ): ShippingRateResultData {
        val fromAddress = validatedAddresses.fromAddress
        val toAddress = validatedAddresses.toAddress

        val shipWithFaireCarrierAccounts = carriers ?: shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = apiVendor,
            fromAddressToken = fromAddress.address.token?.toToken(),
            fromCountry = fromAddress.countryCode,
            toCountry = toAddress.countryCode,
            parcels = parcels,
        )
        val isDhlExpressAvailable = shipWithFaireCarrierAccounts.any { it.carrier == DHL_EXPRESS.easyPostName }
        // Previously named isSurePostAvailable (UPS SurePost).
        val isUpsGroundSaverAvailable = shipWithFaireCarrierAccounts.any { it.carrier == UPS_SUREPOST.easyPostName }
        val isFedExAvailable = shipWithFaireCarrierAccounts.any {
            it.carrier.equals(FEDEX.easyPostName, ignoreCase = true)
        }
        val easyPostCarrierAccounts = shipWithFaireCarrierAccounts.map { it.toEasyPostCarrierAccount() }
        logger.info(
            "carrier accounts: ${easyPostCarrierAccounts.map { it.id }} " +
                "and carrier names: ${shipWithFaireCarrierAccounts.map { it.carrier }}",
        )
        val retailerOwnerEmail = orderContext.receiverInformation.emailAddress

        val shipments = getEasyPostShipments(
            parcels = parcels,
            customsItemData = customsItemData,
            toAddress = toAddress,
            fromAddress = fromAddress,
            shippingPreferences = shippingPreferences,
            includeLicenseNumber = true,
            includeFederalTaxId = false,
            brandCurrency = brandCurrency,
            invoiceNumber = invoiceNumber,
            containsAlcohol = containsAlcohol,
            endShipperId = getEasyPostEndShipperId(brandToken, fromAddress),
            contentDescription = orderContext.contentDescription,
            retailerOwnerEmail = retailerOwnerEmail,
            isDhlExpressAvailable = isDhlExpressAvailable,
            isUpsGroundSaverAvailable = isUpsGroundSaverAvailable,
            isFedExAvailable = isFedExAvailable,
            dtfsBillingAccount = dtfsBillingAccount,
        )

        val createOrderRequest = EasyPostCreateOrderRequest(
            reference = orderContext.externalReference,
            order = EasyPostOrder(
                fromAddress = fromAddress.toEasyPostAddress(
                    settings,
                    isDhlExpressAvailable = isDhlExpressAvailable,
                    includeTaxId = false,
                    transliterationService = transliterationService,
                ),
                toAddress = toAddress.toEasyPostAddress(
                    settings,
                    isDhlExpressAvailable = isDhlExpressAvailable,
                    includeTaxId = true,
                    transliterationService = transliterationService,
                    retailerOwnerEmail = retailerOwnerEmail,
                ),
                isReturn = isReturn,
                shipments = shipments,
                carrierAccounts = easyPostCarrierAccounts,
            ),
            userType = userType,
        )
        logger.info("easyPostCreateOrderRequest: ${gson.toJson(createOrderRequest.redactForLogging())}")

        val easyPostOrder = try {
            easyPostClient.createOrder(createOrderRequest, brandToken)
        } catch (e: EasyPostShipmentServiceException) {
            throw EasyPostToShippingExceptionMapper.toShippingServiceException(e)
        }
        logger.info("easyPostCreateOrderResponse: ${gson.toJson(easyPostOrder.redactForLogging())}")

        return easyPostOrder.toShippingRateResult()
    }

    override fun buyShippingRate(
        buyShippingRateData: BuyShippingRateData,
        brandToken: Token<BRAND>,
    ): ShippingRateOrder {
        if (buyShippingRateData.apiVendor != apiVendor) {
            throw ShippingServiceException(Type.INCORRECT_API_VENDOR)
        }
        if (buyShippingRateData.apiVendorOrderId == null) {
            throw ShippingServiceException(Type.ORDER_ID_NOT_FOUND)
        }
        if (isServiceBlacklisted(buyShippingRateData.carrierName, buyShippingRateData.serviceName)) {
            throw ShippingServiceException(Type.SERVICE_NOT_AVAILABLE)
        }
        val easyPostOrder = try {
            easyPostClient.buyOrder(
                easyPostOrderId = buyShippingRateData.apiVendorOrderId!!,
                service = buyShippingRateData.serviceName,
                carrier = buyShippingRateData.carrierName,
                userType = buyShippingRateData.userType,
                brandToken = brandToken,
            )
        } catch (e: EasyPostShipmentServiceException) {
            throw EasyPostToShippingExceptionMapper.toShippingServiceException(e)
        } catch (e: InterruptedIOException) {
            throw ShippingServiceException(
                type = Type.BUY_LABEL_TIMEOUT,
                cause = e,
                localizedMessage = Type.BUY_LABEL_TIMEOUT.localizedMessage(),
                debugMessage = e.message,
            )
        }
        logger.info("Purchased easyPostOrder: ${gson.toJson(easyPostOrder.redactForLogging())}")
        val carrier = easyPostOrder.shipments.first().selected_rate!!.carrier!!
        val service = easyPostOrder.shipments.first().selected_rate!!.service!!

        // If order uses DHL multi-parcel rate we assign other packages 0 rate in the same currency.
        val multiParcel = easyPostOrder.shipments.first { it.selected_rate != null }

        val shippableParcels = easyPostOrder.shipments.map { it.toShippableParcel(multiParcel) }
        val easyPostOption = easyPostOrder.shipments.map { it.options }.firstOrNull()
        return ShippingRateOrder(
            apiVendor = apiVendor,
            apiVendorOrderId = easyPostOrder.id!!,
            carrier = carrier,
            service = service,
            shippableParcels = shippableParcels,
            shippingAndHandlingCost = buyShippingRateData.shippingAndHandlingCost,
            options = mapOf(
                OPTION_INCOTERM to easyPostOption?.incoterm?.toString(),
                OPTION_DELIVERY_CONFIRMATION to easyPostOption?.delivery_confirmation?.toString(),
            ),
        )
    }

    private fun isServiceBlacklisted(carrierName: String, serviceName: String): Boolean {
        return BLACKLISTED_SERVICES.any { it.serviceName == serviceName && it.carrierName == carrierName }
    }

    // TODO(TimS): Move this into its own class to get rid of @VisibleForTesting.
    @VisibleForTesting
    fun getEasyPostShipments(
        parcels: List<Parcel>,
        customsItemData: List<CustomsItemData>,
        toAddress: ExpandedAddress,
        fromAddress: ExpandedAddress,
        shippingPreferences: ShippingPreferences,
        includeLicenseNumber: Boolean,
        includeFederalTaxId: Boolean,
        brandCurrency: CurrencyUnit,
        invoiceNumber: String?,
        containsAlcohol: Boolean = false,
        endShipperId: String?,
        contentDescription: String?,
        retailerOwnerEmail: EmailAddress?,
        isDhlExpressAvailable: Boolean,
        isUpsGroundSaverAvailable: Boolean,
        isFedExAvailable: Boolean,
        dtfsBillingAccount: DtfBillingAccount?,
    ): List<EasyPostShipment> {
        if (parcels.isEmpty()) return listOf()
        val trimmedContentDescription = contentDescription?.take(CONTENT_DESCRIPTION_CHARACTER_LIMIT)

        val customsInfo = EasyPostCustomsInfoBuilder.build(
            customsItemData = customsItemData,
            fromAddress = fromAddress,
            toAddress = toAddress,
            contentsExplanation = trimmedContentDescription,
            currencyCode = brandCurrency.code,
            isFedExAvailable = isFedExAvailable,
            firstParcelWeight = parcels.first().weight,
        )
        // ADULT_SIGNATURE is strictly required for alcohol shipments, but not needed otherwise
        val deliveryConfirmation = if (containsAlcohol) {
            DeliveryConfirmation.ADULT_SIGNATURE
        } else {
            DeliveryConfirmation.SIGNATURE.takeIf { shippingPreferences.signatureRequired }
        }

        val labelOptions = resolveLabelOptions(
            shippingPreferences = shippingPreferences,
            isDhlExpressAvailable = isDhlExpressAvailable,
            isUpsGroundSaverAvailable = isUpsGroundSaverAvailable,
        )

        val incoterm = when {
            fromAddress.countryCode == Country.GBR.iso3166alpha3 &&
                toAddress.countryCode == Country.GBR.iso3166alpha3 -> DAP
            else -> DDU
        }

        val sendDtfsBillingAccountAsDutyPaymentAccount = dtfsBillingAccount?.carrier == DHL_EXPRESS

        var easyPostOptions = EasyPostShipment.Options(
            delivery_confirmation = deliveryConfirmation,
            incoterm = incoterm,
            license_number = if (includeLicenseNumber) toAddress.eori else null,
            import_federal_tax_id = if (includeFederalTaxId) toAddress.vat else null,
            label_format = labelOptions.format,
            label_size = labelOptions.size,
            currency = brandCurrency.code,
            invoice_number = invoiceNumber,
            // UPS does not print the invoice_number on the label, so we use print_custom_2 to display it.
            // This does mean that it will be displayed twice on USPS labels.
            print_custom_2 = stringTranslator.get(
                key = "shipping.easy_post.order_number_prefix",
                invoiceNumber ?: "Unknown",
            ),
            commercial_invoice_signature = EASYPOST_COMMERCIAL_INVOICE_SIGNATURE,
            commercial_invoice_letterhead = EASYPOST_COMMERCIAL_INVOICE_LETTERHEAD,
            end_shipper_id = endShipperId,
            alcohol = containsAlcohol,
            print_custom_1 = toAddress.displayEORI, // display EORI for FedEx commercial invoice
            content_description = trimmedContentDescription.takeIf {
                EasyPostCustomsInfoBuilder.isIntraEu(fromAddress, toAddress)
            },
            duty_payment = dtfsBillingAccount?.takeUnless { sendDtfsBillingAccountAsDutyPaymentAccount }?.toDutyPayment(),
            duty_payment_account = dtfsBillingAccount?.accountNumber?.takeIf { sendDtfsBillingAccountAsDutyPaymentAccount },
            carrier_options = DEFAULT_CARRIER_OPTIONS,
        )

        val retailerNotificationEmail = retailerOwnerEmail?.let { email ->
            Notification(
                method = "EMAIL",
                destination = email.emailAddress,
            )
        }

        val shouldNotifyFaireCarrierEmail = shouldNotifyFaireCarrierEmail(fromAddress, toAddress)
        if (shouldNotifyFaireCarrierEmail) {
            // use notifications field to send multiple emails
            val faireEmailNotification = Notification(
                method = "EMAIL",
                destination = EASYPOST_FAIRE_TO_EMAIL,
            )
            val carrierEmailAddresses = listOfNotNull(faireEmailNotification, retailerNotificationEmail)
            easyPostOptions = easyPostOptions.copy(notifications = carrierEmailAddresses)
        } else if (retailerOwnerEmail?.emailAddress != null) {
            // carrier_notification_email is an undocumented field in the EasyPost API.
            // It was recommended to us to leave the field empty rather than setting null.
            easyPostOptions = easyPostOptions.copy(carrier_notification_email = retailerOwnerEmail.emailAddress)
        }

        val enabledTaxIdTypes = settings.get(
            Country.fromIsoCode(fromAddress.countryCode)!!,
            ENABLED_EASYPOST_TAX_ID_TYPES_221110,
        )

        val taxIdentifiers = fromAddress.getTaxIdentifiers(SENDER, enabledTaxIdTypes) +
            toAddress.getTaxIdentifiers(RECEIVER, enabledTaxIdTypes)

        return parcels.mapIndexed { index, parcel ->
            val easyPostParcel = parcel.toEasyPostParcel()
            val reference = parcel.vendorReference
            EasyPostShipment(
                parcel = easyPostParcel,
                reference = reference,
                // Only attach customs info to the first shipment / parcel.
                customs_info = if (index == 0) customsInfo else null,
                options = easyPostOptions,
                tax_identifiers = taxIdentifiers,
            )
        }
    }

    /**
     * Picks the EasyPost `label_format` and `label_size` for a create-order request, which apply to every carrier in
     * it. A size is only ever sent together with PDF.
     *
     * With the brand's `ENABLE_SWF_PDF_LABELS_260902` flag on (signalled by [ShippingPreferences.labelFormat] being
     * PDF) the format is PDF, unless a UPS Ground Saver (EasyPost carrier UPSSurePost) account is among the request's
     * carrier accounts, in which case it is PNG for the whole request: UPS Ground Saver returns no PDF on buy, and it
     * is US-origin domestic only per `SHIP_WITH_FAIRE_CARRIER_ACCOUNTS`. `shipping-label-pdf` assembles PNG labels
     * into PDF.
     *
     * With the flag off the legacy selection applies: PDF when DHL Express is available, otherwise EasyPost's default.
     */
    private fun resolveLabelOptions(
        shippingPreferences: ShippingPreferences,
        isDhlExpressAvailable: Boolean,
        isUpsGroundSaverAvailable: Boolean,
    ): LabelOptions {
        val pdf = LabelOptions(
            format = LABEL_FORMAT_PDF,
            size = shippingPreferences.labelSize?.toEasyPostShippingLabelSize(),
        )
        return when {
            shippingPreferences.labelFormat != LABEL_FORMAT_PDF ->
                pdf.takeIf { isDhlExpressAvailable } ?: LabelOptions(format = null, size = null)
            isUpsGroundSaverAvailable -> LabelOptions(format = LABEL_FORMAT_PNG, size = null)
            else -> pdf
        }
    }

    private data class LabelOptions(val format: String?, val size: String?)

    private fun shouldNotifyFaireCarrierEmail(
        toAddress: ExpandedAddress,
        fromAddress: ExpandedAddress,
    ): Boolean {
        val fromCountry = Country.fromIsoCode(fromAddress.countryCode) ?: return false
        val toCountry = Country.fromIsoCode(toAddress.countryCode) ?: return false

        // only send faire carrier email notification country for all cross-border shipments
        return fromCountry != toCountry
    }

    private fun DtfBillingAccount.toDutyPayment(): DutyPayment = DutyPayment(
        type = DutyPayment.Type.THIRD_PARTY,
        account = accountNumber,
        country = country.iso3166alpha2.name,
        postal_code = postalCode,
    )

    private fun getEasyPostEndShipperId(brandToken: Token<BRAND>?, brandAddress: ExpandedAddress): String? {
        // Do not need end shipper for:
        // - Non-USPS shipments (not from USA)
        // - Checkout read only estimation (in read-only transaction)
        if (brandToken == null) return null
        if (brandAddress.country != Country.USA) {
            logger.info(
                "Skipping EndShipper lookup: EasyPost EndShippers must have a US ship-from address",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "shipFromCountry" to brandAddress.countryCode.name,
                ),
            )
            return null
        }
        if (transactor.inReadOnlyTransaction()) return null

        return transactor.callPrimaryReadOnly { session ->
            easyPostEndShipperIdResolver.findEndShipperId(
                session = session,
                brandToken = brandToken,
                addressToken = brandAddress.address.token?.toToken(),
            )
        } ?: createEasyPostEndShipper(brandToken, brandAddress)
    }

    private fun createEasyPostEndShipper(brandToken: Token<BRAND>, brandAddress: ExpandedAddress): String? {
        val easyPostEndShipper = try {
            val request = EasyPostCreateEndShipperRequest(
                address = EasyPostAddress(
                    name = brandAddress.ownerName ?: brandAddress.company,
                    company = brandAddress.company,
                    street1 = brandAddress.address.address1,
                    street2 = brandAddress.address.address2,
                    city = brandAddress.address.city,
                    state = brandAddress.address.state,
                    zip = brandAddress.address.postalCode,
                    country = brandAddress.address.country,
                    phone = brandAddress.address.phoneNumber ?: brandAddress.phoneNumber,
                    email = brandAddress.email,
                ),
            )
            logger.info(
                "Create EndShipper request: ${gson.toJson(request)} for " +
                    "$brandToken with shipping address: ${gson.toJson(brandAddress)}",
            )

            easyPostClient.createEndShipper(
                userToken = brandToken.id,
                request = request,
            )
        } catch (e: EasyPostShipmentServiceException) {
            logger.warn(e, "An error occurred when creating EndShipper via EasyPost for $brandToken with address $brandAddress")
            return null
        } catch (e: ApiException) {
            // Needed because we do not know the full extent of errors that the new EndShipper API may throw
            logger.warn(e, "An error occurred when creating EndShipper via EasyPost for $brandToken with address $brandAddress")
            return null
        }

        val endShipperId = easyPostEndShipper.endShipperId
        if (endShipperId == null) {
            logger.warn("EndShipper ID from EasyPost is null for brand $brandToken")
            return null
        }

        // Create new DbEasyPostEndShipper
        transactor.callPrimary { session ->
            dbEasyPostEndShipperFactory.create(
                session = session,
                endShipperId = endShipperId,
                userToken = brandToken.id,
                addressToken = brandAddress.address.token?.toToken(),
            )
        }

        return endShipperId
    }

    companion object {
        // TODO(jack): add here or merge with CarrierCatalog
        private val BLACKLISTED_SERVICES = setOf<CarrierService>()
        const val LABEL_FORMAT_PDF = "PDF"
        const val LABEL_FORMAT_PNG = "PNG"
        const val CONTENT_DESCRIPTION_CHARACTER_LIMIT = 45
    }
}

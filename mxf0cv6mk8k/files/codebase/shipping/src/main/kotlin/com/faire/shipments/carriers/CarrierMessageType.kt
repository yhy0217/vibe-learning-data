package com.faire.shipments.carriers

import com.faire.localization.StringTranslator

internal enum class CarrierMessageType(val key: String) {
    UNKNOWN(""),
    PO_BOX("ship_with_faire.po_box"),
    INVALID_POSTAL_CODE("ship_with_faire.fedex.invalid_postal_code"),
    INVALID_DESTINATION_POSTAL_CODE("ship_with_faire.fedex.invalid_destination_postal_code"),
    INVALID_ORIGIN_POSTAL_CODE("ship_with_faire.fedex.invalid_origin_postal_code"),
    INVALID_ORIGIN_POSTAL_CODE_STATE("ship_with_faire.fedex.invalid_origin_postal_code_state"),
    INVALID_DESTINATION_POSTAL_CODE_STATE("ship_with_faire.fedex.invalid_destination_postal_code_state"),
    INVALID_DESTINATION_ADDRESS("ship_with_faire.dhl_express.invalid_destination"),
    INVALID_ORIGIN_ADDRESS("ship_with_faire.dhl_express.invalid_origin"),
    CUSTOMS("ship_with_faire.missing_customs_info"),
    FEDEX_ITEM_LIMIT("ship_with_faire.fedex.item_limit"),
    FEDEX_INVALID_CHARACTERS("ship_with_faire.fedex.invalid_characters"),
    FEDEX_INVALID_SENDER_PHONE_NUMBER("ship_with_faire.fedex.invalid_sender_phone_number"),
    FEDEX_INVALID_STREET_LINE("ship_with_faire.fedex.invalid_street_line"),
    PRODUCTS_NOT_AVAILABLE("ship_with_faire.dhl_express.products_not_available"),
    DHL_ALCOHOL("ship_with_faire.dhl_express.alcohol"),
    DHL_INVALID_TARIFF("ship_with_faire.dhl_express.invalid_tariff"),
    UPS_MAX_LENGTH("ship_with_faire.ups.max_length"),
    MAX_SIZE("ship_with_faire.max_size"),
    UPS_MIN_WEIGHT("ship_with_faire.ups.min_weight"),
    UPS_MAX_WEIGHT("ship_with_faire.ups.max_weight"),
    UPS_RESIDENTIAL_ADDRESS("ship_with_faire.ups.residential_address"),
    UPS_UNSUPPORTED_ADDRESS("ship_with_faire.ups.unsupported_address"),
    UPS_INVALID_ORIGIN("ship_with_faire.ups.invalid_origin"),
    UPS_DAP_INVALID_ADDRESS("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
    INVALID_ADDRESS("EasyPostShipmentServiceException.INVALID_ADDRESS_DATA"),
    CARRIER_NOT_RESPONDING("EasyPostShipmentServiceException.CARRIER_UNAVAILABLE"),
    SWF_ERROR_FALLBACK("ship_with_faire.carrier_error.fall_back"),
    SENDLE_MAX_WEIGHT("ship_with_faire.sendle.max_weight"),
    SENDLE_MAX_DIMENSION("ship_with_faire.sendle.max_dimension"),
    DPDUK_MAX_WEIGHT("ship_with_faire.dpdk.max_weight"),
    DPDUK_MIN_WEIGHT("ship_with_faire.dpdk.min_weight"),
    UPS_SUREPOST_MAX_LENGTH("ship_with_faire.ups_surepost.max_length"),
    UPS_SUREPOST_MAX_WEIGHT("ship_with_faire.ups_surepost.weight"),
    ;

    fun toStringMessage(stringTranslator: StringTranslator): String {
        return stringTranslator.get(key)
    }

    companion object {
        private val byName = entries.associateBy { it.name }

        fun fromName(name: String?): CarrierMessageType {
            return byName.getOrElse(name ?: UNKNOWN.name) { UNKNOWN }
        }
    }
}

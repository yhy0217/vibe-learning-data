package com.faire.shipments.factory

import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.SAPIENT
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.AMAZON_SHIPPING
import com.faire.shipments.ShipmentCarrier.AUSTRALIA_POST
import com.faire.shipments.ShipmentCarrier.BETTER_TRUCKS
import com.faire.shipments.ShipmentCarrier.CANADA_POST
import com.faire.shipments.ShipmentCarrier.CANPAR
import com.faire.shipments.ShipmentCarrier.DHL_ECOMMERCE
import com.faire.shipments.ShipmentCarrier.DHL_EXPRESS
import com.faire.shipments.ShipmentCarrier.DPD
import com.faire.shipments.ShipmentCarrier.DPDUK
import com.faire.shipments.ShipmentCarrier.EVRI
import com.faire.shipments.ShipmentCarrier.FEDEX
import com.faire.shipments.ShipmentCarrier.GSO
import com.faire.shipments.ShipmentCarrier.INTERLINK_EXPRESS
import com.faire.shipments.ShipmentCarrier.LA_POSTE
import com.faire.shipments.ShipmentCarrier.ONTRAC
import com.faire.shipments.ShipmentCarrier.PARCELFORCE
import com.faire.shipments.ShipmentCarrier.POSTNL
import com.faire.shipments.ShipmentCarrier.PUROLATOR
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.ShipmentCarrier.SENDLE
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.ShipmentCarrier.UPS_DAP
import com.faire.shipments.ShipmentCarrier.UPS_SUREPOST
import com.faire.shipments.ShipmentCarrier.USPS
import com.faire.shipments.ShipmentCarrier.VEHO

internal object ShipmentTrackingVendorResolver {
    fun resolveVendor(carrier: ShipmentCarrier?): ShipmentTrackingVendor {
        return when (carrier) {
            ROYAL_MAIL -> SAPIENT
            AMAZON_SHIPPING,
            AUSTRALIA_POST,
            BETTER_TRUCKS,
            CANADA_POST,
            CANPAR,
            DHL_ECOMMERCE,
            DHL_EXPRESS,
            DPD,
            DPDUK,
            EVRI,
            FEDEX,
            GSO,
            INTERLINK_EXPRESS,
            LA_POSTE,
            ONTRAC,
            PARCELFORCE,
            POSTNL,
            PUROLATOR,
            SENDLE,
            UPS,
            UPS_DAP,
            UPS_SUREPOST,
            USPS,
            VEHO,
            ShipmentCarrier.ACCURATE,
            ShipmentCarrier.APC,
            ShipmentCarrier.ASENDIA_USA,
            ShipmentCarrier.BLUESTREAK,
            ShipmentCarrier.CHRONOPOST,
            ShipmentCarrier.COURIER_EXPRESS,
            ShipmentCarrier.COURIERS_PLEASE,
            ShipmentCarrier.CS_LOGISTICS,
            ShipmentCarrier.DAI_POST,
            ShipmentCarrier.DEUTSCHE_POST,
            ShipmentCarrier.DEUTSCHE_POST_UK,
            ShipmentCarrier.DHL_PAKET,
            ShipmentCarrier.ESTAFETA,
            ShipmentCarrier.FIRST_CHOICE,
            ShipmentCarrier.GIO,
            ShipmentCarrier.HAILIFY,
            ShipmentCarrier.JET,
            ShipmentCarrier.JITSU,
            ShipmentCarrier.LASER_SHIP,
            ShipmentCarrier.LOOMIS_EXPRESS,
            ShipmentCarrier.LSO,
            ShipmentCarrier.OPTIMA,
            ShipmentCarrier.OSM_WORLDWIDE,
            ShipmentCarrier.PARCLL,
            ShipmentCarrier.PASSPORT_GLOBAL,
            ShipmentCarrier.QUICK,
            ShipmentCarrier.ROVER,
            ShipmentCarrier.SF_EXPRESS,
            ShipmentCarrier.SMART_KARGO,
            ShipmentCarrier.SONIC,
            ShipmentCarrier.SPEE_DEE,
            ShipmentCarrier.TCC,
            ShipmentCarrier.TFORCE,
            ShipmentCarrier.UDS,
            ShipmentCarrier.UNIUNI,
            ShipmentCarrier.YANWEN,
            ShipmentCarrier.AAA_COOPER,
            ShipmentCarrier.ABF_FREIGHT,
            ShipmentCarrier.A_DUIE_PYLE,
            ShipmentCarrier.AVERITT,
            ShipmentCarrier.DAYLIGHT_TRANSPORT,
            ShipmentCarrier.DAYTON_FREIGHT,
            ShipmentCarrier.ESTES_EXPRESS,
            ShipmentCarrier.OLD_DOMINION,
            ShipmentCarrier.PITT_OHIO,
            ShipmentCarrier.R_L_CARRIERS,
            ShipmentCarrier.ROADRUNNER,
            ShipmentCarrier.SAIA,
            ShipmentCarrier.SOUTHEASTERN_FREIGHT_LINES,
            ShipmentCarrier.TFORCE_FREIGHT,
            ShipmentCarrier.XPO,
            null,
            -> EASY_POST
        }
    }
}

package com.faire.shipments

import com.faire.common.TokenType
import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandView
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingBrandOrderView
import com.faire.shipments.backend_views.DbShippingRetailerView
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipments.backend_views.DbShippingShipWithFaireAvailabilityServicesOverrideView
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.backend_views.DbShippingTrackedDataShippingRateView
import com.faire.shipments.brand_swf.DbBrandSwfStatusSnapshot
import com.faire.shipments.geonames.DbGeonamesPostalCodeMapping
import com.faire.shipments.shipping_profile.DbBrandShippingPreference
import com.faire.vendor.ups.DbUpsSftpInputShipment
import com.faire.vendor.ups.DbUpsSftpLeadTnInputShipment
import com.faire.vendor.ups.DbUpsSftpProcessedFile
import kotlin.reflect.KClass

object ShippingMigratingEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShippingShipmentView::class,
        DbMonolithReplicatedShipment::class,
        DbMigratingShippingBrandView::class,
        DbMigratingShippingBrandViewById::class,
        DbBrandShippingPreference::class,
        DbBrandSwfStatusSnapshot::class,
        DbShippingBrandOrderView::class,
        DbShipmentTrackerAssociation::class,
        DbGeonamesPostalCodeMapping::class,
        DbShippingTrackedDataShippingRateView::class,
        DbMigratingShippingAddressView::class,
        DbMigratingShippingAddressViewById::class,
        DbShippingRetailerView::class,
        DbShippingRetailerViewById::class,
        DbUpsDapCarrierAccountBlackListAddress::class,
        DbShippingShipWithFaireAvailabilityServicesOverrideView::class,
        DbUpsSftpInputShipment::class,
        DbUpsSftpLeadTnInputShipment::class,
        DbUpsSftpProcessedFile::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.GEONAMES_POSTAL_CODE_MAPPING to DbGeonamesPostalCodeMapping::class,
    )

    override fun configureOther() {
        install(PublishableEntityModule<DbBrandShippingPreference>())
    }
}

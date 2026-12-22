package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import org.joda.time.DateTime

object ScheduledPickupQueries : EntityWithTokenQueries<DbScheduledPickup, SCHEDULED_PICKUP>(
    DbScheduledPickup::class.java,
) {

    fun getExistingScheduledPickup(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
        earliestLocalPickupAt: String?,
        latestLocalPickupAt: String?,
    ): DbScheduledPickup? {
        if (earliestLocalPickupAt == null || latestLocalPickupAt == null) {
            return null
        }

        return session.createYawnCriteria(DbScheduledPickupTable) { schedulePickup ->
            addEq(schedulePickup.retailerToken, retailerToken)
            addEq(schedulePickup.status, EasyPostPickup.Status.scheduled)
            addLike(schedulePickup.earliestLocalPickupAt, earliestLocalPickupAt)
            addLike(schedulePickup.latestLocalPickupAt, latestLocalPickupAt)
            addEq(schedulePickup.addressToken, addressToken)
            orderAsc(schedulePickup.createdAt)
        }
            .maxResults(1)
            .uniqueResult()
    }

    fun getRecentlyScheduledPickups(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        pickupStatus: EasyPostPickup.Status,
        createdAt: DateTime,
    ): List<DbScheduledPickup> {
        return session.createYawnCriteria(DbScheduledPickupTable) { schedulePickup ->
            addEq(schedulePickup.retailerToken, retailerToken)
            addEq(schedulePickup.status, pickupStatus)
            addGe(schedulePickup.createdAt, createdAt)
            orderAsc(schedulePickup.createdAt)
        }.list()
    }

    fun getUpcomingScheduledPickupsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        earliestPickupAt: DateTime,
        vendorName: String?,
        state: PickupState = PickupState.SCHEDULED,
    ): List<DbScheduledPickup> {
        return session.createYawnCriteria(DbScheduledPickupTable) { schedulePickup ->
            addEq(schedulePickup.brandToken, brandToken)
            addEq(schedulePickup.state, state)
            addEq(schedulePickup.addressToken, addressToken)
            addEqOrIsNull(schedulePickup.vendorName, vendorName)
            addGe(schedulePickup.earliestPickupAt, earliestPickupAt)
            orderAsc(schedulePickup.earliestPickupAt)
        }.list()
    }
}

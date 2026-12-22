package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCredentialsService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
) {
    fun unlink(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ): DateTime {
        return transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
            ) ?: throw notFound("No fulfillment credentials found")

            val existingUnlinkedAt = dbFulfillmentCredentials.unlinkedAt
            if (existingUnlinkedAt != null) {
                return@callPrimary existingUnlinkedAt
            }

            val unlinkedAt = clock.currentDateTime()
            dbFulfillmentCredentials.unlink(unlinkedAt)
            session.update(dbFulfillmentCredentials)
            unlinkedAt
        }
    }
}

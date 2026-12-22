package com.faire.catalogs.products.lead_time.service

import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Singleton
@OpenForTesting
internal class ProductLeadTimeWriter @Inject internal constructor(
    private val productLeadTimeFactory: DbProductLeadTime.Factory,
) {
    fun applyLeadTimeConfig(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        leadTimeConfig: ProductLeadTimeConfig?,
    ) {
        if (shouldDeleteLeadTimeConfig(leadTimeConfig)) {
            deleteLeadTimeConfig(session, productToken)
        } else {
            upsertLeadTimeConfig(session, productToken, requireNotNull(leadTimeConfig))
        }
    }

    private fun deleteLeadTimeConfig(
        session: WriteSession,
        productToken: Token<PRODUCT>,
    ) {
        val dbExistingLeadTime = ProductLeadTimeQueries.findByProductToken(
            session = session,
            productToken = productToken,
            includeDeleted = true,
        )
        if (dbExistingLeadTime != null && !dbExistingLeadTime.deleted) {
            dbExistingLeadTime.delete()
            session.update(dbExistingLeadTime)
        }
    }

    private fun upsertLeadTimeConfig(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        leadTimeConfig: ProductLeadTimeConfig,
    ) {
        val lowerBoundLeadTimeDays = leadTimeConfig.lowerBoundLeadTimeDays
        val upperBoundLeadTimeDays = leadTimeConfig.upperBoundLeadTimeDays

        val dbExistingLeadTime = ProductLeadTimeQueries.findByProductToken(
            session = session,
            productToken = productToken,
            includeDeleted = true,
        )
        if (dbExistingLeadTime != null) {
            dbExistingLeadTime.undelete()
            dbExistingLeadTime.updateBounds(
                lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            )
            session.update(dbExistingLeadTime)
        } else {
            productLeadTimeFactory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            )
        }
    }

    private fun shouldDeleteLeadTimeConfig(leadTimeConfig: ProductLeadTimeConfig?): Boolean {
        return leadTimeConfig == null ||
            (leadTimeConfig.lowerBoundLeadTimeDays == null && leadTimeConfig.upperBoundLeadTimeDays == null)
    }
}

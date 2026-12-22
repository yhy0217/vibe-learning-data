package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbGrowWithFaireEnrolmentTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

internal object LayoutGrowWithFaireEnrolmentQueries {
    fun getRetailerSpendDetails(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        challengePeriodStart: DateTime,
    ): RetailerSpendDetails? {
        return session.createYawnProjectedCriteria(DbGrowWithFaireEnrolmentTable) { entity ->
            addEq(entity.retailerToken, retailerToken)
            addEq(entity.active, true)
            addEq(entity.periodStart, challengePeriodStart)
            project(
                LayoutGrowWithFaireEnrolmentQueries_RetailerSpendDetailsProjection.create(
                    currentSpendMinor = entity.currentSpendMinor,
                    targetSpendMinor = entity.targetSpendMinor,
                    lastUpdate = entity.updatedAt,
                ),
            )
        }.uniqueResult()
    }

    @YawnProjection
    data class RetailerSpendDetails(
        val currentSpendMinor: Long,
        val targetSpendMinor: Long,
        val lastUpdate: DateTime,
    )
}

package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.event.EventPublisher
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.core.time.Clock
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507
import com.faire.layout.persistence.UserMilestoneQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.faire.settings.Settings
import com.faire.users.UserMilestoneActionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LeanUserMilestonesService @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val eventPublisher: EventPublisher,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val writeModeAdjudicator: WriteModeAdjudicator,
) {
    fun getRetailerMilestoneWithMaxCount(
        retailerToken: Token<RETAILER>,
        retailerMilestone: RetailerMilestone,
    ): UserMilestone? {
        return transactor.callReplicaReadOnly { session ->
            UserMilestoneQueries.getRetailerMilestoneWithMaxCount(session, retailerToken, retailerMilestone)
                ?.let { wireAdapter.toWire(it) }
        }
    }

    fun resetMilestoneCount(
        userToken: Token<USER>,
        milestone: UserMilestone,
    ) {
        if (sessionDataProvider.get()?.isImpersonating == true && writeModeAdjudicator.isReadOnly()) {
            return
        }
        // TODO(zhougaox): Clean this up once we are ready to enable the recommender writes to monolith.
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: return
        if (!settings.get(
                identifier = retailerToken,
                setting = ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507,
            )
        ) {
            return
        }
        eventPublisher.publish(
            UserMilestoneActionEvent(
                userToken = userToken,
                milestone = milestone.retailerMilestone!!,
                occurredAt = clock.currentDateTime(),
            ),
        )
    }
}

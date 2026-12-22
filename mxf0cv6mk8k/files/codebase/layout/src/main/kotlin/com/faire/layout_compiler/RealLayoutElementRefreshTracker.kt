package com.faire.layout_compiler

import com.faire.core.env.AwsRegion
import com.faire.core.event.EventPublisher
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class RealLayoutElementRefreshTracker @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val awsRegion: AwsRegion,
    private val eventPublisher: EventPublisher,
) : LayoutElementRefreshTracker {
    override fun storeRefreshDate(identifier: String, displayPage: LayoutElement.DisplayPage) {
        if (awsRegion.isPrimaryRegion) {
            transactor.callPrimary { session ->
                DbLayoutElementRefreshV2.updateOrCreate(
                    session = session,
                    identifier = identifier,
                    displayPage = displayPage,
                    region = awsRegion.region,
                    lastRefresh = clock.currentDateTime(),
                )
            }
        } else {
            eventPublisher.publish(
                LayoutElementRefreshEvent(
                    identifier = identifier,
                    displayPage = displayPage,
                    region = awsRegion.region,
                    lastRefresh = clock.currentDateTime(),
                ),
            )
        }
    }

    override fun getRefreshDate(identifier: String, displayPage: LayoutElement.DisplayPage): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, awsRegion.region)?.lastRefresh
        }
    }
}

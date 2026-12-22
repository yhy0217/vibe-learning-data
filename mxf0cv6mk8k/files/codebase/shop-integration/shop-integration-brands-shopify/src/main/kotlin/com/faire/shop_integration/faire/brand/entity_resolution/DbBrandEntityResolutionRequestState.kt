package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "brand_entity_resolution_request_states")
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandEntityResolutionRequestState : DbTimestampedEntity() {
    @Transient
    override val id: Id<DbBrandEntityResolutionRequestState> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var status: BrandEntityResolutionRequestStatus = BrandEntityResolutionRequestStatus.PENDING

    @Column
    var resultsReceivedAt: DateTime? = null

    @Column(nullable = false)
    var matchedOptionCount: Int = 0

    @Column(nullable = false)
    var pendingOptionCount: Int = 0

    @Column(nullable = false)
    var importedOptionCount: Int = 0

    @Column(nullable = false)
    var failedOptionCount: Int = 0

    @Column
    var lastProcessedRunItemKey: String? = null

    @Column
    var completedAt: DateTime? = null

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbRequest: DbBrandEntityResolutionRequest,
        ): DbBrandEntityResolutionRequestState {
            return session.save(
                DbBrandEntityResolutionRequestState().apply {
                    this.requestToken = dbRequest.token
                },
            )
        }
    }
}

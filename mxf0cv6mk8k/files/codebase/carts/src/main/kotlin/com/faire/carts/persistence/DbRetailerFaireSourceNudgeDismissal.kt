package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_faire_source_nudge_dismissals")
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class DbRetailerFaireSourceNudgeDismissal : DbTimestampedEntity() {

    @javax.persistence.Id
    @Column(name = "retailer_token", updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(name = "dismissed_at", nullable = false)
    lateinit var dismissedAt: DateTime

    @Version
    @Column
    var version: Long = 0
        protected set

    @Transient
    override val id: Id<DbRetailerFaireSourceNudgeDismissal> = Id.of(0)

    object Factory {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            dismissedAt: DateTime,
        ): DbRetailerFaireSourceNudgeDismissal {
            val dbRetailerFaireSourceNudgeDismissal = DbRetailerFaireSourceNudgeDismissal().apply {
                this.retailerToken = retailerToken
                this.dismissedAt = dismissedAt
            }
            session.save(dbRetailerFaireSourceNudgeDismissal)
            return dbRetailerFaireSourceNudgeDismissal
        }
    }
}

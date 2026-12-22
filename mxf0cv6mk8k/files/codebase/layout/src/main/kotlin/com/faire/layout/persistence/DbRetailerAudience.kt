package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.retailers.RetailerAudienceEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_audiences")
internal class DbRetailerAudience :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER>,
    DbReplicatedEntity<RetailerAudienceEvent> {
    override val id: Id<DbRetailerAudience>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    var faireInferredCategory: RetailerAudienceInfo.RetailerCategory = RetailerAudienceInfo.RetailerCategory.OTHER
        protected set

    override fun sync(event: RetailerAudienceEvent) {
        sourceVersion = event.version
        faireInferredCategory = event.faireInferredCategory
    }

    override fun initialize(session: WriteSession, event: RetailerAudienceEvent) {
        token = event.token
    }
}

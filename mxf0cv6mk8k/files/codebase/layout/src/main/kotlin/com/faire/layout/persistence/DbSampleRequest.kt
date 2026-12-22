package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.samples.SampleRequestEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "sample_requests")
@Table(name = "sample_requests")
@TagProductArea(ProductArea.SAMPLES)
internal class DbSampleRequest :
    DbReplicatedEntity<SampleRequestEvent>,
    DbExposedEntity<SAMPLE_REQUEST> {
    @Transient
    override val id: Id<DbSampleRequest> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SAMPLE_REQUEST>
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Version
    var version: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: SampleRequestEvent.State
        protected set

    @Column(nullable = true)
    var createdAt: DateTime? = null
        protected set

    @Column(nullable = true)
    var deliveredAt: DateTime? = null
        protected set

    @Column(nullable = true)
    var lovedIt: Boolean? = null
        protected set

    override fun initialize(session: WriteSession, event: SampleRequestEvent) {
        token = event.token
    }

    override fun sync(event: SampleRequestEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        state = event.state
        createdAt = event.createdAt.withMillisOfSecond(0)
        deliveredAt = event.deliveredAt
        lovedIt = event.lovedIt
    }
}

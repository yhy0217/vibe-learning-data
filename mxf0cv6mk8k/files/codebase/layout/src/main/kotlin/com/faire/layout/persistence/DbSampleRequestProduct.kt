package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.samples.SampleRequestProductEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "sample_requests_products")
@Table(name = "sample_requests_products")
@TagProductArea(ProductArea.SAMPLES)
internal class DbSampleRequestProduct :
    DbReplicatedEntity<SampleRequestProductEvent>,
    DbCompositeKeyEntity<DbSampleRequestProduct.SampleRequestProductId, DbSampleRequestProduct> {
    @Embeddable
    data class SampleRequestProductId(
        @Column(name = "sample_request_token", updatable = false, nullable = false)
        var sampleRequestToken: Token<TokenType.SAMPLE_REQUEST>,

        @Column(name = "product_token", updatable = false, nullable = false)
        var productToken: Token<TokenType.PRODUCT>,
    ) : CompositeId<DbSampleRequestProduct> {
        override val id: Id<DbSampleRequestProduct>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: SampleRequestProductId
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "sample_request_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var sampleRequest: DbSampleRequest

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var product: DbProduct

    @Column
    var requested: Boolean = false
        protected set

    @Column
    var confirmed: Boolean = false
        protected set

    override fun initialize(session: WriteSession, event: SampleRequestProductEvent) {
        cid = SampleRequestProductId(event.sampleRequestToken, event.productToken)
    }

    override fun sync(event: SampleRequestProductEvent) {
        sourceVersion = event.version
        requested = event.requested
        confirmed = event.confirmed
    }
}

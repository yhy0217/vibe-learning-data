package com.faire.layout.persistence

import com.faire.brand.BrandSizeChartEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SIZE_CHART
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.privacy.redaction.RedactionPolicy.Policy.NULLIFY
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_size_charts")
internal class DbBrandSizeChart : DbReplicatedEntity<BrandSizeChartEvent>, DbExposedEntity<BRAND_SIZE_CHART> {
    @Transient
    override var id: Id<DbBrandSizeChart> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<BRAND_SIZE_CHART>

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column
    @RedactionPolicy(policy = NULLIFY)
    var documentUrl: String? = null

    @Column(nullable = false)
    var active: Boolean = false

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandSizeChartEvent) {
        brandToken = event.brandToken
        documentUrl = event.documentUrl
        active = event.active
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandSizeChartEvent) {
        token = event.token
    }
}

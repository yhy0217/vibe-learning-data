package com.faire.layout.persistence

import com.faire.brands.BrandWalkthroughEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_walkthroughs")
internal class DbBrandWalkthrough :
    DbReplicatedEntity<BrandWalkthroughEvent>,
    SerializableForHibernateBugHHH7668 {
    override val id: Id<DbBrandWalkthrough>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column
    var completedAt: DateTime? = null

    override fun sync(event: BrandWalkthroughEvent) {
        completedAt = event.completedAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandWalkthroughEvent) {
        this.brandToken = event.brandToken
    }
}

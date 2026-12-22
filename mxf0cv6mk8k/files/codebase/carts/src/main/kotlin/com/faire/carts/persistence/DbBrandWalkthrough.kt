package com.faire.carts.persistence

import com.faire.brands.BrandWalkthroughEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_walkthroughs")
@IdClass(DbBrandWalkthrough.PrimaryKey::class)
internal class DbBrandWalkthrough : DbEntity, DbReplicatedEntity<BrandWalkthroughEvent> {
    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrandWalkthrough> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandWalkthrough> {
        @Column(name = "brand_token")
        private lateinit var brandToken: Token<BRAND>
    }

    @javax.persistence.Id
    lateinit var brandToken: Token<BRAND>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var completedAt: DateTime? = null

    override fun sync(event: BrandWalkthroughEvent) {
        brandToken = event.brandToken
        completedAt = event.completedAt
    }

    override fun initialize(session: WriteSession, event: BrandWalkthroughEvent) = Unit
}

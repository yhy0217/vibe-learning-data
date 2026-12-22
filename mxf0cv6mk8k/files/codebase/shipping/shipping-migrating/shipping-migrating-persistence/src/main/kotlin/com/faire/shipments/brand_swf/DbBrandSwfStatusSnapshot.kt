package com.faire.shipments.brand_swf

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "brand_swf_status_snapshots")
@Table(name = "brand_swf_status_snapshots")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbBrandSwfStatusSnapshot : DbTimestampedEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbBrandSwfStatusSnapshot>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var snapshotAt: DateTime

    @Column(nullable = false)
    var isSwfBrand: Boolean = false

    private constructor(brandToken: Token<BRAND>, snapshotAt: DateTime, isSwfBrand: Boolean) : super() {
        id = Id.generate()
        this.brandToken = brandToken
        this.snapshotAt = snapshotAt
        this.isSwfBrand = isSwfBrand
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            snapshotAt: DateTime,
            isSwfBrand: Boolean,
        ): DbBrandSwfStatusSnapshot {
            return session.save(
                DbBrandSwfStatusSnapshot(
                    brandToken = brandToken,
                    snapshotAt = snapshotAt,
                    isSwfBrand = isSwfBrand,
                ),
            )
        }

        fun update(
            session: WriteSession,
            dbBrandSwfStatusSnapshot: DbBrandSwfStatusSnapshot,
            snapshotAt: DateTime,
            isSwfBrand: Boolean,
        ): DbBrandSwfStatusSnapshot {
            dbBrandSwfStatusSnapshot.snapshotAt = snapshotAt
            dbBrandSwfStatusSnapshot.isSwfBrand = isSwfBrand
            session.update(dbBrandSwfStatusSnapshot)
            return dbBrandSwfStatusSnapshot
        }
    }
}

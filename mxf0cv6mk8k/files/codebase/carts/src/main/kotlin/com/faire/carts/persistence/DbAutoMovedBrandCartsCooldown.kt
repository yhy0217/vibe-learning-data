package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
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
@Entity(name = "auto_moved_brand_carts_cooldown")
@Table(name = "auto_moved_brand_carts_cooldown")
@TagProductArea(ProductArea.CART)
@IdClass(DbAutoMovedBrandCartsCooldown.PrimaryKey::class)
internal class DbAutoMovedBrandCartsCooldown : DbEntity {

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbAutoMovedBrandCartsCooldown> {
        @Column(name = "retailer_token")
        lateinit var retailerToken: Token<RETAILER>
    }
    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(name = "undo_date")
    lateinit var undoDate: DateTime

    @Version
    @Column
    var version: Long = 0
        protected set

    @Transient
    override val id: Id<DbAutoMovedBrandCartsCooldown> = Id.of(0)

    object Factory {
        fun create(
            retailerToken: Token<RETAILER>,
            undoDate: DateTime,
        ): DbAutoMovedBrandCartsCooldown {
            val dbAutoMovedBrandCartsCooldown = DbAutoMovedBrandCartsCooldown().apply {
                this.retailerToken = retailerToken
                this.undoDate = undoDate
            }
            return dbAutoMovedBrandCartsCooldown
        }
    }
}

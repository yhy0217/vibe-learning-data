package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "apparel_products")
internal class DbApparelProduct : DbEntity {
    @Transient
    override val id: Id<DbApparelProduct> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    var isApparel: Boolean = false

    @Version
    @Column(nullable = false)
    var version: Int = 0

    companion object {
        fun createOrUpdate(
            session: WriteSession,
            existingProduct: DbApparelProduct?,
            productToken: Token<PRODUCT>,
            isApparel: Boolean,
        ): DbApparelProduct {
            return (existingProduct ?: DbApparelProduct()).apply {
                this.productToken = productToken
                this.isApparel = isApparel
            }
        }
    }
}

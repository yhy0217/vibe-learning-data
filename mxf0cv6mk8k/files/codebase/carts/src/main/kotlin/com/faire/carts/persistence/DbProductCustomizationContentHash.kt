package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_customization_content_hashes")
@IdClass(DbProductCustomizationContentHash.PrimaryKey::class)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DbProductCustomizationContentHash : DbEntity {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductCustomizationContentHash> {
        @Column
        private lateinit var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>
    }

    @javax.persistence.Id
    lateinit var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>
        protected set

    @Transient
    override val id: Id<DbProductCustomizationContentHash> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var contentHash: String

    companion object {
        fun create(
            productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
            contentHash: String,
        ): DbProductCustomizationContentHash = DbProductCustomizationContentHash().apply {
            this.productCustomizationToken = productCustomizationToken
            this.contentHash = contentHash
        }
    }
}

package com.faire.catalogs.persistence.tax.entities

import com.faire.catalogs.products.tax.ProductOptionAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@TagProductArea(ProductArea.TAXES)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "product_option_avalara_tax_codes")
class DbProductOptionAvalaraTaxCode :
    DbTimestampedEntity,
    DbEntity,
    PublishableEntity<ProductOptionAvalaraTaxCodeEvent> {
    @get:Transient
    override val id: Id<DbProductOptionAvalaraTaxCode>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    // TODO: Change to an enum for strong typing
    @Column(nullable = false)
    lateinit var avalaraTaxCode: String
        protected set

    // TODO: Change to an enum for strong typing
    @Column(nullable = false)
    lateinit var source: String
        protected set

    @Column(name = "batch_id")
    var batchId: String? = null
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    private constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        avalaraTaxCode: String,
        source: String,
        batchId: String?,
    ) : super() {
        this.productOptionToken = productOptionToken
        this.avalaraTaxCode = avalaraTaxCode
        this.source = source
        this.batchId = batchId
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionAvalaraTaxCodeEvent {
        return ProductOptionAvalaraTaxCodeEvent(
            productOptionToken = productOptionToken,
            avalaraTaxCode = avalaraTaxCode,
            version = version,
            source = source,
            batchId = batchId,
        )
    }

    fun setAvalaraTaxCode(code: String, source: String, batchId: String? = null) {
        avalaraTaxCode = code
        this.source = source
        this.batchId = batchId
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            avalaraTaxCode: String,
            source: String = "",
            batchId: String? = null,
        ): DbProductOptionAvalaraTaxCode {
            return session.save(
                DbProductOptionAvalaraTaxCode(
                    productOptionToken = productOptionToken,
                    avalaraTaxCode = avalaraTaxCode,
                    source = source,
                    batchId = batchId,
                ),
            )
        }
    }
}

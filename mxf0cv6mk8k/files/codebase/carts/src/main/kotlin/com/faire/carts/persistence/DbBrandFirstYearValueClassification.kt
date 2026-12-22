package com.faire.carts.persistence

import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_first_year_value_classifications")
@TagProductArea(ProductArea.CART)
internal class DbBrandFirstYearValueClassification : DbReplicatedEntity<BrandFirstYearValueClassificationEvent> {

    @Transient
    override var id: Id<DbBrandFirstYearValueClassification> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var classification: BrandFirstYearValueClassification
        protected set

    override fun sync(event: BrandFirstYearValueClassificationEvent) {
        brandToken = event.brandToken
        classification = event.classification
    }

    override fun initialize(session: WriteSession, event: BrandFirstYearValueClassificationEvent) = Unit
}

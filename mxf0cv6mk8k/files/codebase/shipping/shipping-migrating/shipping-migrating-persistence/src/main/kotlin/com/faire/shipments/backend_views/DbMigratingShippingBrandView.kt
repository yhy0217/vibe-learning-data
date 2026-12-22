package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.phone.PhoneNumber
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table
import javax.persistence.Transient

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_brands_view")
@Table(name = "brands")
@TagProductArea(ProductArea.SHIPPING)
class DbMigratingShippingBrandView :
    DbShippingBrandReplicatedView,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbMigratingShippingBrandView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var token: Token<TokenType.BRAND>

    @Column(nullable = false, updatable = false, insertable = false)
    var active: Boolean = false

    @Column(nullable = false)
    @RedactionPolicy(policy = RedactionPolicy.Policy.REPLACE_STRING, redactionValue = "REMOVED BRAND")
    override lateinit var name: String

    @Column
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var phoneNumber: PhoneNumber? = null

    @Column
    @RedactionPolicy(policy = RedactionPolicy.Policy.NULLIFY)
    var emailAddress: String? = null
}

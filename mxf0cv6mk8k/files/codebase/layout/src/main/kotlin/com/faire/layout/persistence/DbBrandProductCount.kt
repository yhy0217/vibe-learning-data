package com.faire.layout.persistence

import com.faire.brand.BrandProductCountEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.CountType
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.UserGroup
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_product_counts")
internal class DbBrandProductCount internal constructor() :
    DbReplicatedEntity<BrandProductCountEvent>,
    DbCompositeKeyEntity<DbBrandProductCount.BrandProductCountId, DbBrandProductCount> {

    @Embeddable
    data class BrandProductCountId(
        @Column(name = "brand_token", nullable = false)
        var brandToken: Token<BRAND>,

        @Column(name = "count_type", nullable = false)
        @Enumerated(EnumType.STRING)
        var countType: CountType,

        @Column(name = "category_tree_type", nullable = false)
        var categoryTreeTypeValue: Int = 0,

        @Column(name = "category_tree_user_group", nullable = false)
        var categoryTreeUserGroupValue: Int = 0,

        @Column(name = "identifier", nullable = false)
        var identifier: String = "",
    ) : CompositeId<DbBrandProductCount> {
        override val id: Id<DbBrandProductCount>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandProductCountId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var totalCount: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    val brand: DbBrand? = null

    val categoryTreeType: CategoryTreeType?
        get() = CategoryTreeType.fromValue(cid.categoryTreeTypeValue)

    val categoryTreeUserGroup: UserGroup?
        get() = UserGroup.fromValue(cid.categoryTreeUserGroupValue)

    override fun sync(event: BrandProductCountEvent) {
        sourceVersion = event.version
        totalCount = event.totalCount
    }

    override fun initialize(session: WriteSession, event: BrandProductCountEvent) {
        cid = getBrandProductCountId(event)
    }

    companion object {
        fun getBrandProductCountId(event: BrandProductCountEvent): BrandProductCountId {
            return BrandProductCountId(
                brandToken = event.brandToken,
                countType = event.countType,
                categoryTreeTypeValue = event.categoryTreeType?.value ?: 0,
                categoryTreeUserGroupValue = event.categoryTreeUserGroup?.value ?: 0,
                identifier = event.identifier ?: "",
            )
        }
    }
}

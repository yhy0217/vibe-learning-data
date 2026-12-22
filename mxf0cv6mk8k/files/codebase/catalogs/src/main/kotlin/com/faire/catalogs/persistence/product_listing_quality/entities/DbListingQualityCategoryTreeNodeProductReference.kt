package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table

/**
 * Read-only reference entity for accessing category tree node product associations.
 * Maps to the category_tree_node_products table.
 */
@YawnEntity
@Entity(name = "listing_quality_category_tree_node_product_reference")
@Table(name = "category_tree_node_products")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DbListingQualityCategoryTreeNodeProductReference : DbEntity {
    @Column
    @javax.persistence.Id
    override lateinit var id: Id<DbListingQualityCategoryTreeNodeProductReference>
        protected set

    @Column(name = "product_token", insertable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY, targetEntity = DbListingQualityCategoryTreeNodeReference::class)
    @JoinColumn(
        name = "category_tree_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var categoryTreeNode: DbListingQualityCategoryTreeNodeReference
        protected set

    @Column(insertable = false, updatable = false)
    var deleted: Boolean = false
        protected set
}

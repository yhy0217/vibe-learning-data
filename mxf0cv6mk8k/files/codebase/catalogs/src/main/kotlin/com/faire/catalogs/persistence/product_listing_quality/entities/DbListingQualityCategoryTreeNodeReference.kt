package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table

/**
 * Read-only reference entity for accessing category tree nodes.
 * Maps to the category_tree_nodes table.
 */
@YawnEntity
@Entity(name = "listing_quality_category_tree_node_reference")
@Table(name = "category_tree_nodes")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DbListingQualityCategoryTreeNodeReference : DbEntity {
    @Column
    override lateinit var id: Id<DbListingQualityCategoryTreeNodeReference>
        protected set

    @Column(insertable = false, updatable = false)
    @javax.persistence.Id
    lateinit var token: Token<CATEGORY_TREE_NODE>
        protected set

    @Column(insertable = false, updatable = false)
    lateinit var pathIdentifier: String
        protected set

    @Column(insertable = false, updatable = false)
    var treeLevel: Int = 0
        protected set

    @Column(insertable = false, updatable = false)
    var deleted: Boolean = false
        protected set

    @Column(insertable = false, updatable = false)
    lateinit var categoryTreeName: String
        protected set
}

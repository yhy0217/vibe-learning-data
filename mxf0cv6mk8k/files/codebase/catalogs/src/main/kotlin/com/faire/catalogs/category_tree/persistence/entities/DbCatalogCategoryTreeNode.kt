package com.faire.catalogs.category_tree.persistence.entities

import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_tree_nodes")
class DbCatalogCategoryTreeNode :
    DbExposedEntity<CATEGORY_TREE_NODE>,
    DbTimestampedEntity(),
    DbEntity,
    DbCatalogLocalizableEntity<DbCatalogCategoryTreeNode.DbLocalizedData>,
    DbReplicatedEntity<CategoryTreeNodeEvent>,
    SerializableForHibernateBugHHH7668 {

    @Column(updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogCategoryTreeNode>
        protected set

    @javax.persistence.Id
    override lateinit var token: Token<CATEGORY_TREE_NODE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var parentNodeToken: Token<CATEGORY_TREE_NODE>? = null
        protected set

    @Column
    var position: Int = 0
        protected set

    @Column
    lateinit var englishDisplayName: String
        protected set

    @Column
    lateinit var pathIdentifier: String
        protected set

    @Column
    lateinit var categoryTreeName: String
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_image_joins",
        joinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    var images = mutableSetOf<DbCatalogImage>()
        protected set

    @Column
    var active: Boolean = true
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    /**
     * Our category trees currently have three levels
     * treeLevel = 1 for C1 (top-level) categories
     * treeLevel = 2 for C2 categories
     * treeLevel = 3 for C3 (leaf) categories
     */
    @Column
    var treeLevel = 0
        protected set

    override fun sync(event: CategoryTreeNodeEvent) {
        token = event.token
        parentNodeToken = event.parentNodeToken
        position = event.position
        englishDisplayName = event.englishDisplayName
        pathIdentifier = event.pathIdentifier
        categoryTreeName = event.categoryTreeName
        active = event.active
        deleted = event.deleted
        treeLevel = event.treeLevel
    }

    override fun syncChildEntities(session: WriteSession, event: CategoryTreeNodeEvent) {
        DbCatalogCategoryTreeNodeImageJoin.syncImageTokens(session, token, event.images.map { it.token!!.toToken() })
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeEvent) {
        this.id = Id.generate()
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "categoryTreeNodeToken", referencedColumnName = "token")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
    )
    // Don't write to this variable, all writes should be managed by [DbCatalogCategoryNavigationCriteria]
    private lateinit var navigationCriteria: MutableSet<DbCatalogCategoryNavigationCriteria>

    fun getNavigationCriteria(): Set<DbCatalogCategoryNavigationCriteria> {
        return navigationCriteria
    }

    @YawnEntity
    @Entity
    @Table(name = "category_tree_nodes_localized_data")
    class DbLocalizedData : DbLocalizedEntity(), DbReplicatedEntity<CategoryTreeNodeLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var displayNameTranslation: DbCatalogTranslation? = null
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var uniqueDisplayNameTranslation: DbCatalogTranslation? = null
            protected set

        override fun sync(event: CategoryTreeNodeLocalizedDataEvent) {
            categoryTreeNodeToken = event.parentToken
            localeId = event.localeKey.toLocaleId()
            country = event.localeKey.country
            language = event.localeKey.language
        }

        override fun syncChildEntities(session: WriteSession, event: CategoryTreeNodeLocalizedDataEvent) {
            if (displayNameTranslation == null) {
                this.displayNameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogCategoryTreeNode::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = categoryTreeNodeToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::displayNameTranslation,
                    localeKey = event.localeKey,
                    translation = event.displayNameTranslation,
                )
            } else {
                this.displayNameTranslation?.syncToTranslation(
                    session = session,
                    translation = event.displayNameTranslation,
                )
            }

            if (event.uniqueDisplayNameTranslation == null) {
                this.uniqueDisplayNameTranslation = null
            } else if (uniqueDisplayNameTranslation == null) {
                this.uniqueDisplayNameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogCategoryTreeNode::class,
                    localizableEntityIdentifier = LocalizableEntityIdentifier.get(
                        entityToken = categoryTreeNodeToken,
                        entityId = null,
                    ),
                    property = DbLocalizedData::uniqueDisplayNameTranslation,
                    localeKey = event.localeKey,
                    translation = event.uniqueDisplayNameTranslation!!,
                )
            } else {
                this.uniqueDisplayNameTranslation?.syncToTranslation(
                    session = session,
                    translation = event.uniqueDisplayNameTranslation!!,
                )
            }
        }

        override fun initialize(session: WriteSession, event: CategoryTreeNodeLocalizedDataEvent) {
            this.id = Id.generate()
        }
    }
}

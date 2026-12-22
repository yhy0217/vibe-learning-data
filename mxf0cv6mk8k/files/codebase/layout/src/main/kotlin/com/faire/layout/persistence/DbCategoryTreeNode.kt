package com.faire.layout.persistence

import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_tree_nodes")
internal class DbCategoryTreeNode :
    DbReplicatedEntity<CategoryTreeNodeEvent>,
    DbExposedEntity<CATEGORY_TREE_NODE>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbCategoryTreeNode> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CATEGORY_TREE_NODE>
        protected set

    @Column(name = "parent_node_token")
    var parentNodeToken: Token<CATEGORY_TREE_NODE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_node_token", referencedColumnName = "token", insertable = false, updatable = false)
    var parentNode: DbCategoryTreeNode? = null

    @Column
    var position: Int = 0

    @Column
    var urlId: String? = null
        protected set

    @Column(name = "category_tree_name", updatable = false, nullable = false)
    lateinit var categoryTreeName: String
        protected set

    @Column
    var active: Boolean = false

    @Column
    var deleted: Boolean = true

    @Column
    lateinit var pathIdentifier: String

    @Column
    var treeLevel: Int = 0

    @Column
    lateinit var englishDisplayName: String

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_images",
        joinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var images = mutableSetOf<DbLayoutImage>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")
    var localizedData = mutableListOf<DbLocalizedData>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
    )
    // Private access to prevent updates
    // Updating navigationCriteria must be done through DbCategoryNavigationCriteria
    // To ensure sync events are published
    private lateinit var navigationCriteria: MutableSet<DbCategoryNavigationCriteria>

    fun getNavigationCriteria(): Set<DbCategoryNavigationCriteria> {
        return navigationCriteria
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")
    var categoryTreeNodeMetadata = mutableSetOf<DbCategoryTreeNodeMetadata>()
        protected set

    override fun sync(event: CategoryTreeNodeEvent) {
        parentNodeToken = event.parentNodeToken
        position = event.position
        urlId = event.urlId
        categoryTreeName = FAIRE_CATEGORY_TREE
        active = event.active
        deleted = event.deleted
        pathIdentifier = event.pathIdentifier
        treeLevel = event.treeLevel
        englishDisplayName = event.englishDisplayName
        sourceVersion = event.version
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: CategoryTreeNodeEvent,
    ) {
        val newImages = DbLayoutImage.syncImages(session, images, event.images)
        images.clear()
        images.addAll(newImages)
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeEvent) {
        token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "category_tree_nodes_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<CategoryTreeNodeLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData> {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "category_tree_node_token", nullable = false)
            var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId

        @Column
        @Version
        var version: Long = 0
            protected set

        @Column
        override var sourceVersion: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(
            name = "category_tree_node_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var categoryTreeNode: DbCategoryTreeNode

        @Column
        lateinit var displayName: String

        @Column
        var uniqueDisplayName: String? = null

        override fun sync(event: CategoryTreeNodeLocalizedDataEvent) {
            displayName = event.displayNameTranslation.text
            uniqueDisplayName = event.uniqueDisplayNameTranslation?.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: CategoryTreeNodeLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                categoryTreeNodeToken = event.parentToken,
            )
        }
    }
}

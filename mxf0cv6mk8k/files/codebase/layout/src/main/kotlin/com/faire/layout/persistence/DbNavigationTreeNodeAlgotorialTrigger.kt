package com.faire.layout.persistence

import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.AlgotorialTrigger
import com.faire.yawn.YawnEntity
import javax.persistence.Column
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
@Table(name = "navigation_tree_node_algotorial_triggers")
internal class DbNavigationTreeNodeAlgotorialTrigger : DbEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbNavigationTreeNodeAlgotorialTrigger>
        protected set

    @Version
    @Column
    var version: Long = 0

    @Column(name = "algotorial_trigger_enum", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var algotorialTrigger: AlgotorialTrigger.AlgotorialTriggerKey

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token", updatable = false, nullable = false)
    lateinit var navigationTreeNode: DbNavigationTreeNode

    companion object {
        fun create(
            session: WriteSession,
            algotorialTriggerKey: AlgotorialTrigger.AlgotorialTriggerKey,
            navigationTreeNode: DbNavigationTreeNode,
        ): DbNavigationTreeNodeAlgotorialTrigger {
            val algotorialTrigger = DbNavigationTreeNodeAlgotorialTrigger()
            algotorialTrigger.id = Id.generate()
            algotorialTrigger.algotorialTrigger = algotorialTriggerKey
            algotorialTrigger.navigationTreeNode = navigationTreeNode
            session.save(algotorialTrigger)
            return algotorialTrigger
        }
    }
}

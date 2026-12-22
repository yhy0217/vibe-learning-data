package com.faire.shop_integration.link.brand

import com.faire.common.applyIfNotNull
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * Temporary table to store the release status of the product auto creation and status sync feature for a brand link.
 * The table is used to control the release of the features for new brands, so as the the feature is gradually released
 * we'll mark the feature as released when creating the brand link.
 *
 * TODO(FD-225901): remove this entity once the feature is fully released.
 */
@LoggedEntity
@Entity
@Table(name = "brand_links_release_statuses")
internal class DbBrandLinkReleaseStatuses : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkReleaseStatuses>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    var productAutoCreationAndStatusSyncReleased: Boolean = false
        protected set

    @Column(nullable = false, name = "creation_and_sync_released_for_existing_integration")
    var productAutoCreationAndStatusSyncReleasedForExistingIntegration: Boolean = false
        protected set

    @Column(nullable = false, name = "creation_and_sync_released_for_legacy_low_risk_integration")
    var productAutoCreationAndStatusSyncReleasedForLegacyLowRiskIntegration: Boolean = false
        protected set

    @Column(nullable = false, name = "creation_and_sync_released_for_legacy_high_risk_integration")
    var productAutoCreationAndStatusSyncReleasedForLegacyHighRiskIntegration: Boolean = false
        protected set

    @Column(nullable = false, name = "requires_post_force_migration_tasks")
    var requiresPostForceMigrationTasks: Boolean = false
        protected set

    fun releaseProductAutoCreationAndStatusSync() {
        productAutoCreationAndStatusSyncReleased = true
    }

    fun releaseProductAutoCreationAndStatusSyncForExistingIntegration() {
        productAutoCreationAndStatusSyncReleasedForExistingIntegration = true
    }

    fun markRequiresPostForceMigrationTasks() {
        requiresPostForceMigrationTasks = true
    }

    fun unmarkRequiresPostForceMigrationTasks() {
        requiresPostForceMigrationTasks = false
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandLink: DbBrandLink,
            productAutoCreationAndStatusSyncReleased: Boolean? = null,
            productAutoCreationAndStatusSyncReleasedForExistingIntegration: Boolean? = null,
        ): DbBrandLinkReleaseStatuses {
            return DbBrandLinkReleaseStatuses().apply {
                this.brandLink = brandLink
                applyIfNotNull(productAutoCreationAndStatusSyncReleased) {
                    this.productAutoCreationAndStatusSyncReleased = it
                }
                applyIfNotNull(productAutoCreationAndStatusSyncReleasedForExistingIntegration) {
                    this.productAutoCreationAndStatusSyncReleasedForExistingIntegration = it
                }
                session.save(this)
            }
        }
    }
}

package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.IMPORT_PREFERENCE_SETUP_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.MIGRATION_NOT_STARTED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.PUBLISHING_REVIEW_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.REAUTHORIZATION_FINISHED
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "product_auto_creation_and_status_sync_migrations")
internal class DbProductAutoCreationAndStatusSyncMigrations :
    DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductAutoCreationAndStatusSyncMigrations>

    @Column
    @Version
    var version: Long = 0

    @Column(name = "brand_link_id", nullable = false, updatable = false)
    lateinit var brandLinkId: Id<DbBrandLink>

    @Column(nullable = true)
    var introFinishedAt: Instant? = null

    @Column(nullable = true)
    var reauthorizationFinishedAt: Instant? = null

    @Column(nullable = true)
    var publishingReviewFinishedAt: Instant? = null

    @Column(nullable = true)
    var importPreferenceSetupFinishedAt: Instant? = null

    fun getLastCompletedMigrationStage(): ProductAutoCreationAndStatusSyncMigrationStage {
        return if (publishingReviewFinishedAt != null) {
            PUBLISHING_REVIEW_FINISHED
        } else if (importPreferenceSetupFinishedAt != null) {
            IMPORT_PREFERENCE_SETUP_FINISHED
        } else if (reauthorizationFinishedAt != null) {
            REAUTHORIZATION_FINISHED
        } else if (introFinishedAt != null) {
            INTRO_FINISHED
        } else {
            // This case will never happen because it won't have a record, but we keep it here anyway
            MIGRATION_NOT_STARTED
        }
    }

    fun markMigrationStageComplete(
        session: WriteSession,
        migrationStageToComplete: ProductAutoCreationAndStatusSyncMigrationStage,
        completedAt: Instant,
    ) {
        // Migration stage can only be completed once.
        // Therefore, we update the corresponding field only if it has a null value.
        when (migrationStageToComplete) {
            INTRO_FINISHED ->
                if (this.introFinishedAt == null) {
                    this.introFinishedAt = completedAt
                    session.update(this)
                }
            REAUTHORIZATION_FINISHED ->
                if (this.reauthorizationFinishedAt == null) {
                    this.reauthorizationFinishedAt = completedAt
                    session.update(this)
                }
            PUBLISHING_REVIEW_FINISHED ->
                if (this.publishingReviewFinishedAt == null) {
                    this.publishingReviewFinishedAt = completedAt
                    session.update(this)
                }
            IMPORT_PREFERENCE_SETUP_FINISHED -> {
                if (this.importPreferenceSetupFinishedAt == null) {
                    this.importPreferenceSetupFinishedAt = completedAt
                    session.update(this)
                }
            }
            MIGRATION_NOT_STARTED,
            ProductAutoCreationAndStatusSyncMigrationStage.PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_MIGRATION_STAGE_UNKNOWN,
            -> {
                throw IllegalArgumentException("[$migrationStageToComplete] is not allowed to be updated.")
            }
        }
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandLinkId: Id<DbBrandLink>,
            introFinishedAt: Instant? = null,
            reauthorizationFinishedAt: Instant? = null,
            publishingReviewFinishedAt: Instant? = null,
        ): DbProductAutoCreationAndStatusSyncMigrations {
            val dbProductAutoCreationAndStatusSyncMigrations = DbProductAutoCreationAndStatusSyncMigrations().apply {
                this.brandLinkId = brandLinkId
                this.introFinishedAt = introFinishedAt
                this.reauthorizationFinishedAt = reauthorizationFinishedAt
                this.publishingReviewFinishedAt = publishingReviewFinishedAt
            }

            return session.save(dbProductAutoCreationAndStatusSyncMigrations)
        }
    }
}

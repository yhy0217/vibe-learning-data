package com.faire.core.jobqueue

import com.faire.core.logging.LogMetadataKeys
import com.faire.localization.CurrentUserEntity
import com.google.inject.Key

interface EntitySpecificMqJob : MqJob {

    // TODO(ryan.orr) make non-null after deployed
    fun currentUserEntity(): CurrentUserEntity? = CurrentUserEntity.NoEntity

    /** Allows the job to seed the request scope when being handled. https://github.com/google/guice/wiki/Scopes */
    override fun seedMap(): Map<Key<*>, Any> {
        return super.seedMap() +
            additionalSeedMapEntries() +
            (currentUserEntity()?.seedMap() ?: mapOf())
    }

    override val loggingMdcContext: Map<String, String>
        get() = when (val entity = currentUserEntity()) {
            is CurrentUserEntity.Retailer -> mapOf(LogMetadataKeys.JOB_RETAILER_TOKEN to entity.token.toString())
            is CurrentUserEntity.Brand -> mapOf(LogMetadataKeys.JOB_BRAND_TOKEN to entity.token.toString())
            is CurrentUserEntity.EditAsBrand -> mapOf(
                LogMetadataKeys.JOB_BRAND_TOKEN to entity.brandToken.toString(),
                LogMetadataKeys.JOB_USER_TOKEN to entity.token.toString(),
            )
            is CurrentUserEntity.User -> mapOf(LogMetadataKeys.JOB_USER_TOKEN to entity.token.toString())
            else -> mapOf()
        }

    /** Additional job-specific entries to be combined into the base seed map */
    fun additionalSeedMapEntries(): Map<Key<*>, Any> = mapOf()
}

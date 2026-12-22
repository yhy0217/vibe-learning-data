package com.faire.core.event.entityset

import com.faire.persistence.DbEntity
import com.faire.persistence.SerializablePrimaryKey

data class PublishableEntityMetadata(
    val tableName: String,
    val getMigratingIdValue: (entity: DbEntity) -> SerializablePrimaryKey<*>?,
)

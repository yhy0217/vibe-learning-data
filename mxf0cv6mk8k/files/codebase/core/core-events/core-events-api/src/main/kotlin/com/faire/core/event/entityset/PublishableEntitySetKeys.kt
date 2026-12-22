package com.faire.core.event.entityset

import com.faire.persistence.DbEntity
import com.faire.persistence.entityset.EntityMappingKey
import kotlin.reflect.KClass

object PublishableTablesKey : EntityMappingKey<String, Class<out DbEntity>>

object PublishableMetadataKey : EntityMappingKey<KClass<out DbEntity>, PublishableEntityMetadata>

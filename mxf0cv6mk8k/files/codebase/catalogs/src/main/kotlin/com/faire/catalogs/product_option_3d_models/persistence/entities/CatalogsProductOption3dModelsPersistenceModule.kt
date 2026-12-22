package com.faire.catalogs.product_option_3d_models.persistence.entities

import com.faire.common.TokenType
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object CatalogsProductOption3dModelsPersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbProductOption3dModel::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.PRODUCT_OPTION_3D_MODEL to DbProductOption3dModel::class,
    )
}

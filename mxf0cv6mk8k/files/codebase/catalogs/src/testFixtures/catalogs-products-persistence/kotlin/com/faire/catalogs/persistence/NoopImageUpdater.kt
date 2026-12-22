package com.faire.catalogs.persistence

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.images.ImageUpdater
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image

/**
 * A no-op [ImageUpdater] for componentTests that need to satisfy the binding but don't exercise
 * image update behavior.
 */
object NoopImageUpdater : ImageUpdater {
    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: Token<USER>?,
    ) = Unit

    override fun setTags(session: WriteSession, dbImageEntity: DbImageEntity, tags: Set<String>) = Unit
    override fun removeTag(session: WriteSession, dbImageEntity: DbImageEntity, tag: String) = Unit
    override fun setType(session: WriteSession, dbImageEntity: DbImageEntity, type: Image.Type?) = Unit
    override fun addTag(session: WriteSession, dbImageEntity: DbImageEntity, tag: String) = Unit
}

package com.faire.misk.timeturner

import com.faire.common.TokenType
import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import com.google.inject.multibindings.MapBinder
import com.google.inject.multibindings.Multibinder
import misk.web.WebActionModule

object MiskTimeTurnerModule : KAbstractModule() {
    override fun configure() {
        MapBinder.newMapBinder(
            binder(),
            typeLiteral<TokenType>(),
            typeLiteral<Class<out DbEntity>>(),
        )
        Multibinder.newSetBinder(
            binder(),
            typeLiteral<Class<out DbEntity>>(),
        )

        install(WebActionModule.create<GetOwnedEntitiesAction>())
    }
}

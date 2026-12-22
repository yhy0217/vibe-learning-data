package com.faire.vendor.easypost.modules

import com.faire.ChildUser
import com.faire.FaireEntity
import com.faire.UpsDapGhostCarrierChildUser
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeUpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.UpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.api.WithHigherTimeout
import com.google.inject.Module
import com.google.inject.util.Modules

/**
 * Installs [EasyPostModule] with EasyPost API bindings overridden to fakes.
 *
 * Use in tests, and in dev/sandbox container types, to avoid hitting the real EasyPost service.
 *
 * Note: because this wraps [EasyPostModule] via [Modules.override], installing it brings in
 * [EasyPostModule]'s `@Provides` graph as well — the real providers are replaced, but their
 * parameter types must still be bindable in the surrounding injector.
 */
internal object FakeEasyPostModule : Module by Modules.override(EasyPostModule)
    .with(
        object : KAbstractModule() {
            override fun configure() {
                bind<EasyPostServiceApi>().annotatedWith(FaireEntity::class.java).to<FakeEasyPostServiceApi>()
                bind<EasyPostServiceApi>().annotatedWith(WithHigherTimeout::class.java).to<FakeEasyPostServiceApi>()
                bind<EasyPostServiceApi>().annotatedWith(ChildUser::class.java).to<FakeEasyPostServiceApi>()
                bind<UpsDapGhostAccountEasyPostServiceApi>()
                    .annotatedWith(UpsDapGhostCarrierChildUser::class.java).to<FakeUpsDapGhostAccountEasyPostServiceApi>()
                bindSet<ResettableFake> {
                    to<FakeEasyPostServiceApi>()
                }
            }
        },
    )

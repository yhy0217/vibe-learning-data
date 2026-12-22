package com.faire.catalogs.test.users

import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.BrandUserTesterScenarioDataResetter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.scenario.TestScenarioDataResetter
import com.google.inject.assistedinject.FactoryModuleBuilder

object UserTesterModule : KAbstractModule() {
    override fun configure() {
        install(FactoryModuleBuilder().build(AdminUserTester.AssistedFactory::class.java))
        install(FactoryModuleBuilder().build(BrandUserTester.Factory::class.java))
        install(FactoryModuleBuilder().build(RetailerUserTester.Factory::class.java))
        install(FactoryModuleBuilder().build(MakerEditorUserTester.AssistedFactory::class.java))

        bindSet<TestScenarioDataResetter<*>> {
            to<AdminUserTesterScenarioDataResetter>()
            to<BrandUserTesterScenarioDataResetter>()
            to<RetailerUserTesterScenarioDataResetter>()
            to<MakerEditorUserTesterScenarioDataResetter>()
        }
    }
}

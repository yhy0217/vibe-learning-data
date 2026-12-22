package com.faire.catalogs.test.users

import com.faire.scenario.TestScenarioDataResetter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MakerEditorUserTesterScenarioDataResetter @Inject constructor(
    private val makerEditorUserTesterFactory: MakerEditorUserTester.Factory,
) : TestScenarioDataResetter<MakerEditorUserTester> {
    override fun getHandledType(): Class<MakerEditorUserTester> {
        return MakerEditorUserTester::class.java
    }

    override fun resetTestData(testData: MakerEditorUserTester): MakerEditorUserTester {
        return makerEditorUserTesterFactory.create()
    }
}

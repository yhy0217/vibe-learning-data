package com.faire.catalogs.test.users

import com.faire.common.toToken
import com.faire.scenario.TestScenarioDataResetter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Optional

@Singleton
internal class AdminUserTesterScenarioDataResetter @Inject constructor(
    private val adminUserTesterFactory: AdminUserTester.Factory,
) : TestScenarioDataResetter<AdminUserTester> {
    override fun getHandledType(): Class<AdminUserTester> {
        return AdminUserTester::class.java
    }

    override fun resetTestData(testData: AdminUserTester): AdminUserTester {
        return adminUserTesterFactory.create(
            localeKey = testData.localeKey!!,
            additionalRoles = testData.basicUser.roles.toSet(),
            userToken = Optional.of(testData.basicUser.token!!.toToken()),
        )
    }
}

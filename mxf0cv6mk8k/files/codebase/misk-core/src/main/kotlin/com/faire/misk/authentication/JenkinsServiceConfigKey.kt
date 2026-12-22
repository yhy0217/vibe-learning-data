package com.faire.misk.authentication

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

internal enum class JenkinsServiceConfigKey(
    private val defaultValue: String?,
    override val shouldBeSecretConfigVar: Boolean = false,
) : ConfigKey by ConfigKeyData(defaultValue) {
    @Deprecated("Use the entry in JenkinsServiceSecretConfigKey instead")
    JENKINS_SHARED_SECRET(defaultValue = "", shouldBeSecretConfigVar = true),
}

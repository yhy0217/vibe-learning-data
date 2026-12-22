package com.faire.backfila.client

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

internal enum class BackfilaConfigKey(defaultValue: String) : ConfigKey by ConfigKeyData(defaultValue) {
    PUT_SETTINGS_MEMENTO_IN_BACKFILL_PARAMETERS("false"),
}

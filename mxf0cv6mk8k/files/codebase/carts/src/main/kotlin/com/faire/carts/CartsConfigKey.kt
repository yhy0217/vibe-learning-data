package com.faire.carts

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

internal enum class CartsConfigKey(defaultValue: String) : ConfigKey by ConfigKeyData(defaultValue)

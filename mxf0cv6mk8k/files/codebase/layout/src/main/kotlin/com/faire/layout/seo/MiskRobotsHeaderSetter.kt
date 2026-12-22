package com.faire.layout.seo

import com.faire.seo.RobotsHeaderSetter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MiskRobotsHeaderSetter @Inject constructor() : RobotsHeaderSetter {
    // TODO(shawn.hesch): Implement
    // No-op for Misk services. Header setting will be handled by interceptor in future.
    override fun disallowRobotIndexAndFollow() = Unit
}

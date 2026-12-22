/*
 * Copyright (C) Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Added for MCP per-tool access control; see misk-core/misk-mcp/README.md.
 */

package misk.mcp

import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import kotlin.reflect.KFunction

/**
 * Restricts who may call an MCP tool, like an `ApplicationInterceptor` restricts a web action.
 *
 * misk-mcp installs a factory that applies Misk access annotations on [McpTool.handle], such as
 * [misk.security.authz.Authenticated], with the same rules as web actions. Bind more factories with
 * `multibind<McpToolAuthorizer.Factory>()` to enforce other annotations. A caller may use a tool only if every
 * authorizer created for it allows them. The web action hosting the MCP endpoint still authorizes every request first.
 *
 * `tools/list` still lists every tool. Calling a tool the caller is not authorized for fails with a tool error.
 */
@ExperimentalMiskApi
interface McpToolAuthorizer {
    /** Decides whether [caller] may call the tool. [caller] is null if the request was not authenticated. */
    fun authorize(caller: MiskCaller?): Decision

    enum class Decision {
        ALLOW,
        DENY,
    }

    interface Factory {
        /**
         * Returns an authorizer for [tool], or null if this factory does not restrict it. [handle] is the function MCP
         * invokes for the tool: `handle(input)`, or `handle()` for the empty-input base classes. Called once per tool,
         * when the first server is created.
         */
        fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer?
    }
}

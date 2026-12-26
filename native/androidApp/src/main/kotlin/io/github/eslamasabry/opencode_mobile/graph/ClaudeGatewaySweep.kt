package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.core.data.kv.PrefType
import io.github.eslamasabry.oc.core.data.scope.KeyScope
import io.github.eslamasabry.oc.core.data.scope.KeyShape
import io.github.eslamasabry.oc.core.data.scope.ProfileScope
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayStore

/** Profile deletion removes the local gateway token (secret store) and the binding metadata (preferences). */
internal object ClaudeGatewaySweep {
    fun register(scope: ProfileScope) {
        scope.registerSecret(ClaudeGatewayStore.TOKEN_PREFIX, ":engine:agents")
        scope.register(
            KeyShape(
                ClaudeGatewayStore.BINDING_PREFIX,
                KeyScope.Profile,
                PrefType.Str,
                ":engine:agents",
                "Claude gateway provider binding metadata (never the upstream key)",
            ),
        )
    }
}

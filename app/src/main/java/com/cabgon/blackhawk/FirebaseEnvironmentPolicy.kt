package com.cabgon.blackhawk

/** Fail closed even if a flavor accidentally inherits a different google-services.json. */
object FirebaseEnvironmentPolicy {
    fun isLocalEmulatorHost(host: String) = host in setOf("127.0.0.1", "localhost", "10.0.2.2")
    fun isAllowed(environment: String, debuggable: Boolean, projectId: String?): Boolean =
        when (environment) {
            "prod" -> !debuggable && projectId == "blackhawk-maintenance"
            "dev" -> debuggable && projectId == "demo-bhm-dev"
            "staging" -> debuggable && projectId == "demo-bhm-staging"
            else -> false
        }
}

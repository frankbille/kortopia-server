package dk.frankbille.kortopia.server.settings

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer
import org.springframework.boot.diagnostics.FailureAnalysis

/** Says what to do, instead of a page of stack trace. Listed in META-INF/spring.factories. */
class UnsafeSettingsFailureAnalyzer : AbstractFailureAnalyzer<UnsafeSettingsException>() {

    override fun analyze(
        rootFailure: Throwable,
        cause: UnsafeSettingsException,
    ) = FailureAnalysis(
        cause.message,
        "Change the settings. They are explained in README.md.",
        cause,
    )
}

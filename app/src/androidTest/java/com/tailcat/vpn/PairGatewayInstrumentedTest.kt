package com.tailcat.vpn

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Test-only setup helper for live gateway tests without putting tokens in source control. */
@RunWith(AndroidJUnit4::class)
class PairGatewayInstrumentedTest {

    @Test
    fun configureShellAllowlist() {
        val application = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as TailcatApplication
        application.preferencesStore.splitTunnelIncludedApps =
            application.preferencesStore.splitTunnelIncludedApps + "com.android.shell"
        Thread.sleep(1_000)
        assertTrue("com.android.shell" in application.preferencesStore.splitTunnelIncludedApps)
    }

    @Test
    fun pairTokenFromInstrumentationArgument() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        // Shell setup streams the credential into the app sandbox with run-as.
        // Only the relative filename appears in instrumentation arguments.
        val token = arguments.getString("tokenFile")?.let { name ->
            require(name == "live-test-token") { "Unexpected credential filename" }
            val file = File(instrumentation.targetContext.filesDir, name)
            try {
                file.readText().trim()
            } finally {
                check(file.delete()) { "Could not remove temporary test credential" }
            }
        }.orEmpty()
        require(token.isNotBlank()) { "Provide a live gateway test credential" }

        val application = instrumentation.targetContext.applicationContext as TailcatApplication
        val result = application.profileRepository.addOrUpdateFromToken("Live test gateway", token)
        assertTrue(result.exceptionOrNull()?.message, result.isSuccess)

        Thread.sleep(1_000)
        assertTrue(!application.preferencesStore.savedProfilesJson.isNullOrBlank())
        assertTrue(!application.preferencesStore.activeProfileId.isNullOrBlank())
    }
}

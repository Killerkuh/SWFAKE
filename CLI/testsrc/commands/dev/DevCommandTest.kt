package de.steamwar.commands.dev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevCommandTest {

    private val command = DevCommand()

    @Test
    fun `supportedVersionJars keeps 21 on 1_21_6 and adds 26 for 26_3`() {
        assertEquals("/jars/paper-1.21.6.jar", command.supportedVersionJars[21])
        assertEquals("/jars/paper-26.3.jar", command.supportedVersionJars[26])
    }

    @Test
    fun `supportsLogStripColor is enabled for versions below 26 and disabled for 26_3`() {
        assertTrue(command.supportsLogStripColor(8, "/jars/paper-1.8.8.jar"))
        assertTrue(command.supportsLogStripColor(21, "/jars/paper-1.21.6.jar"))
        assertFalse(command.supportsLogStripColor(26, "/jars/paper-26.3.jar"))
        assertFalse(command.supportsLogStripColor(21, "/jars/paper-26.3.jar"))
        assertFalse(command.supportsLogStripColor(26, "/tmp/custom-server.jar"))
        assertTrue(command.supportsLogStripColor(21, "/tmp/custom-server.jar"))
    }

    @Test
    fun `defaultJavaExecutable picks Java 8, 21, and 25 by server version`() {
        assertEquals("/usr/lib/jvm/openj9-8/bin/java", command.defaultJavaExecutable("Bau8", false))
        assertEquals("/usr/lib/jvm/openj9-8/bin/java", command.defaultJavaExecutable("Bau10", false))
        assertEquals("/usr/lib/jvm/openj9-21/bin/java", command.defaultJavaExecutable("Bau21", false))
        assertEquals("/usr/lib/jvm/openj9-25/bin/java", command.defaultJavaExecutable("Bau26", true))
        assertEquals("/usr/lib/jvm/openj9-25/bin/java", command.defaultJavaExecutable("WarGear21", true))
    }

    @Test
    fun `buildEffectiveJvmArgs selects versioned Mixins agent without duplicating explicit agent`() {
        assertEquals(
            listOf("-Dpaper.disablePluginRemapping=true", "-javaagent:/jars/Mixins.jar=start"),
            command.buildEffectiveJvmArgs("Bau21", emptyList(), false)
        )
        assertEquals(
            listOf("-Dpaper.disablePluginRemapping=true", "-javaagent:/jars/26.3/Mixins.jar=start"),
            command.buildEffectiveJvmArgs("Bau26", emptyList(), true)
        )
        assertEquals(
            listOf("-javaagent:/jars/Mixins.jar=start", "-Dpaper.disablePluginRemapping=true"),
            command.buildEffectiveJvmArgs("WarGear21", listOf("-javaagent:/jars/Mixins.jar=start"), true)
        )
        assertEquals(
            emptyList<String>(),
            command.buildEffectiveJvmArgs("Velocity", emptyList(), false)
        )
    }
}

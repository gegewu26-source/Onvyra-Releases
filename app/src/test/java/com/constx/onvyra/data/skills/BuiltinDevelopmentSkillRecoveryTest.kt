package com.constx.onvyra.data.skills

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BuiltinDevelopmentSkillRecoveryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun oneUnreadableDevelopmentSkillDoesNotHideTheOthers() {
        val staging = temporaryFolder.newFolder("staging")
        val attempted = mutableListOf<String>()

        BuiltinSkills.recoverDevelopmentSkills(staging) { name, output ->
            attempted += name
            assertTrue(output.mkdir())
            output.resolve("SKILL.md").writeText("Synthetic development skill")
            if (name == "flutter") throw IOException("Synthetic unreadable supporting file")
        }

        assertEquals(
            listOf("android-emulator-skill", "android-gradle-logic", "android-release", "flutter", "skill-creator"),
            attempted,
        )
        assertFalse(staging.resolve("flutter").exists())
        assertTrue(staging.resolve("skill-creator/SKILL.md").isFile)
        assertEquals(attempted.size - 1, staging.listFiles()?.size)
    }
}

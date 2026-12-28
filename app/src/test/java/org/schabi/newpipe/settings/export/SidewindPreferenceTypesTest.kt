/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.settings.export

import android.content.SharedPreferences
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.createTempFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.Mockito.withSettings
import org.schabi.newpipe.streams.io.StoredFileHelper
import us.shandian.giga.io.FileStream

class SidewindPreferenceTypesTest {

    @Test
    fun `JSON settings are restored with the types the app reads them as`() {
        val zip = createTempFile(suffix = ".zip").toFile()
        try {
            ZipOutputStream(zip.outputStream()).use { out ->
                out.putNextEntry(ZipEntry(BackupFileLocator.FILE_NAME_JSON_PREFS))
                out.write(
                    """
                    {"kao_last_checked": 0,
                     "update_expiry_key": 1766400000000,
                     "playback_speed_key": 1.5,
                     "downloads_max_retry_count": 3}
                    """.toByteArray()
                )
                out.closeEntry()
            }
            val file = Mockito.mock(StoredFileHelper::class.java, withSettings().stubOnly())
            `when`(file.stream).thenReturn(FileStream(zip))
            val preferences = Mockito.mock(SharedPreferences::class.java, withSettings().stubOnly())
            val editor = Mockito.mock(SharedPreferences.Editor::class.java)
            `when`(preferences.edit()).thenReturn(editor)
            `when`(editor.commit()).thenReturn(true)

            val locator = Mockito.mock(BackupFileLocator::class.java, withSettings().stubOnly())
            ImportExportManager(locator).loadJsonPrefs(file, preferences)

            // 0 is an Int in JSON, but the app reads it with getLong()
            verify(editor).putLong("kao_last_checked", 0L)
            verify(editor, never()).putInt("kao_last_checked", 0)
            verify(editor).putLong("update_expiry_key", 1766400000000L)
            // decimals come back as Double, which used to be dropped
            verify(editor).putFloat("playback_speed_key", 1.5f)
            verify(editor).putInt("downloads_max_retry_count", 3)
        } finally {
            zip.delete()
        }
    }

    @Test
    fun `Long settings saved as Int by an older import are repaired`() {
        val preferences = Mockito.mock(SharedPreferences::class.java, withSettings().stubOnly())
        val editor = Mockito.mock(SharedPreferences.Editor::class.java)
        `when`(preferences.edit()).thenReturn(editor)
        `when`(preferences.all).thenReturn(
            // typed as Any, or Kotlin would make every number here a Long
            mapOf<String, Any>("kao_last_checked" to 0, "update_expiry_key" to 5L, "other" to 7)
        )

        repairLongPreferences(preferences)

        verify(editor).putLong("kao_last_checked", 0L)
        verify(editor, never()).putLong(Mockito.eq("update_expiry_key"), Mockito.anyLong())
        verify(editor, never()).putLong(Mockito.eq("other"), Mockito.anyLong())
        verify(editor).apply()
    }

    @Test
    fun `Nothing is written when no Long setting needs repair`() {
        val preferences = Mockito.mock(SharedPreferences::class.java)
        `when`(preferences.all).thenReturn(mapOf("kao_last_checked" to 0L))

        repairLongPreferences(preferences)

        verify(preferences, never()).edit()
    }

    @Test
    fun `Every Long setting the app uses is listed`() {
        val strings = stringResources()
        val found = mutableSetOf<String>()
        File("src/main/java").walkTopDown()
            .filter { it.extension == "java" || it.extension == "kt" }
            .forEach { source ->
                val text = source.readText()
                // e.g. final var lastCheckKey = getString(R.string.kao_last_checked_key);
                val variables = KEY_VARIABLE.findAll(text)
                    .associate { it.groupValues[1] to it.groupValues[2] }
                LONG_CALL.findAll(text).forEach { call ->
                    val key = call.groupValues[1]
                    val name = STRING_RES.find(key)?.groupValues?.get(1) ?: variables[key.trim()]
                    if (name != null) {
                        found += strings[name] ?: error("No string resource $name ($source)")
                    }
                }
            }

        assertTrue("found no Long settings at all: the scan is broken", found.isNotEmpty())
        assertEquals(
            "Long settings in the code vs LONG_PREFERENCE_KEYS",
            found.sorted(),
            LONG_PREFERENCE_KEYS.sorted()
        )
    }

    private fun stringResources(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        File("src/main/res/values").listFiles { f -> f.extension == "xml" }!!.forEach { xml ->
            val nodes = builder.parse(xml).getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                result[node.attributes.getNamedItem("name").nodeValue] = node.textContent
            }
        }
        return result
    }

    private companion object {
        // the first argument of getLong(...)/putLong(...), up to the comma
        val LONG_CALL = Regex("""\.(?:get|put)Long\(\s*([^,()]*(?:\([^()]*\))?[^,()]*?)\s*,""")
        val STRING_RES = Regex("""R\.string\.(\w+)""")
        val KEY_VARIABLE = Regex("""(\w+)\s*=\s*[\w.]*getString\(\s*R\.string\.(\w+)\s*\)""")
    }
}

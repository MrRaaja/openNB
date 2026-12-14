package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The Termux script must at least parse: a stray quote in a prompt once broke every check. */
class ScriptTest {
    @Test fun scriptParses() {
        val bash = listOf("/bin/bash", "/usr/bin/bash").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("bash not available", bash != null)
        val f = Files.createTempFile("opennb", ".sh").toFile()
        f.writeText(SCRIPT)
        val p = ProcessBuilder(bash!!.path, "-n", f.path).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals("bash -n: $out", 0, p.waitFor())
        f.delete()
    }
}

package com.vani.app

import com.vani.app.executor.FileFailure
import com.vani.app.executor.FileOps
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FileOpsTest {
    private fun setup(): Pair<File, FileOps> {
        val r = java.nio.file.Files.createTempDirectory("st").toFile()
        File(r, "Download").mkdirs(); File(r, "Documents").mkdirs()
        File(r, "Download/a.apk").writeText("x".repeat(3000)); File(r, "Download/report.pdf").writeText("hello"); File(r, "Documents/report2.pdf").writeText("hello")
        File(r, "Documents/d1.txt").writeText("same"); File(r, "Download/d2.txt").writeText("same")
        return r to FileOps(r, File(r, ".VaniTrash"))
    }
    @Test fun aliasesAndAmbiguity() {
        val (_, fo) = setup()
        assertEquals("Download", fo.resolve("downloads").name); assertEquals("Download", fo.resolve("डाउनलोड").name)
        try { fo.resolve("report"); fail() } catch (e: FileFailure) { assertTrue(e.message!!.startsWith("AMBIGUOUS")) }
        try { fo.resolve("/etc/passwd"); fail() } catch (e: FileFailure) { assertTrue(e.message!!.contains("outside")) }
    }
    @Test fun moveCopyRenameNeverOverwrite() {
        val (r, fo) = setup()
        fo.move(File(r, "Download/report.pdf"), File(r, "Documents"))
        assertTrue(File(r, "Documents/report.pdf").exists() && !File(r, "Download/report.pdf").exists())
        fo.copy(File(r, "Documents/report.pdf"), File(r, "Documents")); assertTrue(File(r, "Documents/report (1).pdf").exists())
        try { fo.rename(File(r, "Documents/report.pdf"), "d1.txt"); fail() } catch (e: FileFailure) { assertTrue(e.message!!.contains("already exists")) }
    }
    @Test fun deleteGoesToTrashAndUndoRestores() {
        val (r, fo) = setup()
        fo.delete(File(r, "Download/a.apk")); assertFalse(File(r, "Download/a.apk").exists())
        fo.undoLast(); assertTrue(File(r, "Download/a.apk").exists())
        fo.delete(File(r, "Download/a.apk")); fo.restore("a.apk"); assertTrue(File(r, "Download/a.apk").exists())
        try { fo.delete(r); fail() } catch (e: FileFailure) { }
    }
    @Test fun selectAndDuplicates() {
        val (r, fo) = setup()
        assertEquals(1, fo.select(File(r, "Download"), "*.apk").size)
        assertTrue(fo.duplicates(r).any { g -> g.map { it.name }.toSet() == setOf("d1.txt", "d2.txt") })
    }
    @Test fun zipSlipIsRefused() {
        val (r, fo) = setup()
        val evil = File(r, "evil.zip"); java.util.zip.ZipOutputStream(evil.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("../../pwn.txt")); it.write(1); it.closeEntry() }
        try { fo.unzip(evil, File(r, "Download")); fail() } catch (e: FileFailure) { assertTrue(e.message!!.contains("unsafe")) }
    }

    @Test fun typeFilterAndPrefixMove() {
        val (r, fo) = setup()
        File(r, "Download/p.JPG").writeText("i"); File(r, "Download/v.mp4").writeText("v")
        assertEquals(listOf("p.JPG"), fo.select(File(r, "Download"), "type:images").map { it.name })
        assertEquals(listOf("a.apk"), fo.select(File(r, "Download"), "type:apk").map { it.name })
        File(r, "foo").mkdirs(); File(r, "foobar").mkdirs(); File(r, "foo/x.txt").writeText("x")
        fo.move(File(r, "foo"), File(r, "foobar"))   // used to be refused: "foobar" starts with "foo"
        assertTrue(File(r, "foobar/foo/x.txt").exists())
    }
    @Test fun zipSkipsItselfAndBinaryReadRefused() {
        val (r, fo) = setup()
        fo.zip(listOf(File(r, "Download")), File(r, "Download/all.zip"))
        assertTrue(File(r, "Download/all.zip").length() > 0)
        File(r, "Download/b.bin").writeBytes(byteArrayOf(0, 1, 2, 0, 5))
        try { fo.readText(File(r, "Download/b.bin")); fail() } catch (e: FileFailure) { assertTrue(e.message!!.contains("not a text file")) }
    }
    @Test fun oldTrashIsPurged() {
        val (r, fo) = setup()
        fo.delete(File(r, "Download/d2.txt"))
        val idx = File(r, ".VaniTrash/index.tsv")
        idx.writeText(idx.readLines().joinToString("\n", postfix = "\n") { l -> val p = l.split('\t'); p[0] + "\t" + p[1] + "\t" + (System.currentTimeMillis() - 40 * 86_400_000L) })
        assertEquals(1, fo.purgeOld(30))
        assertEquals("The trash is empty.", fo.listTrash())
    }
}

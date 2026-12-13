package com.vani.app

import com.vani.app.assistant.*
import com.vani.app.executor.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TimeZone
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun tmp(): File = java.nio.file.Files.createTempDirectory("vani").toFile()
private fun File.put(path: String, text: String, ageDays: Int = 0, bytes: Int = 0): File {
    val f = File(this, path); f.parentFile.mkdirs()
    if (bytes > 0) f.writeBytes(ByteArray(bytes) { (it % 251).toByte() }) else f.writeText(text)
    if (ageDays > 0) f.setLastModified(System.currentTimeMillis() - ageDays * 86_400_000L)
    return f
}

class SmartCleanupTest {
    private fun setup(): Triple<File, FileOps, SmartFiles> { val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); return Triple(r, fo, SmartFiles(fo, r)) }

    @Test fun planFindsOldApksDuplicatePhotosEmptyFoldersAndBigWhatsAppMedia() {
        val (r, _, sf) = setup()
        r.put("Download/old.apk", "x", ageDays = 20); r.put("Download/new.apk", "y", ageDays = 1)
        r.put("DCIM/Camera/a.jpg", "same-photo", ageDays = 5); r.put("DCIM/Camera/b.jpg", "same-photo", ageDays = 2); r.put("DCIM/Camera/c.jpg", "other")
        r.put("Download/notes.txt", "same-photo")   // identical bytes but not a photo
        File(r, "Documents/empty/deeper").mkdirs(); File(r, "Documents/keep").mkdirs(); r.put("Documents/keep/f.txt", "k")
        r.put("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/big.mp4", "", bytes = 2 * 1024 * 1024)
        r.put("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/small.mp4", "s")
        val p = sf.plan(apkDays = 7, bigMB = 1.0)
        assertEquals(listOf("old.apk"), p.apks.map { it.name })
        assertEquals(listOf("b.jpg"), p.dupePhotos.map { it.name })          // the oldest copy (a.jpg) is kept
        assertEquals(listOf("big.mp4"), p.bigWhatsApp.map { it.name })
        assertTrue(p.emptyFolders.map { it.name }.containsAll(listOf("empty", "deeper")))
        assertFalse(p.emptyFolders.any { it.name == "keep" })
    }

    @Test fun runMovesToTrashRemovesEmptyFoldersAndReportsWhatHappened() {
        val (r, _, sf) = setup()
        r.put("Download/old.apk", "x", ageDays = 20); File(r, "Documents/empty/deeper").mkdirs(); r.put("Pictures/Trips/one.jpg", "p"); r.put("Pictures/Trips/two.jpg", "p")
        val msg = sf.run(sf.plan(apkDays = 7))
        assertTrue(msg, msg.startsWith("VERIFIED"))
        assertFalse(File(r, "Download/old.apk").exists())
        assertTrue(File(r, ".VaniTrash").exists())
        assertFalse(File(r, "Documents/empty").exists())
        assertTrue(File(r, "Documents").exists())                              // top-level folders are never removed
        assertEquals(1, File(r, "Pictures/Trips").listFiles()!!.size)          // one of the identical photos stays
    }

    @Test fun nothingToCleanIsSaidPlainly() {
        val (r, _, sf) = setup(); r.put("Documents/a.txt", "a")
        assertTrue(sf.describe(sf.plan()).startsWith("Nothing to clean"))
    }

    @Test fun protectedFoldersSurvive() {
        val (r, fo, _) = setup()
        File(r, "DCIM").mkdirs(); File(r, "Android/media/x").mkdirs(); File(r, ".hidden/y").mkdirs(); File(r, "Music/Old/Empty").mkdirs()
        val names = fo.emptyFolders(r).map { it.name }
        assertTrue(names.containsAll(listOf("Old", "Empty")))
        assertFalse(names.any { it in setOf("DCIM", "x", "y", ".hidden", "Android", "Music") })
        assertFalse(fo.removeEmptyFolder(r))
    }
}

class PhotoHelpersTest {
    @Test fun lastPhotosNewestFirstAndScreenshotsKeptApart() {
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); val sf = SmartFiles(fo, r)
        for (i in 1..5) r.put("DCIM/Camera/p$i.jpg", "p$i", ageDays = 10 - i)
        r.put("DCIM/Camera/.trashed-old.jpg", "t"); r.put("DCIM/Camera/clip.mp4", "v")
        r.put("Pictures/Screenshots/s1.png", "s", ageDays = 1)
        assertEquals(listOf("p5.jpg", "p4.jpg", "p3.jpg"), sf.latest("photo", 3).map { it.name })
        assertEquals(listOf("s1.png"), sf.latest("screenshot", 3).map { it.name })
    }

    @Test fun renameScreenshotsByDate() {
        val tz = TimeZone.getTimeZone("UTC")
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); val sf = SmartFiles(fo, r)
        val dir = File(r, "Pictures/Screenshots")
        r.put("Pictures/Screenshots/Screenshot_20251210-142233.png", "a"); r.put("Pictures/Screenshots/Screenshot_20251210-142233_Chrome.png", "b")
        val plain = r.put("Pictures/Screenshots/IMG.png", "c"); plain.setLastModified(1_765_000_000_000L)
        val renamed = sf.renameByDate(dir, tz)
        assertEquals(3, renamed.size)
        val names = dir.list()!!.toSet()
        assertTrue(names.toString(), "Screenshot 2025-12-10 14.22.33.png" in names)
        assertTrue(names.toString(), "Screenshot 2025-12-10 14.22.33_2.png" in names)
        assertTrue(names.any { it.startsWith("Screenshot 2025-12-06") })
        assertEquals(0, sf.renameByDate(dir, tz).size)                          // second run changes nothing
    }

    @Test fun takenAtIgnoresNonsenseStamps() {
        val f = tmp().put("Screenshot_99999999-999999.png", "x"); f.setLastModified(123_000L)
        assertEquals(123_000L, SmartFiles.takenAt(f))
    }
}

class ContentSearchTest {
    private fun deflate(b: ByteArray): ByteArray { val d = Deflater(); d.setInput(b); d.finish(); val o = ByteArrayOutputStream(); val buf = ByteArray(1024); while (!d.finished()) o.write(buf, 0, d.deflate(buf)); return o.toByteArray() }

    private fun pdf(vararg streams: String): ByteArray {
        val o = ByteArrayOutputStream(); o.write("%PDF-1.5\n".toByteArray())
        for ((i, s) in streams.withIndex()) {
            val z = deflate(s.toByteArray(Charsets.ISO_8859_1))
            o.write("${i + 1} 0 obj\n<< /Length ${z.size} /Filter /FlateDecode >>\nstream\n".toByteArray()); o.write(z); o.write("\nendstream\nendobj\n".toByteArray())
        }
        o.write("%%EOF".toByteArray()); return o.toByteArray()
    }

    @Test fun pdfWithPlainTextOperators() {
        val bytes = pdf("BT /F1 12 Tf 72 700 Td (Electricity Bill for November) Tj 0 -14 Td [(Amount) -300 (due: 1,240) 20 (.00)] TJ ET")
        val t = PdfText.extract(bytes)
        assertTrue(t, t.contains("Electricity Bill for November"))
        assertTrue(t, t.contains("Amount due: 1,240.00"))
    }

    @Test fun pdfWithHexGlyphsAndToUnicodeTable() {
        // glyph ids 0001..0004 stand for E l e c ; range maps 0005-0007 to digits 1 2 3 through an array-free range
        val cmap = "/CIDInit begincmap 1 begincodespacerange <0000> <FFFF> endcodespacerange 4 beginbfchar <0001> <0045> <0002> <006C> <0003> <0065> <0004> <0063> endbfchar 1 beginbfrange <0005> <0007> <0031> endbfrange endcmap"
        val bytes = pdf(cmap, "BT /F1 10 Tf <00010002000300040005000600070001> Tj ET")
        assertEquals("Elec123E", PdfText.extract(bytes))
    }

    @Test fun pdfWithEscapesAndNesting() {
        val t = PdfText.extract(pdf("BT (Rent \\(paid\\) \\101\\102 a(b)c) Tj ET"))
        assertTrue(t, t.contains("Rent (paid) AB a(b)c"))
    }

    @Test fun garbageAndEncryptedPdfsGiveEmptyTextNotCrashes() {
        assertEquals("", PdfText.extract(ByteArray(0)))
        assertEquals("", PdfText.extract("%PDF-1.4 stream\nnot really\nendstream".toByteArray()))
    }

    private fun officeFile(f: File, entry: String, xml: String) { ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry(entry)); z.write(xml.toByteArray()); z.closeEntry() } }

    @Test fun docxXlsxAndPlainText() {
        val d = tmp()
        officeFile(File(d, "bill.docx"), "word/document.xml", "<w:document><w:body><w:p><w:r><w:t>Electricity &amp; Water bill</w:t></w:r></w:p></w:body></w:document>")
        officeFile(File(d, "sheet.xlsx"), "xl/sharedStrings.xml", "<sst><si><t>Rent</t></si><si><t>Groceries</t></si></sst>")
        File(d, "todo.txt").writeText("pay the electricity bill tomorrow")
        assertTrue(TextExtract.extract(File(d, "bill.docx")).contains("Electricity & Water bill"))
        assertTrue(TextExtract.extract(File(d, "sheet.xlsx")).contains("Groceries"))
        assertTrue(TextExtract.extract(File(d, "todo.txt")).contains("electricity"))
        assertEquals("", TextExtract.extract(File(d, "missing.pdf")))
    }

    @Test fun searchFindsThePdfThatMentionsAPhrase() {
        val d = tmp()
        File(d, "a.pdf").writeBytes(pdf("BT (Your Electricity Bill is ready) Tj ET")); File(d, "b.pdf").writeBytes(pdf("BT (School fee receipt) Tj ET"))
        File(d, "c.txt").writeText("electricity maybe"); File(d, "bill-electricity.pdf").writeBytes(pdf("BT (Nothing here) Tj ET"))
        val r = ContentSearch().search(d.listFiles()!!.toList(), "find the PDF that mentions electricity bill")
        val names = r.hits.map { it.file.name }
        assertTrue(names.toString(), "a.pdf" in names && "bill-electricity.pdf" in names)
        assertFalse("b.pdf" in names); assertFalse("c.txt" in names)          // c.txt has no word "bill"
        assertTrue(r.hits.first { it.file.name == "a.pdf" }.snippet.contains("Electricity Bill"))
        assertTrue(r.complete)
    }

    @Test fun searchStopsAtItsTimeLimitAndSaysSo() {
        val d = tmp(); for (i in 1..5) File(d, "f$i.txt").writeText("alpha $i")
        var t = 0L
        val r = ContentSearch { t += 10_000; t }.search(d.listFiles()!!.toList(), "alpha", budgetMs = 15_000)
        assertFalse(r.complete); assertTrue(r.scanned < 5)
    }

    @Test fun questionWordsAreNotSearchTerms() {
        assertEquals(listOf("electricity", "bill"), ContentSearch.tokens("find the PDF that mentions electricity bills"))
        assertTrue(ContentSearch().search(emptyList(), "find the file").hits.isEmpty())
    }
}

class OrganizerTest {
    @Test fun spokenKindsBecomeWildcards() {
        assertEquals("*.pdf", OrgRule.normalizePattern("PDFs")); assertEquals("*.pdf", OrgRule.normalizePattern("a pdf".removePrefix("a ")))
        assertEquals("*.apk", OrgRule.normalizePattern("apk")); assertEquals("*.zip,*.rar,*.7z", OrgRule.normalizePattern("zips"))
        assertEquals("*.pdf,*.docx", OrgRule.normalizePattern("pdf or docx")); assertEquals("*invoice*", OrgRule.normalizePattern("invoice"))
        assertEquals("*.txt", OrgRule.normalizePattern("*.txt")); assertEquals("*.mp3", OrgRule.normalizePattern(".mp3"))
    }

    @Test fun rulesSurviveARestartAndAreNotDuplicated() {
        val f = File(tmp(), "rules.tsv"); val s = OrgRuleStore(f)
        val a = s.add("*.pdf", "Download", "Documents"); val dup = s.add("*.pdf", "Download", "Documents"); val b = s.add("*.apk", "Download", "Documents/Apps")
        assertEquals(a.id, dup.id); assertEquals(2, OrgRuleStore(f).load().size); assertNotEquals(a.id, b.id)
        assertEquals(1, s.remove("apk").size); assertEquals(listOf("*.pdf"), OrgRuleStore(f).load().map { it.pattern })
        assertEquals(1, s.setEnabled("R1", false)); assertFalse(OrgRuleStore(f).load()[0].enabled)
    }

    @Test fun movesSettledMatchesOnlyAndLeavesDownloadsInProgress() {
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); val org = Organizer(fo, r)
        val old = System.currentTimeMillis() - 60_000
        r.put("Download/bill.pdf", "p").setLastModified(old); r.put("Download/photo.jpg", "j").setLastModified(old)
        r.put("Download/big.pdf.crdownload", "partial").setLastModified(old); r.put("Download/fresh.pdf", "f")   // just written
        File(r, "Documents").mkdirs(); r.put("Download/sub/deep.pdf", "d").setLastModified(old)
        val run = org.apply(listOf(OrgRule("R1", "*.pdf", "Download", "Documents")))
        assertEquals(listOf("bill.pdf -> Documents"), run.moved); assertEquals(1, run.pending)
        assertTrue(File(r, "Documents/bill.pdf").exists() && !File(r, "Download/bill.pdf").exists())
        assertTrue(File(r, "Download/photo.jpg").exists() && File(r, "Download/big.pdf.crdownload").exists() && File(r, "Download/sub/deep.pdf").exists())
    }

    @Test fun nameClashesNeverOverwriteAndCopyRulesDoNotRepeat() {
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); val org = Organizer(fo, r); val old = System.currentTimeMillis() - 60_000
        r.put("Download/a.pdf", "new").setLastModified(old); r.put("Documents/a.pdf", "existing")
        org.apply(listOf(OrgRule("R1", "*.pdf", "Download", "Documents")))
        assertEquals("existing", File(r, "Documents/a.pdf").readText()); assertEquals("new", File(r, "Documents/a (1).pdf").readText())
        r.put("Download/b.txt", "b").setLastModified(old)
        val c = listOf(OrgRule("R2", "*.txt", "Download", "Backup", "copy"))
        assertEquals(1, org.apply(c).moved.size); assertEquals(0, org.apply(c).moved.size)
        assertTrue(File(r, "Download/b.txt").exists() && File(r, "Backup/b.txt").exists())
    }

    @Test fun destinationInsideSourceDoesNotLoop() {
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); val org = Organizer(fo, r); val old = System.currentTimeMillis() - 60_000
        r.put("Download/a.pdf", "a").setLastModified(old)
        val rule = listOf(OrgRule("R1", "*.pdf", "Download", "Download/PDFs"))
        org.apply(rule); assertEquals(0, org.apply(rule).moved.size); assertTrue(File(r, "Download/PDFs/a.pdf").exists())
    }

    @Test fun disabledRulesAreSkipped() {
        val r = tmp(); val fo = FileOps(r, File(r, ".VaniTrash")); r.put("Download/a.pdf", "a").setLastModified(1000)
        assertEquals(0, Organizer(fo, r).apply(listOf(OrgRule("R1", "*.pdf", "Download", "Documents", enabled = false))).moved.size)
    }
}

class GroupsAndNotesTest {
    @Test fun groupNamesAreForgivingAndMembersKeepNumbers() {
        val s = GroupStore(File(tmp(), "g.tsv"))
        assertEquals(listOf("Mom", "Dad", "Rahul"), s.add("Family", Names.split("Mom, Dad and Rahul").map { Member(it, "") }))
        assertEquals(emptyList<String>(), s.add("the family group", listOf(Member("mom", ""))))            // already in
        assertEquals(3, s.members("Families").size); assertEquals("Family" to 3, s.groups().single())
        s.add("family", listOf(Member("Anita", "+91 98765 43210")))
        assertEquals("+91 98765 43210", s.members("family").last().number)
        assertEquals(listOf("Dad"), s.remove("family", listOf("dad"))); assertEquals(listOf("Family"), s.groupsOf("RAHUL"))
        assertEquals(3, s.delete("family")); assertTrue(s.groups().isEmpty())
    }

    @Test fun notesAndRemindersAttachToAPerson() {
        var now = 1_000_000L; val s = NoteStore(File(tmp(), "n.tsv")) { now }
        s.add("Rahul", "prefers WhatsApp"); s.add("Rahul Sharma", "other person"); val r = s.add("rahul", "call about the loan", remindAt = now + 3600_000)
        assertEquals(listOf("prefers WhatsApp", "call about the loan"), s.forContact("Rahul").map { it.text })
        assertEquals(listOf(r.id), s.upcoming().map { it.id })
        now += 2 * 3600_000; assertTrue(s.upcoming().isEmpty())
        assertEquals(1, s.remove("Rahul", "whatsapp")); assertEquals(1, s.remove("Rahul")); assertEquals(1, s.forContact("Rahul Sharma").size)
        assertEquals("Call Rahul", s.reminderText("Rahul", "call Rahul")); assertEquals("Pay back - Rahul", s.reminderText("Rahul", "pay back"))
    }
}

class ClipHistoryTest {
    @Test fun keepsTheLastTenNewestFirstWithoutRepeats() {
        var t = 0L; val h = ClipHistory(null, 10) { ++t }
        for (i in 1..12) h.add("copy number $i")
        assertEquals(10, h.last().size); assertEquals("copy number 12", h.get(1)!!.text); assertEquals("copy number 3", h.get(10)!!.text)
        assertFalse(h.add("copy number 12"))                                   // same as newest
        h.add("copy number 5"); assertEquals("copy number 5", h.get(1)!!.text); assertEquals(1, h.last().count { it.text == "copy number 5" })
    }

    @Test fun searchByVoiceWords() {
        val h = ClipHistory(null); h.add("Flat 4B, Green Park, Delhi"); h.add("https://example.com/invoice/88"); h.add("meet at 6 pm")
        assertEquals(listOf("Flat 4B, Green Park, Delhi"), h.search("the one with green park").map { it.text })
        assertEquals(1, h.search("the invoice that I copied").size); assertTrue(h.search("nothing like this").isEmpty())
    }

    @Test fun oneTimeCodesBlankAndHugeTextHandledSafely() {
        val h = ClipHistory(null)
        assertFalse(h.add("482913")); assertFalse(h.add("   ")); assertTrue(h.add("order 482913 shipped"))
        h.add("x".repeat(10_000)); assertEquals(ClipHistory.MAX_CHARS, h.get(1)!!.text.length)
    }

    @Test fun survivesRestartWithNewlinesAndTabs() {
        val f = File(tmp(), "clip.tsv"); ClipHistory(f).add("line1\nline2\tTabbed \\ slash")
        assertEquals("line1\nline2\tTabbed \\ slash", ClipHistory(f).get(1)!!.text)
        ClipHistory(f).clear(); assertNull(ClipHistory(f).get(1))
    }

    @Test fun whenAndroidRefusesTheClipboardTheRecentSelectionIsUsed() {
        assertEquals("from clip", CopyCapture.pick("from clip", "selected", 100, 200))
        assertEquals("selected", CopyCapture.pick(null, "selected", 100, 5_000)); assertEquals("selected", CopyCapture.pick("  ", "selected", 100, 5_000))
        assertNull(CopyCapture.pick(null, "selected", 100, 100 + CopyCapture.SELECTION_WINDOW_MS + 1)); assertNull(CopyCapture.pick(null, null, 0, 0))
    }
}

class AppRulesTest {
    private val now = 1000L * 86_400_000L
    private fun app(pkg: String, label: String, mb: Long, usedDaysAgo: Int?, system: Boolean = false, installedDaysAgo: Int = 200) =
        AppUsage(pkg, label, mb * 1048576, if (usedDaysAgo == null) 0 else now - usedDaysAgo * 86_400_000L, system, now - installedDaysAgo * 86_400_000L)
    private val rows = listOf(app("com.whatsapp", "WhatsApp", 900, 0), app("com.game.old", "Old Game", 1500, 90), app("com.tool.rare", "Rare Tool", 20, 45), app("com.never.used", "Never Used", 5, null),
        app("com.fresh", "Fresh App", 60, null, installedDaysAgo = 3), app("com.android.settings", "Settings", 10, 100, system = true), app("com.vani.app", "Vani", 80, 0), app("com.google.android.dialer", "Phone", 30, 400))

    @Test fun biggestAppsFirst() = assertEquals(listOf("Old Game", "WhatsApp", "Vani"), AppRules.biggest(rows, 3, "com.vani.app").map { it.label })

    @Test fun unusedNeverIncludesProtectedSystemOrRecentApps() {
        val u = AppRules.unused(rows, 30, now, "com.vani.app").map { it.label }
        assertEquals(listOf("Never Used", "Old Game", "Rare Tool"), u)                    // longest unused first
        assertTrue("Fresh App" !in u && "Vani" !in u && "Phone" !in u && "Settings" !in u && "WhatsApp" !in u)
    }

    @Test fun findsAnAppByASpokenName() {
        assertEquals("WhatsApp", AppRules.find(rows, "whatsapp").single().label); assertEquals("Old Game", AppRules.find(rows, "old game").single().label)
        assertEquals("Rare Tool", AppRules.find(rows, "rare").single().label); assertTrue(AppRules.find(rows, "zzz").isEmpty())
        assertTrue(AppRules.isProtected("com.vani.app.play", "com.vani.app") && AppRules.isProtected("com.sec.android.app.launcher", "com.vani.app"))
    }
}

class CallStatsTest {
    private val day = 86_400_000L
    private val now = 50 * day
    private val rows = listOf(CallRow("+91 98765 43210", 1, now - 1 * day, 120), CallRow("098765 43210", 3, now - 2 * day, 0), CallRow("9876543210", 2, now - 3 * day, 600),
        CallRow("+91 90000 11111", 1, now - 1 * day, 3000), CallRow("", 3, now - day, 0), CallRow("-1", 3, now - day, 0), CallRow("+91 98765 43210", 1, now - 20 * day, 999))

    @Test fun mostFrequentCallersThisWeekMergeFormatsOfOneNumber() {
        val t = CallStats.top(rows, now - 7 * day)
        assertEquals(3, t[0].count); assertEquals("9876543210", t[0].key); assertEquals(720L, t[0].seconds); assertEquals(1, t[0].missed)
    }

    @Test fun rankedByTalkTimeAndFilteredByKind() {
        assertEquals("9000011111", CallStats.top(rows, now - 7 * day, by = "duration")[0].key)
        val missed = CallStats.top(rows, now - 7 * day, kind = "missed")
        assertEquals(mapOf("unknown" to 2, "9876543210" to 1), missed.associate { it.key to it.count })
        assertEquals(setOf("9876543210", "9000011111"), CallStats.top(rows, now - 7 * day, kind = "incoming", n = 10).map { it.key }.toSet())
    }

    @Test fun spokenSummaryNamesPeople() {
        val s = CallStats.describe(CallStats.top(rows, now - 7 * day, n = 2), { if (it.endsWith("3210")) "Rahul" else it }, 7, "all")
        assertTrue(s, s.startsWith("VERIFIED") && s.contains("1. Rahul: 3 calls, 12 min 0 s talking, 1 missed"))
        assertTrue(CallStats.describe(emptyList(), { it }, 7, "missed").contains("no missed calls"))
    }

    @Test fun blocklistMatchesAnyFormatOfTheNumber() {
        val b = Blocklist(File(tmp(), "block.tsv"))
        assertTrue(b.add("+91 98765 43210", "Spam")); assertFalse(b.add("098765-43210")); assertFalse(b.add("123"))
        assertTrue(b.has("9876543210") && b.has("+919876543210") && !b.has("9876543211") && !b.has(null) && !b.has(""))
        assertTrue(b.remove("9876543210")); assertFalse(b.has("9876543210")); assertFalse(b.remove("9876543210"))
    }

    @Test fun oldTextCutoff() = assertEquals(now - 30 * day, CallStats.cutoff(30, now))
}

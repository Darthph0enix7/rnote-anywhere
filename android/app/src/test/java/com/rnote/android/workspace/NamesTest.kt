package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }

    @Test
    fun acceptsOrdinaryNames() {
        for (name in listOf("note", "note.rnote", "My notes", "Über—Notizen", "a - 1.rnote", ".hidden", "a.b.c")) {
            assertEquals(name, Names.checkName(name))
        }
    }

    @Test
    fun refusesEmptyNamesAndSurroundingSpaces() {
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("   ") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName(" name") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("name ") })
    }

    @Test
    fun refusesControlCharactersAndSeparators() {
        val bad = listOf("a\u0000b", "a\nb", "a\tb", "a\u007fb", "a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b")
        for (name in bad) assertEquals(name, ErrorCode.INVALID_NAME, codeOf { Names.checkName(name) })
    }

    @Test
    fun refusesDotNamesAndATrailingDot() {
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName(".") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("..") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("note.") })
    }

    @Test
    fun refusesWindowsReservedNamesWithAnyExtension() {
        for (name in listOf("CON", "con", "Con.rnote", "nul.txt", "com1", "COM9.rnote", "lpt1")) {
            assertEquals(name, ErrorCode.RESERVED_NAME, codeOf { Names.checkName(name) })
        }
    }

    @Test
    fun refusesAppReservedNames() {
        assertEquals(ErrorCode.RESERVED_NAME, codeOf { Names.checkName(".trash") })
        assertEquals(ErrorCode.RESERVED_NAME, codeOf { Names.checkName(".rnote-tmp-abc") })
        assertEquals(ErrorCode.RESERVED_NAME, codeOf { Names.checkName(".rnote-trash-x") })
    }

    @Test
    fun refusesNamesThatAreTooLong() {
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName("a".repeat(161)) })
        val longMultiByte = "é".repeat(130)
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Names.checkName(longMultiByte) })
    }

    @Test
    fun sameNameIgnoresCase() {
        assertTrue(Names.sameName("Note.rnote", "note.rnote"))
        assertFalse(Names.sameName("note", "note2"))
    }

    @Test
    fun naturalOrderSortsDigitRunsByValue() {
        assertEquals(listOf("note 1", "note 2", "note 10"), listOf("note 10", "note 2", "note 1").sortedWith(::naturalCompare))
        assertEquals(listOf("a", "a2", "a2b", "a10b"), listOf("a10b", "a2b", "a2", "a").sortedWith(::naturalCompare))
    }

    @Test
    fun naturalOrderIgnoresCaseThenBreaksTiesByCodePoint() {
        assertTrue(Names.naturalCompare("Apple", "banana") < 0)
        assertTrue(Names.naturalCompare("apple", "Apple") > 0)
        assertTrue(Names.naturalCompare("2b", "ab") < 0)
    }

    @Test
    fun naturalOrderIsATotalOrder() {
        val names = listOf("b", "A", "a", "10", "9", "a10", "a9", "", "Z", "z")
        val sorted = names.sortedWith(::naturalCompare)
        for (i in 1 until sorted.size) assertTrue(Names.naturalCompare(sorted[i - 1], sorted[i]) <= 0)
        assertEquals(2, sorted.count { it == "a" || it == "A" })
        assertNotEquals(true, Names.naturalCompare("a", "a") != 0)
    }

    @Test
    fun sortsFoldersThenNotesThenOtherFiles() {
        val entries = listOf(
            EntryInfo(EntryKind.OTHER, "a.pdf", 0, 1),
            EntryInfo(EntryKind.NOTE, "b.rnote", 0, 1),
            EntryInfo(EntryKind.FOLDER, "z", 0, 0),
            EntryInfo(EntryKind.NOTE, "a10.rnote", 0, 1),
            EntryInfo(EntryKind.NOTE, "a2.rnote", 0, 1),
            EntryInfo(EntryKind.FOLDER, "a", 0, 0),
        )
        assertEquals(listOf("a", "z", "a2.rnote", "a10.rnote", "b.rnote", "a.pdf"), Names.sortEntries(entries).map { it.name })
    }

    @Test
    fun extensions() {
        assertEquals("note" to ".rnote", Names.splitExtension("note.rnote"))
        assertEquals("notes" to ".txt", Names.splitExtension("notes.txt"))
        assertEquals(".hidden" to "", Names.splitExtension(".hidden"))
        assertEquals("note.rnote", Names.withNoteExtension("note"))
        assertEquals("note.rnote", Names.withNoteExtension("note.rnote"))
        assertEquals("note.RNOTE", Names.withNoteExtension("note.RNOTE"))
        assertTrue(Names.isImportable("scan.PDF"))
        assertTrue(Names.isImportable("a.jpeg"))
        assertFalse(Names.isImportable("note.rnote"))
        assertFalse(Names.isImportable("noext"))
    }

    @Test
    fun makesUniqueNoteNames() {
        val taken = setOf("note.rnote", "note - 1.rnote")
        assertEquals("note - 2.rnote", Names.uniqueNoteName({ taken.contains(it.lowercase()) }))
        assertEquals("ideas.rnote", Names.uniqueNoteName({ false }, "ideas"))
        assertEquals("ideas - 1.rnote", Names.uniqueNoteName({ it == "ideas.rnote" }, "ideas"))
    }

    @Test
    fun replacesDuplicateSuffixOnADuplicate() {
        val none = { _: String -> false }
        assertEquals("note - 1.rnote", Names.duplicateName("note.rnote", none))
        assertEquals("note - 2.rnote", Names.duplicateName("note - 1.rnote", none))
        assertEquals("note - 3.rnote", Names.duplicateName("note - 1.rnote") { it == "note - 2.rnote" })
        assertEquals("folder - 1", Names.duplicateName("folder", none))
    }

    @Test
    fun keepsTheTrashNameWhenFree() {
        assertEquals("note.rnote", Names.trashName("note.rnote") { false })
        assertEquals("note - 1.rnote", Names.trashName("note.rnote") { it == "note.rnote" })
    }

    @Test
    fun renamedToKeepsExtensions() {
        assertEquals("Physics.rnote", Names.renamedTo(EntryInfo(EntryKind.NOTE, "Lab.rnote", 0, 1), "Physics"))
        assertEquals("Physics.rnote", Names.renamedTo(EntryInfo(EntryKind.NOTE, "Lab.rnote", 0, 1), "Physics.rnote"))
        assertEquals("Script v1.2.pdf", Names.renamedTo(EntryInfo(EntryKind.OTHER, "Script.pdf", 0, 1), "Script v1.2"))
        assertEquals("b.jpg", Names.renamedTo(EntryInfo(EntryKind.OTHER, "a.jpeg", 0, 1), "b.jpg"))
        assertEquals("New", Names.renamedTo(EntryInfo(EntryKind.FOLDER, "Old.1", 0, 0), "New"))
    }

    @Test
    fun iconNamesMatchTheDesktopKeys() {
        assertEquals(51, WorkspaceIcons.ALL.size)
        assertEquals("book", WorkspaceIcons.toNotebookIcon("book"))
        assertEquals("book", WorkspaceIcons.toNotebookIcon("workspacelistentryicon-book"))
        assertEquals("book", WorkspaceIcons.toNotebookIcon("book-symbolic"))
        assertEquals("bank", WorkspaceIcons.toNotebookIcon("work"))
        assertEquals("musicnote", WorkspaceIcons.toNotebookIcon("music"))
        assertEquals("folder", WorkspaceIcons.toNotebookIcon("nothing"))
        assertEquals("folder", WorkspaceIcons.cleanColor("red").let { WorkspaceIcons.toNotebookIcon(null) })
        assertEquals("#3584e4", WorkspaceIcons.cleanColor("red"))
        assertEquals("#aabbcc", WorkspaceIcons.cleanColor(" #ABC "))
        assertEquals("#00ff00", WorkspaceIcons.cleanColor("#00FF00"))
    }
}

internal fun naturalCompare(a: String, b: String): Int = Names.naturalCompare(a, b)

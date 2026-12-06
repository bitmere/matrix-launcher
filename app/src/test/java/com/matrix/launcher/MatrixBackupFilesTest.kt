package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files

class MatrixBackupFilesTest {
    @get:Rule val temporary = TemporaryFolder()
    private val values = mapOf<String, Any>("list_columns" to 5, "ai_discovery_enabled" to true)
    private fun json() = MatrixBackup.encode(values, null)
    private fun store(external: File? = null) = MatrixBackupFiles(external, temporary.root)

    @Test fun localBackupRoundTripAppliesPreferencesAfterRestart() {
        val file = store().save(json())
        val data = store().read(file)
        val restored = mutableMapOf<String, Any>()
        assertEquals(2, MatrixBackup.apply(temporary.root, mapBackedPrefs(restored), data))
        assertEquals(values, restored)
        assertEquals(listOf(file), store().list().files)
    }

    @Test fun nullExternalParentUsesAbsoluteInternalBackupsDirectory() {
        val file = store().save(json())
        assertTrue(file.isAbsolute)
        assertEquals(File(temporary.root, "backups"), file.parentFile)
    }

    @Test fun externalStorageIsPreferredAndBothRootsRemainRestorable() {
        val external = temporary.newFolder("external")
        val internalFile = store().save(json())
        val externalFile = store(external).save(json())
        assertEquals(File(external, "backups"), externalFile.parentFile)
        assertEquals(setOf(internalFile, externalFile), store(external).list().files.toSet())
        assertEquals(values, store(external).read(internalFile).prefs)
    }

    @Test fun unavailableExternalDirectoryFallsBackToInternal() {
        val external = temporary.newFile("unmounted")
        val file = store(external).save(json())
        assertEquals(File(temporary.root, "backups"), file.parentFile)
    }

    @Test fun repeatedSaveNeverOverwritesExistingBackup() {
        val first = store().save(json())
        val second = store().save(json())
        assertNotEquals(first, second)
        assertEquals(json(), first.readText())
        assertEquals(2, store().list().files.size)
    }

    @Test fun malformedJsonIsRejectedOnSaveAndRestore() {
        assertTrue(runCatching { store().save("{broken") }.isFailure)
        val valid = store().save(json())
        valid.writeText("{broken")
        assertTrue(runCatching { store().read(valid) }.isFailure)
    }

    @Test fun oversizedJsonIsRejectedOnSaveAndBoundedRead() {
        val oversized = " ".repeat(MatrixBackup.MAX_BYTES + 1)
        assertTrue(runCatching { store().save(oversized) }.isFailure)
        val file = store().save(json())
        file.writeText(oversized)
        assertTrue(runCatching { store().read(file) }.exceptionOrNull() is IOException)
    }

    @Test fun fullStorageCleansTemporaryFileAndPreservesExistingBackup() {
        val existing = store().save(json())
        val failure = IOException("No space left on device")
        assertSame(failure, runCatching {
            store().save(json()) { file, _ -> file.writeText("partial"); throw failure }
        }.exceptionOrNull())
        assertEquals(listOf(existing), store().list().files)
        assertEquals(listOf(existing.name), existing.parentFile!!.list()!!.toList())
        assertEquals(json(), existing.readText())
    }

    @Test fun listIsBoundedDeterministicAndIgnoresDirectoriesAndTemporaryFiles() {
        val root = temporary.newFolder("backups")
        repeat(40) { index ->
            File(root, "backup-%02d.json".format(index)).apply {
                writeText(json())
                assertTrue(setLastModified(1_700_000_000_000L + index * 2_000L))
            }
        }
        File(root, "ignored.tmp").writeText("partial")
        File(root, "folder.json").mkdir()
        val files = store().list().files
        assertEquals(MatrixBackupFiles.MAX_FILES, files.size)
        assertEquals("backup-39.json", files.first().name)
        assertEquals(files, store().list().files)
        assertTrue(files.all { it.isFile && it.extension == "json" })
    }

    @Test fun restoreRejectsFilesOutsideBackupRoots() {
        val file = temporary.newFile("outside.json").apply { writeText(json()) }
        assertTrue(runCatching { store().read(file) }.isFailure)
    }

    @Test fun pagesReachOlderFilesAcrossBothRootsWithTimestampTies() {
        val external = temporary.newFolder("external")
        val roots = listOf(temporary.newFolder("backups"), File(external, "backups").apply { mkdir() })
        val count = 2 * MatrixBackupFiles.MAX_FILES
        val expected = List(count) { index ->
            File(roots[index % roots.size], "backup-%02d.json".format(index)).apply {
                writeText(json())
                assertTrue(setLastModified(1_700_000_000_000L + (index % 3) * 2_000L))
            }
        }.sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.absolutePath })

        val backups = store(external)
        val first = backups.list()
        val second = backups.list(requireNotNull(first.next))

        assertEquals(expected, first.files + second.files)
        assertEquals(MatrixBackupFiles.MAX_FILES, first.files.size)
        assertNull(second.next)
        assertEquals(first, backups.list())
    }

    @Test fun failedRenameLeavesNoPartialJson() {
        val saved = store().save(json())
        assertTrue(runCatching {
            store().save(json()) { staged, _ -> staged.delete() }
        }.exceptionOrNull() is IOException)
        assertEquals(listOf(saved), store().list().files)
        assertEquals(1, saved.parentFile!!.list()!!.size)
    }

    @Test fun newestSaveIsListedAcrossBothRootsEvenWhenOlderNamesSortHigher() {
        val external = temporary.newFolder("external")
        val backups = store(external)
        val older = store().save(json())
        val directory = File(external, "backups").apply { mkdir() }
        repeat(MatrixBackupFiles.MAX_FILES) { index ->
            File(directory, "zzz-$index.json").apply {
                writeText(json())
                assertTrue(setLastModified(older.lastModified() - 60_000))
            }
        }
        val fresh = backups.save(json())
        val foundAfterRestart = store(external).list().files
        assertEquals(MatrixBackupFiles.MAX_FILES, foundAfterRestart.size)
        assertTrue(fresh in foundAfterRestart.take(2))
        assertTrue(older in foundAfterRestart.take(2))
    }

    @Test fun brokenExternalRootDoesNotHideAnInternalBackup() {
        val external = temporary.newFolder("external")
        File(external, "backups").writeText("not a directory")
        val backups = store(external)
        val saved = backups.save(json())
        assertEquals(MatrixBackupFiles.Listing(listOf(saved), storageUnavailable = true), backups.list())
        assertEquals(values, backups.read(saved).prefs)
    }

    @Test fun linksCannotRedirectAFileOrBackupRoot() {
        val external = temporary.newFolder("external")
        val outside = temporary.newFolder("outside")
        val foreign = File(outside, "outside.json").apply { writeText(json()) }
        val linkedRoot = File(external, "backups").toPath()
        try {
            Files.createSymbolicLink(linkedRoot, outside.toPath())
        } catch (unsupported: IOException) {
            assumeNoException(unsupported)
        } catch (unsupported: UnsupportedOperationException) {
            assumeNoException(unsupported)
        }
        val backups = store(external)
        val saved = backups.save(json())
        assertEquals(File(temporary.root, "backups"), saved.parentFile)
        val linkedFile = File(saved.parentFile, "linked.json")
        Files.createSymbolicLink(linkedFile.toPath(), foreign.toPath())
        assertEquals(listOf(saved), backups.list().files)
        assertTrue(runCatching { backups.read(linkedFile) }.isFailure)
        assertTrue(runCatching { backups.read(File(linkedRoot.toFile(), foreign.name)) }.isFailure)
    }

    @Test fun pickerFreeCopyUsesNewestBackupAndFiltersSecretsBeforeSharing() {
        val old = store().save(MatrixBackup.encode(mapOf("list_columns" to 3), null))
        assertTrue(old.setLastModified(1_700_000_000_000L))
        val saved = store().save(json())
        val handEdited = JSONObject(saved.readText()).also {
            it.getJSONObject("prefs").put("tmdb_api_key", "fixture-key")
        }
        saved.writeText(handEdited.toString())
        val downloads = temporary.newFolder("downloads")
        val path = store().copyLatestTo { name, bytes ->
            File(downloads, name).apply { writeBytes(bytes) }.absolutePath
        }
        assertTrue(saved.parentFile!!.deleteRecursively())
        assertTrue(store().list().files.isEmpty())
        val copy = File(requireNotNull(path)).readText()
        assertFalse(copy.contains("fixture-key"))
        assertEquals(values, MatrixBackup.decode(copy).getOrThrow().prefs)
    }

    @Test fun pickerFreeCopyDoesNotPublishAnEmptyOrOversizedBackup() {
        assertNull(store().copyLatestTo { _, _ -> error("No file to copy") })
        val saved = store().save(json())
        saved.writeText(" ".repeat(MatrixBackup.MAX_BYTES + 1))
        assertTrue(runCatching { store().copyLatestTo { _, _ -> error("Oversized file was published") } }
            .exceptionOrNull() is IOException)
    }

    @Test fun pendingCopyPublishesOnlyAfterWriteAndRemovesFailedEntries() {
        for (stage in listOf(null, "write", "publish")) {
            val failure = IOException(stage)
            val events = mutableListOf<String>()
            val result = runCatching {
                publishPendingBackup(7, write = {
                    assertEquals(7, it)
                    events += "write"
                    if (stage == "write") throw failure
                }, publish = {
                    events += "publish"
                    if (stage == "publish") throw failure
                }, remove = { events += "remove" })
            }
            assertEquals(when (stage) {
                "write" -> listOf("write", "remove")
                "publish" -> listOf("write", "publish", "remove")
                else -> listOf("write", "publish")
            }, events)
            assertSame(if (stage == null) null else failure, result.exceptionOrNull())
        }
    }
}

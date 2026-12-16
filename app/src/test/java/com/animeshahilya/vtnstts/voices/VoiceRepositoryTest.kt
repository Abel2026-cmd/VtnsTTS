package com.animeshahilya.vtnstts.voices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceRepositoryTest {

    @Test
    fun findsSingleAndNestedInstallPrefixes() {
        val paths = listOf(
            "Paul-M16/NeoSpeech/readme.txt",
            "Paul-M16/DATA-COMMON/p04.cls",
            "Paul-M16/Data-Paul/m16/dblist.idx",
            "Paul-M16/Data-Paul/m16/dat/merged.dat",
        )
        val prefixes = VoiceRepository.findInstallPrefixesFromPaths(paths)
        assertEquals(listOf("Paul-M16"), prefixes)

        assertEquals(
            "data-common/p04.cls",
            VoiceRepository.matchUnderInstall("Paul-M16/DATA-COMMON/p04.cls", prefixes),
        )
        assertEquals(
            "data-paul/M16/dblist.idx",
            VoiceRepository.matchUnderInstall("Paul-M16/Data-Paul/m16/dblist.idx", prefixes),
        )
        assertNull(VoiceRepository.matchUnderInstall("Paul-M16/NeoSpeech/readme.txt", prefixes))
    }

    @Test
    fun isolatesMultipleInstallsFromOneArchive() {
        val paths = listOf(
            "bundle/paul-04/data-common/p04.cls",
            "bundle/paul-04/data-paul/M16/dblist.idx",
            "bundle/kate-14/data-common/dict-eng/atmt.tree3",
            "bundle/kate-14/data-kate/M16/dblist.idx",
        )
        val prefixes = VoiceRepository.findInstallPrefixesFromPaths(paths)
        assertEquals(listOf("bundle/kate-14", "bundle/paul-04"), prefixes)

        assertEquals(
            "kate-14/data-kate/M16/dblist.idx",
            VoiceRepository.matchUnderInstall("bundle/kate-14/data-kate/m16/dblist.idx", prefixes),
        )
        assertEquals(
            "paul-04/data-common/p04.cls",
            VoiceRepository.matchUnderInstall("bundle/paul-04/data-common/p04.cls", prefixes),
        )
    }

    @Test(expected = SecurityException::class)
    fun rejectsZipPathTraversal() {
        VoiceRepository.normalizeZipPath("../../etc/passwd")
    }
}

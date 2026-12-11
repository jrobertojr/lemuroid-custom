package com.swordfish.lemuroid.app.shared.hub

import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MultiplayerRomSyncTest {
    private fun crcHex(bytes: ByteArray): String {
        val crc = CRC32().apply { update(bytes) }
        return String.format(Locale.US, "%08X", crc.value and 0xFFFFFFFFL)
    }

    private fun testGame(
        id: Int,
        fileName: String,
        fileUri: String,
        title: String,
        systemId: String = "snes",
    ): Game =
        Game(
            id = id,
            fileName = fileName,
            fileUri = fileUri,
            title = title,
            systemId = systemId,
            developer = null,
            coverFrontUrl = null,
            lastIndexedAt = 0L,
        )

    private fun testRoom(
        gameName: String,
        romVersionName: String = gameName,
        gameCrc: String = "",
        coreName: String = "Snes9x",
        consoleId: String = "snes",
    ): MultiplayerRoom =
        MultiplayerRoom(
            id = "room_1",
            hostName = "Host",
            gameName = gameName,
            romVersionName = romVersionName,
            gameCrc = gameCrc,
            coreName = coreName,
            consoleId = consoleId,
            country = "BR",
            ip = "127.0.0.1",
            port = 55435,
            hasPassword = false,
        )

    @Test
    fun computeRomCrc32HexFromFileExtractsInnerRomCrcForConsoleZipAndUsesRawCrcForArcadeOrUncompressed() {
        val romBytes = ByteArray(2048) { idx -> ((idx * 13 + 5) and 0xFF).toByte() }
        val readmeBytes = "Readme text that must be ignored".toByteArray(Charsets.UTF_8)
        val expectedInnerRomCrc = crcHex(romBytes)

        val zipFile = File.createTempFile("rom_crc_test_", ".zip")
        val rawFile = File.createTempFile("rom_crc_raw_", ".sfc")
        try {
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("readme.txt"))
                zos.write(readmeBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("Super Mario World (USA).sfc"))
                zos.write(romBytes)
                zos.closeEntry()
            }
            val expectedZipFileCrc = crcHex(zipFile.readBytes())
            assertNotEquals(expectedInnerRomCrc, expectedZipFileCrc)

            // Console ZIP (isArcade = false) -> inner ROM CRC32
            val consoleZipCrc = LanDiscoveryHelper.computeRomCrc32HexFromFile(zipFile, isArcade = false)
            assertEquals(expectedInnerRomCrc, consoleZipCrc)

            // Arcade ZIP (isArcade = true) -> raw ZIP file CRC32
            val arcadeZipCrc = LanDiscoveryHelper.computeRomCrc32HexFromFile(zipFile, isArcade = true)
            assertEquals(expectedZipFileCrc, arcadeZipCrc)

            // Uncompressed ROM file -> raw file CRC32
            rawFile.writeBytes(romBytes)
            val uncompressedCrc = LanDiscoveryHelper.computeRomCrc32HexFromFile(rawFile, isArcade = false)
            assertEquals(expectedInnerRomCrc, uncompressedCrc)
        } finally {
            zipFile.delete()
            rawFile.delete()
        }
    }

    @Test
    fun findMatchingLocalGameWithConfidencePrioritizesExactCrcOverNameRegionAndNormalizesRegionTags() {
        val gameNameMatch =
            testGame(
                id = 1,
                fileName = "Super Mario World (U).sfc",
                fileUri = "file:///roms/smw_u.sfc",
                title = "Super Mario World (U)",
                systemId = "snes",
            )
        val gameExactCrc =
            testGame(
                id = 2,
                fileName = "SMW_Alt_Dump.sfc",
                fileUri = "file:///roms/smw_alt.sfc",
                title = "SMW Alt Dump",
                systemId = "snes",
            )
        val room =
            testRoom(
                gameName = "Super Mario World (USA)",
                romVersionName = "Super Mario World (USA).sfc",
                gameCrc = "A1B2C3D4",
                consoleId = "snes",
            )

        // 1. EXACT_CRC beats NAME_REGION even when gameNameMatch appears first in the list
        val exactMatch =
            MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(
                localGames = listOf(gameNameMatch, gameExactCrc),
                room = room,
                crcByUri =
                    mapOf(
                        gameNameMatch.fileUri to "11111111",
                        gameExactCrc.fileUri to "a1b2c3d4",
                    ),
            )
        assertNotNull(exactMatch)
        assertEquals(LocalMatchConfidence.EXACT_CRC, exactMatch!!.confidence)
        assertEquals(gameExactCrc.id, exactMatch.game.id)

        // 2. Without matching CRC, NAME_REGION matches "(USA)" against "(U)"
        val regionMatch =
            MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(
                localGames = listOf(gameNameMatch),
                room = room,
                crcByUri = emptyMap(),
            )
        assertNotNull(regionMatch)
        assertEquals(LocalMatchConfidence.NAME_REGION, regionMatch!!.confidence)
        assertEquals(gameNameMatch.id, regionMatch.game.id)
    }

    @Test
    fun findCatalogMatchInJsonStreamSupportsConsoleAndMameCatalogsWithRomsetWarning() {
        // 1. Console columnar JSON: fields ["file","title"]
        val consoleJson =
            """
            {
              "baseUrl": "https://example.invalid/snes/",
              "fields": ["file", "title", "region"],
              "games": [
                ["Chrono Trigger (Japan).zip", "Chrono Trigger (Japan)", "JP"],
                ["Super Mario World (USA).zip", "Super Mario World (USA)", "USA"]
              ]
            }
            """.trimIndent()
        val snesRoom =
            testRoom(
                gameName = "Super Mario World (U)",
                romVersionName = "Super Mario World (U)",
                coreName = "Snes9x",
                consoleId = "snes",
            )
        val consoleMatch =
            MultiplayerRomSyncManager.findCatalogMatchInJsonStream(
                reader = StringReader(consoleJson),
                candConsole = "snes",
                room = snesRoom,
            )
        assertNotNull(consoleMatch)
        assertEquals("Super Mario World (USA).zip", consoleMatch!!.filename)
        assertEquals("https://example.invalid/snes/Super%20Mario%20World%20%28USA%29.zip", consoleMatch.downloadUrl)
        assertNull(consoleMatch.romsetWarning)

        // 2. MAME columnar JSON: fields ["rom","title","cloneof"] + romsetWarning for fbneo & mame2003plus
        val mameJson =
            """
            {
              "baseUrl": "https://example.invalid/mame/",
              "fields": ["rom", "title", "cloneof"],
              "games": [
                ["sf2ceua", "Street Fighter II': Champion Edition (USA)", "sf2ce"],
                ["sf2ce", "Street Fighter II': Champion Edition (World)", ""]
              ]
            }
            """.trimIndent()
        val fbneoRoom =
            testRoom(
                gameName = "sf2ce",
                romVersionName = "sf2ce",
                coreName = "FinalBurn Neo",
                consoleId = "fbneo",
            )
        val fbneoMatch =
            MultiplayerRomSyncManager.findCatalogMatchInJsonStream(
                reader = StringReader(mameJson),
                candConsole = "mame",
                room = fbneoRoom,
            )
        assertNotNull(fbneoMatch)
        assertEquals("sf2ce.zip", fbneoMatch!!.filename)
        assertEquals("https://example.invalid/mame/sf2ce.zip", fbneoMatch.downloadUrl)
        assertNotNull("Expected romset warning for FBNeo against MAME 0.260 catalog", fbneoMatch.romsetWarning)

        val mame2003Room =
            testRoom(
                gameName = "sf2ce",
                romVersionName = "sf2ce",
                coreName = "MAME 2003-Plus",
                consoleId = "mame2003plus",
            )
        val mame2003Match =
            MultiplayerRomSyncManager.findCatalogMatchInJsonStream(
                reader = StringReader(mameJson),
                candConsole = "mame",
                room = mame2003Room,
            )
        assertNotNull(mame2003Match)
        assertNotNull("Expected romset warning for MAME 2003-Plus against MAME 0.260 catalog", mame2003Match!!.romsetWarning)
    }

    @Test
    fun coreResolverMapsAllSupportedSystemsAndReportsSavestateSyncSupport() {
        val snes = GameSystem.findById(SystemID.SNES.dbname)
        val nes = GameSystem.findById(SystemID.NES.dbname)
        val md = GameSystem.findById(SystemID.GENESIS.dbname)
        val fbneo = GameSystem.findById(SystemID.FBNEO.dbname)
        val mame2003Plus = GameSystem.findById(SystemID.MAME2003PLUS.dbname)
        val psx = GameSystem.findById(SystemID.PSX.dbname)
        val n64 = GameSystem.findById(SystemID.N64.dbname)
        val psp = GameSystem.findById(SystemID.PSP.dbname)
        val nds = GameSystem.findById(SystemID.NDS.dbname)
        val dos = GameSystem.findById(SystemID.DOS.dbname)
        val n3ds = GameSystem.findById(SystemID.NINTENDO_3DS.dbname)

        assertEquals(CoreID.SNES9X, MultiplayerCoreResolver.resolveCoreForRoom(snes, "Snes9x")?.coreID)
        assertEquals(CoreID.FCEUMM, MultiplayerCoreResolver.resolveCoreForRoom(nes, "FCEUmm")?.coreID)
        assertEquals(CoreID.GENESIS_PLUS_GX, MultiplayerCoreResolver.resolveCoreForRoom(md, "Genesis Plus GX")?.coreID)
        assertEquals(CoreID.FBNEO, MultiplayerCoreResolver.resolveCoreForRoom(fbneo, "FinalBurn Neo")?.coreID)
        assertEquals(CoreID.FBALPHA_2012, MultiplayerCoreResolver.resolveCoreForRoom(fbneo, "FB Alpha 2012")?.coreID)
        assertEquals(CoreID.MAME2003PLUS, MultiplayerCoreResolver.resolveCoreForRoom(mame2003Plus, "MAME 2003-Plus")?.coreID)
        assertEquals(CoreID.PCSX_REARMED, MultiplayerCoreResolver.resolveCoreForRoom(psx, "PCSX-ReARMed")?.coreID)
        assertEquals(CoreID.DUCKSTATION, MultiplayerCoreResolver.resolveCoreForRoom(psx, "DuckStation")?.coreID)
        assertEquals(CoreID.SWANSTATION, MultiplayerCoreResolver.resolveCoreForRoom(psx, "SwanStation")?.coreID)
        assertNull(MultiplayerCoreResolver.resolveCoreForRoom(psx, "PS1 ARM32 Experimental"))
        assertFalse(MultiplayerCoreResolver.supportsNetplaySavestateSync(psx.systemCoreConfigs.single { it.coreID == CoreID.PS1_ARM32_EXPERIMENTAL }))
        assertNull(MultiplayerCoreResolver.resolveCoreForRoom(n64, "n64_arm32_experimental"))
        assertNull(MultiplayerCoreResolver.resolveCoreForRoom(n64, "N64 ARM32 — Experimental"))
        assertNull(MultiplayerCoreResolver.resolveCoreForRoom(n64, "libn64_arm32_experimental_libretro_android.so"))
        assertFalse(MultiplayerCoreResolver.supportsNetplaySavestateSync(n64.systemCoreConfigs.single { it.coreID == CoreID.N64_ARM32_EXPERIMENTAL }))
        assertEquals(CoreID.BEETLE_PSX, MultiplayerCoreResolver.resolveCoreForRoom(psx, "Beetle PSX")?.coreID)
        assertEquals(CoreID.BEETLE_PSX_HW, MultiplayerCoreResolver.resolveCoreForRoom(psx, "Beetle PSX HW")?.coreID)
        assertEquals(CoreID.BEETLE_PSX_HW, MultiplayerCoreResolver.resolveCoreForRoom(psx, "libmednafen_psx_hw_libretro_android.so")?.coreID)
        assertEquals(CoreID.MUPEN64_PLUS_LEGACY, MultiplayerCoreResolver.resolveCoreForRoom(n64, "Mupen64Plus GLES3")?.coreID)
        assertEquals(CoreID.MUPEN64_PLUS_NEXT, MultiplayerCoreResolver.resolveCoreForRoom(n64, "Mupen64Plus-Next")?.coreID)
        assertEquals(CoreID.PPSSPP, MultiplayerCoreResolver.resolveCoreForRoom(psp, "PPSSPP Ad-Hoc")?.coreID)
        assertEquals(CoreID.DESMUME, MultiplayerCoreResolver.resolveCoreForRoom(nds, "DeSmuME")?.coreID)

        // Savestate sync support checks
        val snesConfig = MultiplayerCoreResolver.resolveCoreForRoom(snes, "Snes9x")!!
        assertTrue(MultiplayerCoreResolver.supportsNetplaySavestateSync(snesConfig))

        val mame2003Config = MultiplayerCoreResolver.resolveCoreForRoom(mame2003Plus, "MAME 2003-Plus")!!
        assertFalse(MultiplayerCoreResolver.supportsNetplaySavestateSync(mame2003Config))

        val dosConfig = MultiplayerCoreResolver.resolveCoreForRoom(dos, "DOSBox-pure")!!
        assertFalse(MultiplayerCoreResolver.supportsNetplaySavestateSync(dosConfig))

        val n3dsConfig = MultiplayerCoreResolver.resolveCoreForRoom(n3ds, "Citra")!!
        assertFalse(MultiplayerCoreResolver.supportsNetplaySavestateSync(n3dsConfig))
    }

    @Test
    fun measureTcpPingAndRoomPingsDeduplicatesTargetsPreservesPreMeasuredAndReturnsNullWhenClosed() =
        runBlocking {
            val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            val acceptedCount = AtomicInteger(0)
            val stopped = AtomicBoolean(false)
            val acceptThread =
                Thread {
                    while (!stopped.get()) {
                        val sock =
                            try {
                                server.accept()
                            } catch (_: Exception) {
                                break
                            }
                        acceptedCount.incrementAndGet()
                        runCatching { sock.close() }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }

            try {
                val directPing =
                    MultiplayerRomSyncManager.measureTcpPingMs(
                        host = "127.0.0.1",
                        port = server.localPort,
                        timeoutMs = 1_000,
                    )
                assertNotNull("Expected non-null localhost TCP ping", directPing)
                assertTrue("Expected low localhost ping, got $directPing ms", directPing!! in 1..500)

                val unreachablePing =
                    MultiplayerRomSyncManager.measureTcpPingMs(
                        host = "127.0.0.1",
                        port = closedPort,
                        timeoutMs = 500,
                    )
                assertNull("Closed localhost port must return null ping", unreachablePing)

                val beforeRoomPings = acceptedCount.get()
                val roomA =
                    testRoom(gameName = "Game A").copy(
                        id = "room_a",
                        ip = "127.0.0.1",
                        port = server.localPort,
                        pingMs = null,
                    )
                val roomB =
                    testRoom(gameName = "Game B").copy(
                        id = "room_b",
                        ip = "127.0.0.1",
                        port = server.localPort,
                        pingMs = null,
                    )
                val roomPreMeasured =
                    testRoom(gameName = "Game C").copy(
                        id = "room_pre",
                        ip = "127.0.0.1",
                        port = closedPort,
                        pingMs = 42,
                    )
                val roomUnreachable =
                    testRoom(gameName = "Game D").copy(
                        id = "room_closed",
                        ip = "127.0.0.1",
                        port = closedPort,
                        pingMs = null,
                    )

                val pings =
                    MultiplayerRomSyncManager.measureRoomPings(
                        rooms = listOf(roomA, roomB, roomPreMeasured, roomUnreachable),
                        timeoutMs = 500,
                    )
                assertEquals(4, pings.size)
                assertNotNull(pings["room_a"])
                assertEquals("Shared target rooms must receive the deduplicated ping", pings["room_a"], pings["room_b"])
                assertEquals(
                    "Shared target should only be probed once",
                    1,
                    acceptedCount.get() - beforeRoomPings,
                )
                assertEquals("Pre-measured pingMs must be preserved", 42, pings["room_pre"])
                assertNull("Unreachable room must resolve to null", pings["room_closed"])
            } finally {
                stopped.set(true)
                runCatching { server.close() }
                acceptThread.join(1_000L)
            }
        }

    @Test
    fun serverPresetsHaveUniqueIdsAndRoundtripFromId() {
        val entries = MultiplayerServerPreset.entries
        assertTrue(entries.isNotEmpty())
        val uniqueIds = entries.map { it.id }.toSet()
        assertEquals("Every MultiplayerServerPreset must have a unique id", entries.size, uniqueIds.size)
        for (preset in entries) {
            assertTrue("Preset id must not be blank: $preset", preset.id.isNotBlank())
            assertEquals("fromId roundtrip failed for $preset", preset, MultiplayerServerPreset.fromId(preset.id))
        }
    }

    @Test
    fun matchingRoomIdsAndFindLocalMatchHandleRegionlessLocalGamesAndDownloadedAliases() {
        val dinoLocal =
            testGame(
                id = 101,
                fileName = "dino.zip",
                fileUri = "file:///roms/fbneo/dino.zip",
                title = "Cadillacs and Dinosaurs",
                systemId = "fbneo",
            )
        val smwLocal =
            testGame(
                id = 102,
                fileName = "Super Mario World.sfc",
                fileUri = "file:///roms/snes/Super Mario World.sfc",
                title = "Super Mario World",
                systemId = "snes",
            )
        val kofShortnameLocal =
            testGame(
                id = 103,
                fileName = "kof98.zip",
                fileUri = "file:///roms/fbneo/kof98.zip",
                title = "kof98",
                systemId = "fbneo",
            )

        val dinoRoom =
            testRoom(
                gameName = "Cadillacs and Dinosaurs (World 930201)",
                romVersionName = "Cadillacs and Dinosaurs (World 930201)",
                coreName = "FinalBurn Neo",
                consoleId = "fbneo",
            ).copy(id = "room_dino")
        val smwRoom =
            testRoom(
                gameName = "Super Mario World (USA)",
                romVersionName = "Super Mario World (USA)",
                coreName = "Snes9x",
                consoleId = "snes",
            ).copy(id = "room_smw")
        val kofRoom =
            testRoom(
                gameName = "King of Fighters '98 (World)",
                romVersionName = "King of Fighters '98 (World)",
                coreName = "FinalBurn Neo",
                consoleId = "fbneo",
            ).copy(id = "room_kof98")

        val localGames = listOf(dinoLocal, smwLocal, kofShortnameLocal)

        // 1. Region-tagged rooms match regionless local games in both matchingRoomIds and findMatchingLocalGameWithConfidence
        val initialMatchedIds = MultiplayerRomSyncManager.matchingRoomIds(localGames, listOf(dinoRoom, smwRoom, kofRoom))
        assertTrue("dinoRoom should match regionless local dino.zip", "room_dino" in initialMatchedIds)
        assertTrue("smwRoom should match regionless local Super Mario World.sfc", "room_smw" in initialMatchedIds)
        assertFalse("kofRoom should not match shortname kof98.zip before alias registration", "room_kof98" in initialMatchedIds)

        val dinoMatch = MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(localGames, dinoRoom)
        assertNotNull(dinoMatch)
        assertEquals(dinoLocal.id, dinoMatch!!.game.id)

        val smwMatch = MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(localGames, smwRoom)
        assertNotNull(smwMatch)
        assertEquals(smwLocal.id, smwMatch!!.game.id)

        // 2. Registering downloaded alias links room title <-> MAME shortname kof98.zip immediately
        MultiplayerRomSyncManager.recordDownloadedRomForRoom(
            room = kofRoom,
            filename = "kof98.zip",
            title = "King of Fighters '98",
            context = null,
        )
        val afterAliasMatchedIds = MultiplayerRomSyncManager.matchingRoomIds(localGames, listOf(kofRoom))
        assertTrue("kofRoom must match after recordDownloadedRomForRoom", "room_kof98" in afterAliasMatchedIds)

        val kofMatch = MultiplayerRomSyncManager.findMatchingLocalGameWithConfidence(localGames, kofRoom)
        assertNotNull("findMatchingLocalGameWithConfidence must match via alias", kofMatch)
        assertEquals(kofShortnameLocal.id, kofMatch!!.game.id)
    }

    @Test
    fun preDownloadCrcVerificationSelectsExactMatchingCandidateAndBlocksIncompatibleMismatch() =
        runBlocking {
            val catalogJson =
                """
                {
                  "baseUrl": "https://example.invalid/snes/",
                  "fields": ["file", "title", "region"],
                  "games": [
                    ["Super Mario World (U) (Beta).zip", "Super Mario World (U) (Beta)", "USA"],
                    ["Super Mario World (U) [!].zip", "Super Mario World (U) [!]", "USA"],
                    ["Super Mario World (U) (Rev 1).zip", "Super Mario World (U) (Rev 1)", "USA"],
                    ["Super Mario World (E) [!].zip", "Super Mario World (E) [!]", "EUR"]
                  ]
                }
                """.trimIndent()
            val room =
                testRoom(
                    gameName = "Super Mario World (USA)",
                    romVersionName = "Super Mario World (USA)",
                    gameCrc = "B19ED489",
                    coreName = "Snes9x",
                    consoleId = "snes",
                )
            val candidates =
                MultiplayerRomSyncManager.findCatalogCandidatesInJsonStream(
                    reader = StringReader(catalogJson),
                    candConsole = "snes",
                    room = room,
                    maxCandidates = 8,
                )
            assertTrue("Should collect multiple candidate revisions", candidates.size >= 3)
            assertEquals("Clean [!] dump should rank ahead of Beta", "Super Mario World (U) [!].zip", candidates.first().filename)

            // 1. When candidate #2 matches the room's exact CRC32, select it with EXACT_MATCH!
            val exact =
                MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(
                    room = room,
                    candidates = candidates,
                    crcProbe = { cand ->
                        when (cand.filename) {
                            "Super Mario World (U) [!].zip" -> "11111111"
                            "Super Mario World (U) (Rev 1).zip" -> "b19ed489"
                            else -> "22222222"
                        }
                    },
                )
            assertNotNull(exact)
            assertEquals(CatalogCrcVerification.EXACT_MATCH, exact!!.crcVerification)
            assertEquals("Super Mario World (U) (Rev 1).zip", exact.filename)
            assertEquals("B19ED489", exact.verifiedCrcHex)
            assertEquals("B19ED489", exact.expectedRoomCrcHex)

            // 2. When all probed candidates have different CRCs, report MISMATCH BEFORE downloading!
            val mismatch =
                MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(
                    room = room,
                    candidates = candidates,
                    crcProbe = { "F5356488" },
                )
            assertNotNull(mismatch)
            assertEquals(CatalogCrcVerification.MISMATCH, mismatch!!.crcVerification)
            assertEquals("F5356488", mismatch.verifiedCrcHex)
            assertEquals("B19ED489", mismatch.expectedRoomCrcHex)

            // 3. When probe cannot verify (server down/no Range), report UNVERIFIED cleanly
            val unverified =
                MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(
                    room = room,
                    candidates = candidates,
                    crcProbe = { null },
                )
            assertNotNull(unverified)
            assertEquals(CatalogCrcVerification.UNVERIFIED, unverified!!.crcVerification)
            assertEquals("B19ED489", unverified.expectedRoomCrcHex)
        }

    @Test
    fun probeRemoteRomCrc32HexReadsZipCentralDirectoryViaHttpRangeAndParsesArchiveMetadata() =
        runBlocking {
            val romBytes = ByteArray(4096) { idx -> ((idx * 29 + 11) and 0xFF).toByte() }
            val expectedInnerCrc = crcHex(romBytes)
            val zipOut = java.io.ByteArrayOutputStream()
            ZipOutputStream(zipOut).use { zos ->
                zos.putNextEntry(ZipEntry("readme.txt"))
                zos.write("ignore me".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("Aladdin (USA).sfc"))
                zos.write(romBytes)
                zos.closeEntry()
            }
            val zipBytes = zipOut.toByteArray()

            // Direct byte parser check
            assertEquals(expectedInnerCrc, MultiplayerRomSyncManager.extractLargestRomCrcFromZipTail(zipBytes))

            // Archive.org metadata parser check
            val archiveMetaJson =
                """
                {
                  "result": [
                    {"name": "other.nes", "crc32": "11223344"},
                    {"name": "Super Mario Bros. (World).nes", "crc32": "3337ec46"}
                  ]
                }
                """.trimIndent()
            assertEquals(
                "3337EC46",
                MultiplayerRomSyncManager.extractArchiveOrgFileCrcFromMetadata(
                    StringReader(archiveMetaJson),
                    "Super Mario Bros. (World).nes",
                ),
            )

            // Live localhost HTTP Range 206 Partial Content server test
            val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
            val stopped = AtomicBoolean(false)
            val rangeObserved = AtomicBoolean(false)
            val thread =
                Thread {
                    while (!stopped.get()) {
                        val sock = runCatching { server.accept() }.getOrNull() ?: break
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            var line = reader.readLine()
                            var rangeHeader = ""
                            while (!line.isNullOrEmpty()) {
                                if (line.startsWith("Range:", ignoreCase = true)) {
                                    rangeHeader = line.substringAfter(':').trim()
                                    rangeObserved.set(true)
                                }
                                line = reader.readLine()
                            }
                            val body =
                                if (rangeHeader.startsWith("bytes=-")) {
                                    val suffix = rangeHeader.removePrefix("bytes=-").toIntOrNull() ?: zipBytes.size
                                    val start = (zipBytes.size - suffix).coerceAtLeast(0)
                                    zipBytes.copyOfRange(start, zipBytes.size)
                                } else {
                                    zipBytes.copyOfRange(0, minOf(512, zipBytes.size))
                                }
                            val out = s.getOutputStream()
                            val respHeader =
                                "HTTP/1.1 206 Partial Content\r\n" +
                                    "Content-Length: ${body.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                            out.write(respHeader.toByteArray(Charsets.ISO_8859_1))
                            out.write(body)
                            out.flush()
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            try {
                val probed =
                    MultiplayerRomSyncManager.probeRemoteRomCrc32Hex(
                        downloadUrl = "http://127.0.0.1:${server.localPort}/Aladdin%20(USA).zip",
                        isArcade = false,
                        timeoutMs = 2000,
                    )
                assertTrue("Expected HTTP Range request to be sent", rangeObserved.get())
                assertEquals(expectedInnerCrc, probed)
            } finally {
                stopped.set(true)
                runCatching { server.close() }
                thread.join(1000L)
            }
        }
    @Test
    fun remoteConsoleZipNeverFallsBackToOuterContainerCrc() = runBlocking {
        var fileProbes = 0
        val consoleCrc = MultiplayerRomSyncManager.resolveRemoteRomCrcIdentity(
            downloadUrl = "https://archive.org/download/item/game.zip", isArcade = false,
            zipProbe = { null }, fileProbe = { fileProbes++; "AABBCCDD" },
        )
        assertNull(consoleCrc)
        assertEquals(0, fileProbes)
        val arcadeCrc = MultiplayerRomSyncManager.resolveRemoteRomCrcIdentity(
            downloadUrl = "https://archive.org/download/item/game.zip", isArcade = true,
            zipProbe = { throw AssertionError("Arcade identity must use the container") },
            fileProbe = { "AABBCCDD" },
        )
        assertEquals("AABBCCDD", arcadeCrc)
        assertNull(MultiplayerRomSyncManager.resolveRemoteRomCrcIdentity(
            downloadUrl = "https://archive.org/download/item/game.chd", isArcade = false,
            zipProbe = { "AABBCCDD" }, fileProbe = { throw AssertionError("Disc identity must stay unknown") },
        ))
    }

    @Test
    fun incompleteCatalogEvidenceDoesNotBlockUnknownOrUnprobedCandidates() = runBlocking {
        val room = testRoom("Example", gameCrc = "AABBCCDD")
        val candidates = (1..8).map { CatalogRomMatch("snes", "Example", "$it.zip", "https://example.invalid/$it.zip") }
        val mixed = MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(room, candidates.take(2)) {
            if (it.filename == "1.zip") "11111111" else null
        }
        assertEquals(CatalogCrcVerification.UNVERIFIED, mixed?.crcVerification)
        assertEquals("2.zip", mixed?.filename)
        val limited = MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(room, candidates) { "11111111" }
        assertEquals(CatalogCrcVerification.UNVERIFIED, limited?.crcVerification)
        assertEquals("7.zip", limited?.filename)
        val allDifferent = MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(room, candidates.take(2)) { "11111111" }
        assertEquals(CatalogCrcVerification.MISMATCH, allDifferent?.crcVerification)
    }

    @Test
    fun zipIdentityRequiresTheWholeCentralDirectoryRatherThanTheLastVisibleMember() {
        val output = java.io.ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("largest.sfc")); zip.write(ByteArray(8192) { 7 }); zip.closeEntry()
            repeat(100) { index ->
                zip.putNextEntry(ZipEntry("metadata_" + index + "_" + "x".repeat(80) + ".txt"))
                zip.write(1); zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("small.sfc")); zip.write(ByteArray(10) { 3 }); zip.closeEntry()
        }
        val bytes = output.toByteArray()
        val suffix = bytes.takeLast(4096).toByteArray()
        assertNull("Partial directory cannot prove the largest member", MultiplayerRomSyncManager.extractLargestRomCrcFromZipTail(suffix))
        assertEquals(crcHex(ByteArray(8192) { 7 }), MultiplayerRomSyncManager.extractLargestRomCrcFromZipTail(bytes))
        assertNull(MultiplayerRomSyncManager.extractLargestRomCrcFromZipTail(bytes.copyOf(bytes.size - 1)))
        assertNull(MultiplayerRomSyncManager.extractLargestRomCrcFromZipTail(byteArrayOf(1, 2)))
    }

    @Test
    fun cancellingRemoteVerificationDoesNotConvertCancellationIntoAnUnverifiedDownloadOffer() = runBlocking {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        var returnedOffer = false
        val job = launch {
            MultiplayerRomSyncManager.resolveBestCatalogMatchByCrc(
                room = testRoom("Example", gameCrc = "AABBCCDD"),
                candidates = listOf(CatalogRomMatch("snes", "Example", "game.zip", "https://example.invalid/game.zip")),
                crcProbe = { started.complete(Unit); kotlinx.coroutines.awaitCancellation() },
            )
            returnedOffer = true
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertFalse(returnedOffer)
    }

}

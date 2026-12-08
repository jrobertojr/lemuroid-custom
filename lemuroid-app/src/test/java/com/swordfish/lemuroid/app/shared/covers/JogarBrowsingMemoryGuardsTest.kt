package com.swordfish.lemuroid.app.shared.covers

import com.swordfish.lemuroid.app.tv.shared.TVGameMetadataHelper
import com.swordfish.lemuroid.lib.library.db.entity.Game
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.lang.reflect.Proxy

class JogarBrowsingMemoryGuardsTest {
    @Before
    fun setUp() {
        CoverFallbackInterceptor.clearCaches()
    }

    @After
    fun tearDown() {
        CoverFallbackInterceptor.clearCaches()
    }

    private fun sampleGame(
        title: String = "Super Mario World (USA)",
        fileName: String = "Super Mario World (USA).sfc",
        systemId: String = "snes",
    ) = Game(
        fileName = fileName,
        fileUri = "content://games/$fileName",
        title = title,
        systemId = systemId,
        developer = "Nintendo",
        coverFrontUrl = null,
        lastIndexedAt = 1L,
    )

    private fun fakeChain(
        request: Request,
        call: Call,
        proceed: (Request) -> Response,
    ): Interceptor.Chain =
        Proxy.newProxyInstance(
            Interceptor.Chain::class.java.classLoader,
            arrayOf(Interceptor.Chain::class.java),
        ) { _, method, args ->
            when (method.name) {
                "request" -> request
                "call" -> call
                "proceed" -> proceed(args!![0] as Request)
                else -> error("Unexpected chain operation: ${method.name}")
            }
        } as Interceptor.Chain

    @Test
    fun memoryCacheBudgetStaysBoundedUnderLargeHeap() {
        val largeHeap = 512L * 1024 * 1024
        assertEquals(16 * 1024 * 1024, CoverUtils.resolveMemoryCacheCapBytes(largeHeap, constrained = true))
        assertEquals(8 * 1024 * 1024, CoverUtils.resolveMemoryCacheCapBytes(64L * 1024 * 1024, constrained = true))
        assertEquals(48 * 1024 * 1024, CoverUtils.resolveMemoryCacheCapBytes(largeHeap, constrained = false))
    }

    @Test
    fun imageDimensionBudgetsAreTighterOnConstrainedDevices() {
        assertEquals(256, CoverUtils.cardMaxDimensionPx(constrained = true))
        assertEquals(360, CoverUtils.cardMaxDimensionPx(constrained = false))
        assertEquals(160, CoverUtils.smallCoverMaxDimensionPx(constrained = true))
        assertEquals(224, CoverUtils.smallCoverMaxDimensionPx(constrained = false))
        assertEquals(640, CoverUtils.heroMaxDimensionPx(constrained = true))
        assertEquals(960, CoverUtils.heroMaxDimensionPx(constrained = false))
        assertEquals(960 to 540, CoverUtils.backdropMaxDimensionsPx(constrained = true))
        assertEquals(1280 to 720, CoverUtils.backdropMaxDimensionsPx(constrained = false))
    }

    @Test
    fun blankGameTitleDoesNotCrashFallbackTitleComputation() {
        assertEquals("?", CoverUtils.computeTitle(sampleGame(title = "   ")))
        assertEquals("?", CoverUtils.computeTitle(sampleGame(title = "")))
        assertEquals("SMW", CoverUtils.computeTitle(sampleGame(title = "Super Mario World (USA)")))
    }

    @Test
    fun streamingTreeParserExtractsPngPathsWithoutJsonDom() {
        val payload =
            """
            {
              "sha": "abc",
              "tree": [
                {"path": "README.md", "type": "blob"},
                {"path": "Super Mario World (USA).png", "mode": "100644", "type": "blob"},
                {"path": "Pok\u00e9mon - FireRed Version (USA).png", "type": "blob"},
                {"path": "nested/ignored.png", "type": "blob"},
                {"path": "Street Fighter II' - Champion Edition (USA).png", "type": "blob"}
              ]
            }
            """.trimIndent()

        val parsed =
            CoverFallbackInterceptor.extractPngPathsFromTreeStream(
                ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8)),
            )

        assertEquals(
            listOf(
                "Super Mario World (USA).png",
                "Pokémon - FireRed Version (USA).png",
                "Street Fighter II' - Champion Edition (USA).png",
            ),
            parsed,
        )
    }

    @Test
    fun streamingTreeParserHonorsSizeLimitAndCancellation() {
        val payload = """{"tree":[{"path":"Alpha (USA).png"},{"path":"Beta (USA).png"}]}"""
        val oversized =
            CoverFallbackInterceptor.extractPngPathsFromTreeStream(
                ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8)),
                maxChars = 16,
            )
        assertTrue(oversized.isEmpty())

        var checks = 0
        val bigEntries = (0 until 300).joinToString(",") { """{"path":"Game $it (USA).png"}""" }
        val bigPayload = """{"tree":[$bigEntries]}"""
        val canceled =
            CoverFallbackInterceptor.extractPngPathsFromTreeStream(
                ByteArrayInputStream(bigPayload.toByteArray(Charsets.UTF_8)),
                isCanceled = {
                    checks++
                    true
                },
            )
        assertTrue(canceled.isEmpty())
        assertTrue(checks > 0)
    }

    @Test
    fun compactFilenameMatcherPrefersRegionMatchesAndRejectsSequels() {
        val files =
            listOf(
                "Super Mario World (Japan).png",
                "Super Mario World (Beta).png",
                "Super Mario World (USA).png",
                "Super Mario World 2 - Yoshi's Island (USA).png",
                "Street Fighter II (USA).png",
                "Legend of Zelda, The (USA).png",
                "Pokémon - Red Version (USA).png",
            )

        assertEquals(
            "Super Mario World (USA).png",
            CoverFallbackInterceptor.findBestMatchingFilename(files, listOf("Super Mario World")),
        )
        assertEquals(
            "Street Fighter II (USA).png",
            CoverFallbackInterceptor.findBestMatchingFilename(files, listOf("Street Fighter 2")),
        )
        assertEquals(
            "Legend of Zelda, The (USA).png",
            CoverFallbackInterceptor.findBestMatchingFilename(files, listOf("The Legend of Zelda")),
        )
        assertEquals(
            "Pokémon - Red Version (USA).png",
            CoverFallbackInterceptor.findBestMatchingFilename(files, listOf("Pokemon - Red Version")),
        )
        assertNull(
            CoverFallbackInterceptor.findBestMatchingFilename(
                listOf("Super Mario World 2 - Yoshi's Island (USA).png"),
                listOf("Super Mario World"),
            ),
        )
    }

    @Test
    fun gridScopeStripsInternalHeadersSkipsRemoteScrapeAndCachesMiss() {
        val req =
            Request.Builder()
                .url("https://thumbnails.libretro.com/Nintendo%20-%20Super%20Nintendo%20Entertainment%20System/Named_Boxarts/NonExistentGame.png")
                .header(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, "snes")
                .header(CoverFallbackInterceptor.HEADER_GAME_FILENAME, "NonExistentGame.sfc")
                .header(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE, CoverFallbackInterceptor.SCOPE_GRID)
                .build()

        val firstPassUrls = mutableListOf<String>()
        val client = OkHttpClient()
        CoverFallbackInterceptor.intercept(
            fakeChain(req, client.newCall(req)) { outbound ->
                assertNull(outbound.header(CoverFallbackInterceptor.HEADER_GAME_SYSTEM))
                assertNull(outbound.header(CoverFallbackInterceptor.HEADER_GAME_FILENAME))
                assertNull(outbound.header(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE))
                firstPassUrls.add(outbound.url.toString())
                Response.Builder()
                    .request(outbound)
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body(ByteArray(0).toResponseBody())
                    .build()
            },
        ).use { res ->
            assertEquals(404, res.code)
        }

        // Grid scope must never call Wikipedia/ScreenScraper/SteamGridDB during scroll.
        assertFalse(firstPassUrls.any { it.contains("wikipedia.org") || it.contains("steamgriddb.com") || it.contains("screenscraper.fr") })

        // Repeat request for the same missing grid card must short-circuit immediately on cached miss.
        var secondPassCalls = 0
        CoverFallbackInterceptor.intercept(
            fakeChain(req, client.newCall(req)) { outbound ->
                secondPassCalls++
                Response.Builder()
                    .request(outbound)
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body(ByteArray(0).toResponseBody())
                    .build()
            },
        ).use { res ->
            assertEquals(404, res.code)
        }
        assertEquals(1, secondPassCalls)
    }

    @Test
    fun formatDescriptionCombinesHeaderAndSynopsisCleanly() {
        val game = sampleGame(title = "Chrono Trigger")
        assertEquals(
            "SNES • Square\nA time-traveling RPG.",
            TVGameMetadataHelper.formatDescription("SNES • Square", "  A time-traveling RPG.  ", game),
        )
        assertEquals(
            "SNES • Square",
            TVGameMetadataHelper.formatDescription("SNES • Square", "   ", game),
        )
        assertEquals(
            "Chrono Trigger",
            TVGameMetadataHelper.formatDescription("", "", game),
        )
    }
}

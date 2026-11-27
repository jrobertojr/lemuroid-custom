/**
 * Automated test suite for Locadora multi-repository and dynamic catalog connectors.
 *
 * Uses node:test and node:assert/strict (zero external dependencies).
 * Tests:
 * 1. loadConsoles() returning > 11 systems when external sources are active;
 * 2. loadConsoleGames() merging and deduplicating bundled + external sources;
 * 3. Custom source adapters: repo_json, romm, http_autoindex, webdav;
 * 4. Lazy resolution of Internet Archive .zip files via /metadata/{id} in resolveDownloadTarget;
 * 5. getArtUrls() Libretro Cloudflare primary + GitHub raw fallback + game.boxUrl priority;
 * 6. EXT_TO_CONSOLE in library-sync.js for newly added system file extensions;
 * 7. Failure resilience: external source errors do not break catalog loading or bundled games.
 */

import test, { describe, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ASSETS_ROOT = path.resolve(__dirname, "../../../lemuroid-app/src/main/assets/locadoura");

// Global mocks for Node environment
const localStorageStore = new Map();
let nativeMocks = {};
let mockFetchRegistry = new Map();
let mockFetchDefaultFallback = null;

globalThis.window = {
  localStorage: {
    getItem: (k) => (localStorageStore.has(k) ? localStorageStore.get(k) : null),
    setItem: (k, v) => localStorageStore.set(k, String(v)),
    removeItem: (k) => localStorageStore.delete(k),
    clear: () => localStorageStore.clear(),
  },
  Capacitor: {
    Plugins: {
      LocadouraNative: new Proxy(
        {},
        {
          get: (target, prop) => {
            return nativeMocks[prop] || undefined;
          },
        }
      ),
    },
  },
};

globalThis.fetch = async (url, opts) => {
  const urlStr = String(url);

  // Check custom mock registry first
  for (const [pattern, handler] of mockFetchRegistry.entries()) {
    if (typeof pattern === "string" ? urlStr.includes(pattern) : pattern.test(urlStr)) {
      return handler(urlStr, opts);
    }
  }

  // Fallback to local files if matching data/ path
  const cleanDataPath = urlStr.replace(/^\/+/, "");
  if (cleanDataPath.startsWith("data/")) {
    const localFilePath = path.join(ASSETS_ROOT, cleanDataPath);
    if (fs.existsSync(localFilePath)) {
      const content = fs.readFileSync(localFilePath, "utf8");
      return {
        ok: true,
        status: 200,
        text: async () => content,
        json: async () => JSON.parse(content),
      };
    }
  }

  if (typeof mockFetchDefaultFallback === "function") {
    return mockFetchDefaultFallback(urlStr, opts);
  }

  return {
    ok: false,
    status: 404,
    text: async () => "Not Found",
    json: async () => {
      throw new Error("404 Not Found");
    },
  };
};

// Dynamic imports of modules under test
const {
  loadConsoles,
  loadConsoleGames,
  invalidateCatalogCache,
  resolveDownloadTarget,
  getArtUrls,
  loadConsoleArt,
} = await import("../../../lemuroid-app/src/main/assets/locadoura/js/catalog.js");

const {
  ALL_SYSTEMS,
  getBuiltInSourceMeta,
  getRepoConfigSafe,
  nativeFetchJson,
  probeAndIdentifyRepository,
  inferConsoleFromName,
} = await import("../../../lemuroid-app/src/main/assets/locadoura/js/sources.js");

const {
  registerLocalFile,
  matchLocalRom,
  syncLocalLibrary,
  getUnifiedLibrary,
} = await import("../../../lemuroid-app/src/main/assets/locadoura/js/library-sync.js");

describe("Locadora Multi-Repository & Catalog Test Suite", () => {
  beforeEach(() => {
    localStorageStore.clear();
    nativeMocks = {};
    mockFetchRegistry.clear();
    mockFetchDefaultFallback = null;
    invalidateCatalogCache();
  });

  test("1. loadConsoles() returns > 11 systems when external sources are enabled", async () => {
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: {
        bundled: true,
        "homebrew-hub": true,
        "universal-db": true,
        "pspdev-homebrew": true,
        "ppsspp-store": true,
        "libretro-buildbot": true,
        "ia-dos-shareware": true,
        "freedos-games": true,
        "pouet-dos": false,
      },
      customSources: [],
      apiConfig: {},
    });

    const consoles = await loadConsoles();
    assert.ok(Array.isArray(consoles), "Consoles should be an array");
    assert.ok(
      consoles.length > 11,
      `Expected more than 11 systems, got ${consoles.length}`
    );

    const ids = consoles.map((c) => c.id);
    assert.ok(ids.includes("snes"), "Should contain SNES");
    assert.ok(ids.includes("nes"), "Should contain NES");
    assert.ok(ids.includes("3ds"), "Should contain 3DS");
    assert.ok(ids.includes("psp"), "Should contain PSP");
    assert.ok(ids.includes("psx"), "Should contain PSX");
    assert.ok(ids.includes("dos"), "Should contain DOS");
    assert.ok(ids.includes("atari7800"), "Should contain Atari 7800");
    assert.ok(ids.includes("lynx"), "Should contain Lynx");

    const threeDs = consoles.find((c) => c.id === "3ds");
    assert.equal(threeDs?.archNote, "64-bit", "3DS should have 64-bit archNote");
  });

  test("2. loadConsoleGames() merges and deduplicates bundled + external sources", async () => {
    // Enable bundled + homebrew-hub for GBA
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: {
        bundled: true,
        "homebrew-hub": true,
      },
      customSources: [],
      apiConfig: {},
    });

    // Mock Homebrew Hub GBA games list
    mockFetchRegistry.set("hh3.gbdev.io/api/search", async () => ({
      ok: true,
      status: 200,
      json: async () => ({
        results: [
          {
            title: "Goodboy Galaxy",
            filename: "goodboy.gba",
            download_url: "https://hh.org/goodboy.gba",
            size: 16777216,
            author: "Rik",
          },
          {
            title: "Anguna",
            filename: "anguna.gba",
            download_url: "https://hh.org/anguna.gba",
            size: 8388608,
            author: "Nathan Tolbert",
          },
        ],
      }),
    }));

    const gbaBundle = await loadConsoleGames("gba");
    assert.ok(Array.isArray(gbaBundle.games), "GBA bundle should contain games");
    assert.ok(gbaBundle.games.length >= 2, "Should contain merged games");

    const goodboy = gbaBundle.games.find((g) => g.file === "goodboy.gba");
    assert.ok(goodboy, "Should contain external game Goodboy Galaxy");
    assert.equal(goodboy._sourceId, "homebrew-hub");
    assert.equal(goodboy._sourceLabel, "Homebrew Hub");
    assert.ok(goodboy.url.startsWith("https://"), "Should have absolute URL");
  });

  test("3. Custom adapters: repo_json, romm, http_autoindex, webdav", async () => {
    // A) repo_json adapter
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: { bundled: false },
      customSources: [
        {
          id: "custom-repo",
          type: "repo_json",
          name: "Meu Repo LAN",
          baseUrl: "http://lan.local/repo.json",
          consoleId: "snes",
        },
      ],
      apiConfig: {},
    });

    mockFetchRegistry.set("http://lan.local/repo.json", async () => ({
      ok: true,
      status: 200,
      json: async () => ({
        baseUrl: "http://lan.local/roms/",
        fields: ["title", "file", "size", "region"],
        games: [
          ["Super Mario World (Custom)", "smw.sfc", 524288, "USA"],
          ["Zelda Link to the Past (LAN)", "zelda.sfc", 1048576, "USA"],
        ],
      }),
    }));

    const snesBundle = await loadConsoleGames("snes");
    assert.equal(snesBundle.games.length, 2);
    assert.equal(snesBundle.games[0].title, "Super Mario World (Custom)");
    assert.equal(snesBundle.games[0].url, "http://lan.local/roms/smw.sfc");
    assert.equal(snesBundle.games[0]._sourceId, "custom-repo");

    // B) RomM adapter
    invalidateCatalogCache();
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: { bundled: false },
      customSources: [
        {
          id: "my-romm",
          type: "romm",
          name: "RomM Server",
          baseUrl: "http://romm.lan:8080",
          consoleId: "snes",
        },
      ],
      apiConfig: {},
    });

    mockFetchRegistry.set("http://romm.lan:8080/api/platforms", async () => ({
      ok: true,
      status: 200,
      json: async () => [{ id: 42, slug: "snes", name: "Super Nintendo" }],
    }));

    mockFetchRegistry.set("http://romm.lan:8080/api/roms?platform_id=42&limit=100", async () => ({
      ok: true,
      status: 200,
      json: async () => ({
        items: [
          {
            id: 101,
            name: "Super Metroid (RomM)",
            file_name: "metroid.sfc",
            file_size: 3145728,
            description: "A classic sci-fi journey.",
          },
        ],
      }),
    }));

    const rommBundle = await loadConsoleGames("snes");
    assert.equal(rommBundle.games.length, 1);
    assert.equal(rommBundle.games[0].title, "Super Metroid (RomM)");
    assert.equal(rommBundle.games[0].url, "http://romm.lan:8080/api/roms/101/download");
    assert.equal(rommBundle.games[0].boxUrl, "http://romm.lan:8080/api/roms/101/cover");

    // C) http_autoindex adapter (Nginx JSON + gamelist.xml)
    invalidateCatalogCache();
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: { bundled: false },
      customSources: [
        {
          id: "nas-autoindex",
          type: "http_autoindex",
          name: "NAS HTTP Index",
          baseUrl: "http://nas.lan/snes/",
          consoleId: "snes",
        },
      ],
      apiConfig: {},
    });

    mockFetchRegistry.set("http://nas.lan/snes/gamelist.xml", async () => ({
      ok: true,
      status: 200,
      text: async () => `
        <gameList>
          <game>
            <path>./dkc.sfc</path>
            <name>Donkey Kong Country (Enriched)</name>
            <desc>Kremlings stole the banana hoard.</desc>
            <image>./covers/dkc.png</image>
          </game>
        </gameList>
      `,
    }));

    mockFetchRegistry.set("http://nas.lan/snes/", async () => ({
      ok: true,
      status: 200,
      json: async () => [
        { name: "dkc.sfc", type: "file", size: 4194304 },
        { name: "notes.txt", type: "file", size: 50 },
      ],
    }));

    const autoIndexBundle = await loadConsoleGames("snes");
    assert.equal(autoIndexBundle.games.length, 1);
    assert.equal(autoIndexBundle.games[0].title, "Donkey Kong Country (Enriched)");
    assert.equal(autoIndexBundle.games[0].file, "dkc.sfc");
    assert.equal(autoIndexBundle.games[0].boxUrl, "http://nas.lan/snes/covers/dkc.png");

    // D) webdav adapter
    invalidateCatalogCache();
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: { bundled: false },
      customSources: [
        {
          id: "webdav-source",
          type: "webdav",
          name: "WebDAV Drive",
          baseUrl: "http://webdav.local/roms/snes/",
          consoleId: "snes",
        },
      ],
      apiConfig: {},
    });

    nativeMocks.fetchWebDavDir = async () => ({
      ok: true,
      entries: [
        { name: "fzero.sfc", isDir: false, size: 524288, url: "http://webdav.local/roms/snes/fzero.sfc" },
        { name: "subfolder", isDir: true, size: 0 },
      ],
    });

    const webdavBundle = await loadConsoleGames("snes");
    assert.equal(webdavBundle.games.length, 1);
    assert.equal(webdavBundle.games[0].file, "fzero.sfc");
    assert.equal(webdavBundle.games[0]._sourceId, "webdav-source");
  });

  test("4. Lazy resolution of Internet Archive .zip in resolveDownloadTarget()", async () => {
    const archiveGame = {
      title: "Dangerous Dave in the Haunted Mansion",
      archiveIdentifier: "msdos_Dangerous_Dave_in_the_Haunted_Mansion_1991",
      _sourceId: "ia-dos-shareware",
    };

    mockFetchRegistry.set(
      "https://archive.org/metadata/msdos_Dangerous_Dave_in_the_Haunted_Mansion_1991",
      async () => ({
        ok: true,
        status: 200,
        json: async () => ({
          files: [
            { name: "dave2_meta.xml", size: 1200 },
            { name: "dave2_thumb.jpg", size: 4500 },
            { name: "dave2.zip", size: 485230 },
          ],
        }),
      })
    );

    const target = await resolveDownloadTarget("dos", archiveGame);
    assert.equal(target.filename, "dave2.zip");
    assert.equal(
      target.url,
      "https://archive.org/download/msdos_Dangerous_Dave_in_the_Haunted_Mansion_1991/dave2.zip"
    );
    assert.equal(target.sourceId, "ia-dos-shareware");
  });

  test("5. getArtUrls() Libretro Cloudflare primary + GitHub fallback + direct game.boxUrl priority", async () => {
    // Direct boxUrl takes priority
    const directGame = {
      title: "Custom Game",
      boxUrl: "https://my-cdn.com/cover.png",
      snapUrl: "https://my-cdn.com/snap.png",
    };
    const directArt = getArtUrls("snes", directGame);
    assert.equal(directArt.boxUrl, "https://my-cdn.com/cover.png");
    assert.equal(directArt.snapUrl, "https://my-cdn.com/snap.png");
    assert.equal(directArt.hasEntry, true);

    // Libretro naming for game without direct art (loaded from data/art/snes.json)
    await loadConsoleArt("snes");
    const normalGame = {
      title: "Super Mario World",
      file: "Super Mario World (U) [!].zip",
    };
    const art = getArtUrls("snes", normalGame);
    assert.ok(art.hasEntry, "Should find art entry for Super Mario World");
    assert.ok(
      art.boxUrl.includes(
        "thumbnails.libretro.com/Nintendo%20-%20Super%20Nintendo%20Entertainment%20System/Named_Boxarts/Super%20Mario%20World%20(USA).png"
      ),
      `Expected boxUrl with Libretro CDN, got ${art.boxUrl}`
    );
    assert.ok(
      art.boxFallbackUrl.includes(
        "raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/Super%20Mario%20World%20(USA).png"
      ),
      `Expected boxFallbackUrl with GitHub raw, got ${art.boxFallbackUrl}`
    );
  });

  test("6. EXT_TO_CONSOLE in library-sync.js maps all newly supported systems", async () => {
    const testCases = [
      { name: "castlevania.chd", expected: "psx" },
      { name: "tekken.pbp", expected: "psp" },
      { name: "gta.cso", expected: "psp" },
      { name: "dave.dosz", expected: "dos" },
      { name: "mario.3dsx", expected: "3ds" },
      { name: "california_games.lnx", expected: "lynx" },
      { name: "galaga.a78", expected: "atari7800" },
      { name: "sonic.ngc", expected: "ngc" },
      { name: "gunpey.wsc", expected: "wsc" },
      { name: "alex_kidd.sms", expected: "mastersystem" },
      { name: "sonic.md", expected: "megadrive" },
    ];

    // A) Registering and matching in memory
    for (const { name, expected } of testCases) {
      registerLocalFile(expected, name, 1024, "doc-" + name, "tree-1");
      const matched = matchLocalRom(expected, { file: name, title: name });
      assert.ok(matched, `Expected matchLocalRom to find ${name} in console ${expected}`);
      assert.equal(matched.localName, name);
    }

    // B) Verify static EXT_TO_CONSOLE definitions in library-sync.js
    const libSyncCode = fs.readFileSync(
      path.join(ASSETS_ROOT, "js/library-sync.js"),
      "utf8"
    );
    const extMatch = libSyncCode.match(/const EXT_TO_CONSOLE = \{([\s\S]*?)\};/);
    assert.ok(extMatch, "EXT_TO_CONSOLE map must be present in library-sync.js");
    const extToConsole = {};
    for (const line of extMatch[1].split("\n")) {
      const m = line.match(/(?:"([^"]+)"|([a-zA-Z0-9_-]+))\s*:\s*"([^"]+)"/);
      if (m) {
        const ext = m[1] || m[2];
        extToConsole[ext] = m[3];
      }
    }
    for (const { name, expected } of testCases) {
      const ext = name.split(".").pop();
      assert.equal(
        extToConsole[ext],
        expected,
        `Extension .${ext} in EXT_TO_CONSOLE should map to ${expected}`
      );
    }

    // C) Test classification via guessConsoleByExt during getUnifiedLibrary
    nativeMocks.scanFolders = async () => ({
      filesByConsole: {},
      defaultFiles: testCases.map((tc) => ({ name: tc.name, size: 2048 })),
      totalScanned: testCases.length,
    });
    globalThis.window.__lemuroidGlobalRomUri = "content://roms";
    await syncLocalLibrary();

    const consolesList = testCases.map((tc) => ({ id: tc.expected, name: tc.expected }));
    const unified = await getUnifiedLibrary(
      consolesList,
      async (cid) => {
        const found = testCases.filter((tc) => tc.expected === cid);
        return {
          games: found.map((f) => ({ title: f.name, file: f.name })),
        };
      },
      async () => null
    );

    assert.ok(
      unified.items.length >= testCases.length,
      `Should classify all ${testCases.length} files via guessConsoleByExt into unified library (got ${unified.items.length})`
    );
  });

  test("7. Resilience: external source errors do not break catalog loading or bundled games", async () => {
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: {
        bundled: true,
        "homebrew-hub": true, // Will fail
      },
      customSources: [
        {
          id: "failing-source",
          type: "romm",
          baseUrl: "http://offline-server.local",
          consoleId: "gba",
        },
      ],
      apiConfig: {},
    });

    // Make homebrew hub and custom romm fail completely
    mockFetchRegistry.set("hh3.gbdev.io", async () => {
      throw new Error("Network timeout or DNS resolution failure");
    });
    mockFetchRegistry.set("http://offline-server.local", async () => {
      return { ok: false, status: 500, json: async () => ({ error: "Server down" }) };
    });

    // Bundled GBA games should still load without throwing
    const bundle = await loadConsoleGames("gba");
    assert.ok(bundle && Array.isArray(bundle.games), "Should safely return games bundle");
    assert.ok(bundle.games.length > 0, "Bundled games should remain intact despite external failures");
  });

  test("8. Auto-identification (probeAndIdentifyRepository) & subfolder traversal in http_autoindex", async () => {
    assert.equal(inferConsoleFromName("PlayStation"), "psx");
    assert.equal(inferConsoleFromName("PlayStation Portable"), "psp");
    assert.equal(inferConsoleFromName("NES-Famicom"), "nes");

    mockFetchRegistry.set("http://my-nas.lan/roms/PlayStation/HomebrewGame/", async () => ({
      ok: true,
      status: 200,
      text: async () => `<html><body><a href="hb_psx.chd">hb_psx.chd</a></body></html>`,
    }));
    mockFetchRegistry.set("http://my-nas.lan/roms/PlayStation/", async () => ({
      ok: true,
      status: 200,
      text: async () =>
        `<html><body><a href="HomebrewGame/">HomebrewGame/</a><a href="demo.chd">demo.chd</a></body></html>`,
    }));
    mockFetchRegistry.set("http://my-nas.lan/roms/api/platforms", async () => ({
      ok: false,
      status: 404,
      text: async () => "Not Found",
    }));
    mockFetchRegistry.set("http://my-nas.lan/roms/", async () => ({
      ok: true,
      status: 200,
      text: async () =>
        `<html><body><a href="../">../</a><a href="PlayStation/">PlayStation/</a><a href="PSP/">PSP/</a><a href="NES/">NES/</a></body></html>`,
    }));

    const probe = await probeAndIdentifyRepository("http://my-nas.lan/roms/");
    assert.equal(probe.ok, true);
    assert.equal(probe.detectedType, "http_autoindex");
    assert.ok(probe.detectedConsoles.includes("psx"));
    assert.ok(probe.detectedConsoles.includes("psp"));
    assert.ok(probe.detectedConsoles.includes("nes"));

    invalidateCatalogCache();
    nativeMocks.getRepoConfig = async () => ({
      enabledBuiltIns: { bundled: false },
      customSources: [
        {
          id: "my-nas-multi",
          type: "http_autoindex",
          name: "Meu NAS Multi",
          baseUrl: "http://my-nas.lan/roms/",
          consoleId: "",
        },
      ],
      apiConfig: {},
    });

    const psxBundle = await loadConsoleGames("psx");
    assert.equal(psxBundle.games.length, 2, "Should collect root + depth-2 subfolder CHD files");
    assert.ok(psxBundle.games.some((g) => g.file === "demo.chd"));
    assert.ok(
      psxBundle.games.some(
        (g) => g.file === "hb_psx.chd" && g.url === "http://my-nas.lan/roms/PlayStation/HomebrewGame/hb_psx.chd"
      )
    );
  });
});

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
  loadConsoleGamesProgressive,
  getDownloadUrl,
  invalidateCatalogCache,
  resolveDownloadTarget,
  getArtUrls,
  loadConsoleArt,
} = await import("../../../lemuroid-app/src/main/assets/locadoura/js/catalog.js");

const {
  ALL_SYSTEMS,
  BUILTIN_SOURCES,
  PUBLIC_ARCHIVE_SOURCES,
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
  deleteLocalRom,
} = await import("../../../lemuroid-app/src/main/assets/locadoura/js/library-sync.js");

const quietBuiltIns = { bundled: true, "homebrew-hub": false, "universal-db": false,
  "pspdev-homebrew": false, "ppsspp-store": false, "libretro-buildbot": false,
  "ia-psp-cso": false, "ia-psp-psn": false, "ia-psx-chd-usa": false, "ia-ps1-rip-chd-ck": false, "ia-ps1-arquivista": false, "ia-exodos": false,
  "ia-gg-public": false,
  "ia-segacd-chd": false,
  "ia-ngp-public": false,
  "ia-ngc-public": false,
  "ia-ws-public": false,
  "ia-wsc-public": false,
  "ia-fbneo-parent": false,
  "ia-mame2003plus-public": false,
  "ia-ps1-chd-public": false,

  "ia-dos-shareware": false, "freedos-games": false, "pouet-dos": false };
function deferred() { let resolve; const promise = new Promise((r) => { resolve = r; }); return {promise, resolve}; }
function repoResponse(title, file = "demo.sfc", baseUrl = "https://roms.example/") {
  return {ok:true,status:200,json:async()=>({baseUrl,fields:["title","file"],games:[[title,file]]})};
}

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

    mockFetchRegistry.set("http://my-nas.lan/roms/NES/HomebrewGame/", async () => ({
      ok: true,
      status: 200,
      text: async () => `<html><body><a href="hb_nes.nes">hb_nes.nes</a></body></html>`,
    }));
    mockFetchRegistry.set("http://my-nas.lan/roms/NES/", async () => ({
      ok: true,
      status: 200,
      text: async () =>
        `<html><body><a href="HomebrewGame/">HomebrewGame/</a><a href="demo.nes">demo.nes</a></body></html>`,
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

    const nesBundle = await loadConsoleGames("nes");
    assert.equal(nesBundle.games.length, 2, "Should collect root + depth-2 subfolder NES files");
    assert.ok(nesBundle.games.some((g) => g.file === "demo.nes"));
    assert.ok(
      nesBundle.games.some(
        (g) => g.file === "hb_nes.nes" && g.url === "http://my-nas.lan/roms/NES/HomebrewGame/hb_nes.nes"
      )
    );
  });

  test("9. bundled catalog is usable before slow sources; concurrent listeners share one request", async () => {
    const gate=deferred(), first=deferred(); let requests=0, settled=false;
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:quietBuiltIns, customSources:[{id:"slow",type:"repo_json",name:"Slow",baseUrl:"https://slow.example/progressive.json",consoleId:"snes"}]});
    mockFetchRegistry.set("https://slow.example/progressive.json",async()=>{requests++;await gate.promise;return repoResponse("External demo");});
    const updates=[];
    const loading=loadConsoleGamesProgressive("snes",b=>{updates.push(b);if(b.games.length) first.resolve(b);}).then(b=>{settled=true;return b;});
    const bundled=await first.promise;
    assert.ok(bundled.games.length>=954);
    assert.equal(bundled.loadingSources,true);
    assert.equal(settled,false,"Remote source must not hold local games hostage");
    const retained=bundled.games[0], url=getDownloadUrl("snes",retained);
    assert.match(url,/^https?:\/\//);
    const joined=[];const joining=loadConsoleGamesProgressive("snes",b=>joined.push(b));
    for(const cid of ["nes","gba","gb","gbc","n64"]) await loadConsoleGames(cid);
    assert.equal(getDownloadUrl("snes",retained),url,"Cache eviction must not destroy bundled download URLs");
    gate.resolve();const final=await loading;await joining;
    assert.equal(requests,1);
    assert.equal(final.loadingSources,false);
    assert.ok(final.games.some(g=>g.title==="External demo"));
    assert.equal(updates.at(-1),final);
    assert.equal(updates.at(-2).games.at(-1), final.games.at(-1), "Unchanged external cards keep object identity across final publication");
    assert.equal(joined.at(-1),final);
  });

  test("10. invalidation prevents an old in-flight response from repopulating the current cache", async () => {
    const gate=deferred(), first=deferred();let updates=0;
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:quietBuiltIns,customSources:[{id:"old",type:"repo_json",baseUrl:"https://old.example/catalog.json",consoleId:"snes"}]});
    mockFetchRegistry.set("https://old.example/catalog.json",async()=>{await gate.promise;return repoResponse("Old remote");});
    const old=loadConsoleGamesProgressive("snes",b=>{updates++;first.resolve(b);});
    await first.promise;
    invalidateCatalogCache();const delivered=updates;
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:{...quietBuiltIns,bundled:false},customSources:[{id:"new",type:"repo_json",baseUrl:"https://new.example/catalog.json",consoleId:"snes"}]});
    mockFetchRegistry.set("https://new.example/catalog.json",async()=>repoResponse("New remote"));
    const fresh=await loadConsoleGames("snes");
    gate.resolve();await old;
    assert.equal(updates,delivered,"Obsolete subscriptions must stop publishing");
    assert.equal(await loadConsoleGames("snes"),fresh);
    assert.deepEqual(fresh.games.map(g=>g.title),["New remote"]);
  });

  test("11. fast sources publish before slow ones while repository copies retain distinct identities", async () => {
    const gate=deferred(), fast=deferred();
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:{...quietBuiltIns,bundled:false},customSources:[
      {id:"preferred",type:"repo_json",baseUrl:"https://priority.example/catalog.json",consoleId:"snes"},
      {id:"fast",type:"repo_json",baseUrl:"https://fast.example/catalog.json",consoleId:"snes"}]});
    mockFetchRegistry.set("https://priority.example/catalog.json",async()=>{await gate.promise;return repoResponse("Preferred","same.sfc");});
    mockFetchRegistry.set("https://fast.example/catalog.json",async()=>repoResponse("Fast","same.sfc"));
    const loading=loadConsoleGamesProgressive("snes",b=>{if(b.games.some(g=>g.title==="Fast"))fast.resolve(b);});
    const early=await fast.promise;
    assert.equal(early.loadingSources,true);
    gate.resolve();const final=await loading;
    assert.equal(final.games.length,2);assert.equal(final.games[0].title,"Preferred");
    assert.notEqual(final.games[0]._key, final.games[1]._key);
    assert.equal(final.games[0]._favoriteKey, "same.sfc");
    assert.equal(final.games[1]._favoriteKey, "same.sfc", "Persisted legacy favorites remain valid across repository copies");
    assert.deepEqual(final.games.map(g => g._sourceId), ["preferred", "fast"]);
  });

  test("12. completed download and deletion invalidate positive and negative local-match caches", async () => {
    const game={title:"Paging Probe Unique",file:"Paging Probe Unique.sfc"};
    assert.equal(matchLocalRom("snes",game),null);
    registerLocalFile("snes",game.file,123,"content://probe/file","content://probe/tree");
    assert.equal(matchLocalRom("snes",game)?.localName,game.file);
    nativeMocks.deleteLocalFile=async()=>({deleted:true});
    assert.equal(await deleteLocalRom("snes",matchLocalRom("snes",game)),true);
    assert.equal(matchLocalRom("snes",game),null);
  });

  test("13. PSP Archive sources expose direct CSO/ISO targets, excluding metadata, private files and other formats", async () => {
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false, "ia-psp-cso": true, "ia-psp-psn": true}});
    const metadata = {
      "psp-cso-collection": [
        {name: "A & B (USA).cso", size: "123456789"},
        {name: "nested/日本 (Japan).CSO", size: "2048"},
        {name: "Private.cso", private: "true"}, {name: "Wrong.iso"},
        {name: "Archive.7z"}, {name: "../Escape.cso"}, {name: "_files.xml"},
      ],
      PSNCollectionByGhostware: [
        {name: "Runner + Plus (Europe) (PSN).iso", size: "1000000000"},
        {name: "Unknown (World).iso", size: "NaN"},
        {name: "Private.iso", private: true}, {name: "Other.pkg"},
      ],
    };
    mockFetchRegistry.set("https://archive.org/metadata/", async (url) => ({ok: true, json: async () => ({files: metadata[url.split('/').pop()] || []})}));
    const consoles = await loadConsoles();
    assert.deepEqual(consoles.map(c => c.id), ["psp"]);
    const catalog = await loadConsoleGames("psp");
    assert.equal(catalog.games.length, 4);
    const cso = catalog.games.find(g => g.file === "A & B (USA).cso");
    const target = await resolveDownloadTarget("psp", cso);
    assert.equal(target.filename, cso.file);
    assert.equal(target.url, "https://archive.org/download/psp-cso-collection/A%20%26%20B%20(USA).cso");
    assert.equal(target.sourceId, "ia-psp-cso");
    assert.equal(cso.archiveIdentifier, undefined, "Direct PSP files must never use the DOS ZIP resolver");
    assert.equal(cso.size, 123456789);
    assert.equal(cso.region, "USA");
    assert.equal(catalog.games.find(g => g.file.startsWith("Runner")).region, "Europe");
    const nested = catalog.games.find(g => g.file.startsWith("nested/"));
    assert.equal(nested.region, "Japan");
    assert.ok(nested.url.endsWith("nested/%E6%97%A5%E6%9C%AC%20(Japan).CSO"));
    assert.equal((await resolveDownloadTarget("psp", nested)).filename, "日本 (Japan).CSO");
    assert.equal(catalog.games.find(g => g.file.startsWith("Unknown")).size, 0);
  });

  test("14. PSP collections toggle independently, retain the other source on failure, and stay out of other systems", async () => {
    const requested = [];
    let enablePsn = false;
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false, "ia-psp-cso": true, "ia-psp-psn": enablePsn}});
    mockFetchRegistry.set("https://archive.org/metadata/", async (url) => {
      requested.push(url);
      if (url.endsWith("PSNCollectionByGhostware")) throw new Error("Service temporarily unavailable");
      return {ok: true, json: async () => ({files: [{name: "Sample (USA).cso", size: "500"}]})};
    });
    assert.equal((await loadConsoleGames("psp")).games.length, 1);
    assert.equal(requested.length, 1, "Disabled PSN source must not fetch metadata");
    enablePsn = true;
    invalidateCatalogCache();
    assert.equal((await loadConsoleGames("psp")).games.length, 1, "A failed collection cannot hide the working collection");
    requested.length = 0;
    await loadConsoleGames("snes");
    assert.deepEqual(requested, [], "PSP collections must not load for SNES");
    for (const source of BUILTIN_SOURCES.filter(s => s.id.startsWith("ia-psp-"))) {
      assert.deepEqual(source.systems, ["psp"]);
      assert.equal(source.defaultEnabled, true);
    }
  });

  test("15. PS1 Rip CHD lists CHDs safely and marks restricted files", async () => {
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false, "ia-ps1-rip-chd-ck": true}});
    const requests = [];
    mockFetchRegistry.set("https://archive.org/metadata/ps1-rip-chd-ck", async (url) => {
      requests.push(url);
      return {ok: true, json: async () => ({files: [
        {name: "Sample & Demo (USA).chd", size: "435166207", private: "true"},
        {name: "Public (USA).CHD", size: "777"},
        {name: "Nested/Other.txt"}, {name: "Bad//Wrong.chd"},
        {name: "../Escape.chd"}, {name: "Track.bin"},
      ]})};
    });
    const catalog = await loadConsoleGames("psx");
    assert.equal(catalog.games.length, 2);
    const restricted = catalog.games[0];
    assert.equal(restricted._sourceId, "ia-ps1-rip-chd-ck");
    assert.equal(restricted._sourceLabel, "PS1 Rip CHD");
    assert.match(restricted._downloadBlockedReason, /acesso restrito/);
    assert.equal(restricted.size, 435166207);
    assert.equal(restricted.url, "https://archive.org/download/ps1-rip-chd-ck/Sample%20%26%20Demo%20(USA).chd");
    assert.equal(catalog.games[1]._downloadBlockedReason, undefined);
    assert.equal((await resolveDownloadTarget("psx", restricted)).filename, "Sample & Demo (USA).chd");
    assert.equal(restricted.archiveIdentifier, undefined);
    assert.deepEqual(requests, ["https://archive.org/metadata/ps1-rip-chd-ck"]);
  });

  test("16. PSP ignores legacy built-ins, bundled and custom repositories without changing other consoles", async () => {
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: true,
      "pspdev-homebrew": true, "ppsspp-store": true, "libretro-buildbot": true,
      "ia-psp-cso": true, "ia-psp-psn": true}, customSources: [
      {id: "legacy-psp", type: "repo_json", consoleId: "psp", baseUrl: "https://legacy.example/psp.json"},
      {id: "generic", type: "repo_json", baseUrl: "https://generic.example/games.json"},
    ]});
    const requested = [];
    mockFetchRegistry.set("https://archive.org/metadata/", async (url) => {
      requested.push(url);
      return {ok: true, json: async () => ({files: [{name: url.endsWith("psp-cso-collection") ? "One.cso" : "Two.iso"}]})};
    });
    mockFetchRegistry.set("https://legacy.example/", async (url) => { requested.push(url); return repoResponse("Legacy", "Legacy.iso"); });
    mockFetchRegistry.set("https://generic.example/", async (url) => { requested.push(url); return repoResponse("Generic", "Generic.iso"); });
    const catalog = await loadConsoleGames("psp");
    assert.deepEqual(catalog.games.map(g => g._sourceId), ["ia-psp-cso", "ia-psp-psn"]);
    assert.equal(requested.length, 2);
    const meta = getBuiltInSourceMeta();
    assert.deepEqual(meta.filter(s => s.systems.includes("psp")).map(s => s.id), ["ia-psp-cso", "ia-psp-psn"]);
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false,
      "pspdev-homebrew": true, "ppsspp-store": true, "libretro-buildbot": true}, customSources: [
      {id: "legacy-psp", type: "repo_json", consoleId: "psp", baseUrl: "https://legacy.example/psp.json"},
    ]});
    invalidateCatalogCache();
    assert.ok(!(await loadConsoles()).some(c => c.id === "psp"), "Legacy toggles cannot reactivate PSP when both selected collections are disabled");
  });

  test("17. item-level access restriction blocks even unmarked CHD files and catalog deduplicates within a source", async () => {
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false, "ia-ps1-rip-chd-ck": true}});
    mockFetchRegistry.set("https://archive.org/metadata/ps1-rip-chd-ck", async () => ({ok: true, json: async () => ({
      metadata: {"access-restricted-item": "true"},
      files: [{name: "Blocked.chd"}, {name: "Blocked.chd"}],
    })}));
    const catalog = await loadConsoleGames("psx");
    assert.equal(catalog.games.length, 1);
    assert.match(catalog.games[0]._downloadBlockedReason, /acesso restrito/);
  });

  test("18. PS1 ignores legacy and custom sources with only Rip CHD enabled", async () => {
    let enabled = true;
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: true,
      "libretro-buildbot": true, "ia-psx-chd-usa": true, "ia-ps1-rip-chd-ck": enabled},
      customSources: [{id: "old", type: "repo_json", consoleId: "psx", baseUrl: "https://old.example/catalog.json"},
        {id: "generic", type: "repo_json", baseUrl: "https://generic.example/catalog.json"}]});
    const requests = [];
    mockFetchRegistry.set("https://archive.org/metadata/ps1-rip-chd-ck", async url => {
      requests.push(url); return {ok: true, json: async () => ({files: [{name: "Nested/Public.chd", size: "123"}]})};
    });
    for (const prefix of ["https://old.example/", "https://generic.example/", "https://archive.org/metadata/chd_psx", "https://buildbot.libretro.com/"]) {
      mockFetchRegistry.set(prefix, async () => { assert.fail("Unexpected PS1 source: " + prefix); });
    }
    const catalog = await loadConsoleGames("psx");
    assert.deepEqual(catalog.games.map(g => g._sourceId), ["ia-ps1-rip-chd-ck"]);
    assert.equal(catalog.games[0].url, "https://archive.org/download/ps1-rip-chd-ck/Nested/Public.chd");
    assert.equal(requests.length, 1);
    assert.deepEqual(getBuiltInSourceMeta().filter(s => s.systems.includes("psx")).map(s => s.id), ["ia-ps1-rip-chd-ck", "ia-ps1-chd-public"]);
    enabled = false;
    invalidateCatalogCache();
    assert.ok(!(await loadConsoles()).some(c => c.id === "psx"));
    assert.equal((await loadConsoleGames("psx")).games.length, 0);
  });

  test("19. public PS1 replacement retains distinct identities and independent toggles", async () => {
    let rip = true;
    nativeMocks.getRepoConfig = async () => ({enabledBuiltIns: {...quietBuiltIns, bundled: false,
      "ia-ps1-rip-chd-ck": rip, "ia-ps1-chd-public": true}});
    mockFetchRegistry.set("https://archive.org/metadata/ps1-rip-chd-ck", async () => ({ok:true,json:async()=>({files:[{name:"Shared (US).chd"}]})}));
    mockFetchRegistry.set("https://archive.org/metadata/psx_chd_torrent_2_20220105", async () => ({ok:true,json:async()=>({files:[{name:"Shared (US).chd"},{name:"Private.chd",private:"true"}]})}));
    const catalog=await loadConsoleGames("psx");
    assert.equal(catalog.games.length,2);
    assert.notEqual(catalog.games[0]._key,catalog.games[1]._key);
    assert.equal(catalog.games[0]._downloadBlockedReason,undefined);
    assert.equal(catalog.games[1]._downloadBlockedReason,undefined);
    assert.equal(catalog.games[1].url,"https://archive.org/download/psx_chd_torrent_2_20220105/Shared%20(US).chd");
    rip=false;invalidateCatalogCache();
    assert.ok((await loadConsoles()).some(c=>c.id==="psx"));
    assert.deepEqual((await loadConsoleGames("psx")).games.map(g=>g._sourceId),["ia-ps1-chd-public"]);
  });

  test("20. eXoDOS lists only individual ZIPs under its exact subtree and keeps direct targets", async () => {
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:{...quietBuiltIns,bundled:false,"ia-exodos":true}});
    mockFetchRegistry.set("https://archive.org/metadata/exov5_2",async()=>({ok:true,json:async()=>({files:[
      {name:"eXo/eXoDOS/Demo & Test (1992).zip",size:"123456"},
      {name:"eXo/eXoDOS/Other/Game.zip",size:"321"},
      {name:"eXo/eXoDOS/../Escape.zip"},{name:"eXo/eXoDOS-copy/Wrong.zip"},
      {name:"eXo/Utilities.zip"},{name:"eXo/eXoDOS/manual.pdf"},
    ]})}));
    assert.deepEqual((await loadConsoles()).map(c=>c.id),["dos"]);
    const catalog=await loadConsoleGames("dos");
    assert.equal(catalog.games.length,2);
    const game=catalog.games[0],target=await resolveDownloadTarget("dos",game);
    assert.equal(game._sourceId,"ia-exodos");
    assert.equal(game.size,123456);
    assert.equal(game.archiveIdentifier,undefined);
    assert.equal(target.filename,"Demo & Test (1992).zip");
    assert.equal(target.url,"https://archive.org/download/exov5_2/eXo/eXoDOS/Demo%20%26%20Test%20(1992).zip");
    assert.equal(game._downloadBlockedReason,undefined);
    assert.deepEqual(BUILTIN_SOURCES.find(s=>s.id==="ia-exodos").systems,["dos"]);
  });

  test("21. eXoDOS bridge allows its bounded larger metadata without increasing the PS1 cap", async () => {
    const calls=[];
    nativeMocks.httpRequest=async args=>{
      calls.push(args);
      return {ok:true,body:JSON.stringify({files:[{name:args.url.endsWith("exov5_2")?"eXo/eXoDOS/Demo.zip":"Demo.chd"}],padding:" ".repeat(2*1024*1024)})};
    };
    await BUILTIN_SOURCES.find(s=>s.id==="ia-exodos").fetchGames("dos");
    await BUILTIN_SOURCES.find(s=>s.id==="ia-ps1-chd-public").fetchGames("psx");
    assert.equal(calls[0].maxBytes,4*1024*1024);
    assert.equal(calls[1].maxBytes,2*1024*1024);
    assert.equal(calls[0].cacheTtlSec,3600);
  });

  test("22. public sources isolate each system, exact subtree, format and private files", async () => {
    for (const source of PUBLIC_ARCHIVE_SOURCES) {
      const file=source.prefix+"Demo & Game"+source.extension;
      mockFetchRegistry.set("https://archive.org/metadata/"+source.identifier,async()=>({ok:true,json:async()=>({files:[
        {name:file,size:"456"},{name:source.prefix+"Private"+source.extension,private:"true"},
        {name:source.prefix+"../Escape"+source.extension},{name:source.prefix+"Manual.pdf"},
        ...(source.prefix?[{name:"Elsewhere/Game"+source.extension}]:[]),
      ]})}));
      const builtin=BUILTIN_SOURCES.find(s=>s.id===source.id);
      assert.deepEqual(builtin.systems,[source.systemId]);
      assert.deepEqual(await builtin.fetchGames("not-this-system"),[]);
      const games=await builtin.fetchGames(source.systemId);
      assert.equal(games.length,1,source.id);
      assert.equal(games[0].file,file);
      assert.equal(games[0].size,456);
      assert.equal(games[0]._downloadBlockedReason,undefined);
      assert.equal(games[0].archiveIdentifier,undefined);
      const target=await resolveDownloadTarget(source.systemId,games[0]);
      assert.equal(target.filename,"Demo & Game"+source.extension);
      assert.equal(target.url,"https://archive.org/download/"+source.identifier+"/"+file.split("/").map(encodeURIComponent).join("/"));
    }
  });

  test("23. public collections disappear when the whole Archive item becomes restricted", async () => {
    for (const source of PUBLIC_ARCHIVE_SOURCES) {
      mockFetchRegistry.set("https://archive.org/metadata/"+source.identifier,async()=>({ok:true,json:async()=>({
        metadata:{"access-restricted-item":"true"},files:[{name:source.prefix+"Blocked"+source.extension}],
      })}));
      assert.deepEqual(await BUILTIN_SOURCES.find(s=>s.id===source.id).fetchGames(source.systemId),[]);
    }
    assert.ok(!getBuiltInSourceMeta().some(s=>s.id==="ia-ps1-arquivista"));
  });

  test("24. each newly covered console is discovered only while its public source is enabled", async () => {
    for (const source of PUBLIC_ARCHIVE_SOURCES) {
      nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:{...quietBuiltIns,bundled:false,[source.id]:true}});
      invalidateCatalogCache();
      assert.deepEqual((await loadConsoles()).map(c=>c.id),[source.systemId]);
    }
    nativeMocks.getRepoConfig=async()=>({enabledBuiltIns:{...quietBuiltIns,bundled:false,"ia-ps1-arquivista":true}});
    invalidateCatalogCache();
    assert.deepEqual(await loadConsoles(),[]);
  });

});

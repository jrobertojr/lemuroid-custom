/**
 * Multi-repository sources and homebrew/catalog connectors for Locadoura.
 *
 * Implements public repositories (Homebrew Hub, Universal-DB, PSPDEV,
 * PPSSPP Store, Libretro Buildbot, Internet Archive PSP/MS-DOS, FreeDOS Games, Pouët)
 * and self-hosted / LAN connectors (RomM, HTTP Autoindex Nginx/Caddy, WebDAV, Repo JSON).
 */

export const ALL_SYSTEMS = [
  { id: "mame", name: "MAME 0.260 (Arcade)", shortName: "MAME 0.260", libretroRepo: "MAME", libretroCdnName: "MAME", isMame: true },
  { id: "fbneo", name: "FinalBurn Neo (Arcade)", shortName: "FBNeo", libretroRepo: "FBNeo_-_Arcade_Games", libretroCdnName: "FBNeo - Arcade Games", isMame: true },
  { id: "mame2003plus", name: "MAME 2003-Plus (Arcade)", shortName: "MAME 2003+", libretroRepo: "MAME", libretroCdnName: "MAME", isMame: true },
  { id: "snes", name: "Super Nintendo (SNES)", shortName: "SNES", libretroRepo: "Nintendo_-_Super_Nintendo_Entertainment_System", libretroCdnName: "Nintendo - Super Nintendo Entertainment System", isMame: false },
  { id: "nes", name: "NES (Nintendinho)", shortName: "NES", libretroRepo: "Nintendo_-_Nintendo_Entertainment_System", libretroCdnName: "Nintendo - Nintendo Entertainment System", isMame: false },
  { id: "megadrive", name: "Mega Drive / Genesis", shortName: "Mega Drive", libretroRepo: "Sega_-_Mega_Drive_-_Genesis", libretroCdnName: "Sega - Mega Drive - Genesis", isMame: false },
  { id: "gba", name: "Game Boy Advance", shortName: "GBA", libretroRepo: "Nintendo_-_Game_Boy_Advance", libretroCdnName: "Nintendo - Game Boy Advance", isMame: false },
  { id: "gbc", name: "Game Boy Color", shortName: "GBC", libretroRepo: "Nintendo_-_Game_Boy_Color", libretroCdnName: "Nintendo - Game Boy Color", isMame: false },
  { id: "gb", name: "Game Boy", shortName: "Game Boy", libretroRepo: "Nintendo_-_Game_Boy", libretroCdnName: "Nintendo - Game Boy", isMame: false },
  { id: "n64", name: "Nintendo 64", shortName: "N64", libretroRepo: "Nintendo_-_Nintendo_64", libretroCdnName: "Nintendo - Nintendo 64", isMame: false },
  { id: "nds", name: "Nintendo DS", shortName: "Nintendo DS", libretroRepo: "Nintendo_-_Nintendo_DS", libretroCdnName: "Nintendo - Nintendo DS", isMame: false },
  { id: "3ds", name: "Nintendo 3DS", shortName: "3DS", libretroRepo: "Nintendo_-_Nintendo_3DS", libretroCdnName: "Nintendo - Nintendo 3DS", isMame: false, archNote: "64-bit" },
  { id: "psx", name: "Sony PlayStation", shortName: "PSX", libretroRepo: "Sony_-_PlayStation", libretroCdnName: "Sony - PlayStation", isMame: false },
  { id: "psp", name: "PlayStation Portable", shortName: "PSP", libretroRepo: "Sony_-_PlayStation_Portable", libretroCdnName: "Sony - PlayStation Portable", isMame: false },
  { id: "mastersystem", name: "Master System", shortName: "Master System", libretroRepo: "Sega_-_Master_System_-_Mark_III", libretroCdnName: "Sega - Master System - Mark III", isMame: false },
  { id: "gg", name: "Game Gear", shortName: "Game Gear", libretroRepo: "Sega_-_Game_Gear", libretroCdnName: "Sega - Game Gear", isMame: false },
  { id: "segacd", name: "Sega CD / Mega CD", shortName: "Sega CD", libretroRepo: "Sega_-_Mega-CD_-_Sega_CD", libretroCdnName: "Sega - Mega-CD - Sega CD", isMame: false },
  { id: "pce", name: "PC Engine / TurboGrafx-16", shortName: "PC Engine", libretroRepo: "NEC_-_PC_Engine_-_TurboGrafx_16", libretroCdnName: "NEC - PC Engine - TurboGrafx 16", isMame: false },
  { id: "atari2600", name: "Atari 2600", shortName: "Atari 2600", libretroRepo: "Atari_-_2600", libretroCdnName: "Atari - 2600", isMame: false },
  { id: "atari7800", name: "Atari 7800", shortName: "Atari 7800", libretroRepo: "Atari_-_7800", libretroCdnName: "Atari - 7800", isMame: false },
  { id: "lynx", name: "Atari Lynx", shortName: "Lynx", libretroRepo: "Atari_-_Lynx", libretroCdnName: "Atari - Lynx", isMame: false },
  { id: "ngp", name: "Neo Geo Pocket", shortName: "NGP", libretroRepo: "SNK_-_Neo_Geo_Pocket", libretroCdnName: "SNK - Neo Geo Pocket", isMame: false },
  { id: "ngc", name: "Neo Geo Pocket Color", shortName: "NGPC", libretroRepo: "SNK_-_Neo_Geo_Pocket_Color", libretroCdnName: "SNK - Neo Geo Pocket Color", isMame: false },
  { id: "ws", name: "WonderSwan", shortName: "WonderSwan", libretroRepo: "Bandai_-_WonderSwan", libretroCdnName: "Bandai - WonderSwan", isMame: false },
  { id: "wsc", name: "WonderSwan Color", shortName: "WSC", libretroRepo: "Bandai_-_WonderSwan_Color", libretroCdnName: "Bandai - WonderSwan Color", isMame: false },
  { id: "dos", name: "MS-DOS (DOSBox)", shortName: "MS-DOS", libretroRepo: "DOS", libretroCdnName: "DOS", isMame: false },
];

export function isMameConsole(consoleId) {
  const c = String(consoleId || "").toLowerCase();
  return c === "mame" || c === "fbneo" || c === "mame2003plus" || c === "arcade";
}

export function getSystemMeta(consoleId) {
  if (!consoleId) return null;
  const c = String(consoleId).toLowerCase();
  return ALL_SYSTEMS.find((s) => s.id === c) || null;
}

/**
 * Native bridge HTTP text request with fetch() fallback.
 */
export async function nativeFetchText(url, opts = {}) {
  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  if (native && typeof native.httpRequest === "function") {
    const res = await native.httpRequest({
      url,
      method: opts.method || "GET",
      headers: opts.headers,
      sourceId: opts.sourceId,
      cacheTtlSec: opts.cacheTtlSec,
      maxBytes: opts.maxBytes,
    });
    if (res && res.ok) {
      return typeof res.body === "string" ? res.body : JSON.stringify(res.body);
    }
    throw new Error(res?.error || `HTTP ${res?.status || 500} via LocadouraNative`);
  }
  if (typeof fetch === "function") {
    const res = await fetch(url, opts);
    if (!res.ok) throw new Error(`HTTP ${res.status} ao carregar ${url}`);
    return await res.text();
  }
  throw new Error("Nenhum mecanismo HTTP disponível (sem LocadouraNative e sem fetch)");
}

/**
 * Native bridge HTTP JSON request with fetch() fallback.
 */
export async function nativeFetchJson(url, opts = {}) {
  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  if (native && typeof native.httpRequest === "function") {
    const res = await native.httpRequest({
      url,
      method: opts.method || "GET",
      headers: opts.headers,
      sourceId: opts.sourceId,
      cacheTtlSec: opts.cacheTtlSec,
      maxBytes: opts.maxBytes,
    });
    if (res && res.ok) {
      if (res.body && typeof res.body === "object") return res.body;
      if (typeof res.body === "string") return JSON.parse(res.body);
    }
    throw new Error(res?.error || `HTTP ${res?.status || 500} via LocadouraNative`);
  }
  if (typeof fetch === "function") {
    const res = await fetch(url, opts);
    if (!res.ok) throw new Error(`HTTP ${res.status} ao carregar ${url}`);
    return await res.json();
  }
  throw new Error("Nenhum mecanismo HTTP disponível");
}

const DEFAULT_REPO_CONFIG = {
  enabledBuiltIns: {
    bundled: true,
    "homebrew-hub": true,
    "universal-db": true,
    "pspdev-homebrew": false,
    "ppsspp-store": false,
    "ia-psp-cso": true,
    "ia-psp-psn": true,
    "ia-psx-chd-usa": false,
    "ia-ps1-rip-chd-ck": true,
    "ia-ps1-arquivista": false,
    "ia-exodos": true,
    "ia-gg-public": true,
    "ia-segacd-chd": true,
    "ia-ngp-public": true,
    "ia-ngc-public": true,
    "ia-ws-public": true,
    "ia-wsc-public": true,
    "ia-fbneo-parent": true,
    "ia-mame2003plus-public": true,
    "ia-ps1-chd-public": true,
    "libretro-buildbot": true,
    "ia-dos-shareware": true,
    "freedos-games": true,
    "pouet-dos": false,
  },
  customSources: [],
  apiConfig: {},
};

export async function getRepoConfigSafe() {
  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  if (native && typeof native.getRepoConfig === "function") {
    try {
      const res = await native.getRepoConfig({});
      if (res && typeof res === "object") {
        return {
          enabledBuiltIns: { ...DEFAULT_REPO_CONFIG.enabledBuiltIns, ...(res.enabledBuiltIns || {}) },
          customSources: Array.isArray(res.customSources) ? res.customSources : [],
          apiConfig: res.apiConfig || {},
        };
      }
    } catch {
      // Fallback below
    }
  }

  // Fallback to localStorage in web / test runner
  if (typeof window !== "undefined" && window.localStorage) {
    try {
      const stored = window.localStorage.getItem("locadoura_repo_config");
      if (stored) {
        const parsed = JSON.parse(stored);
        return {
          enabledBuiltIns: { ...DEFAULT_REPO_CONFIG.enabledBuiltIns, ...(parsed.enabledBuiltIns || {}) },
          customSources: Array.isArray(parsed.customSources) ? parsed.customSources : [],
          apiConfig: parsed.apiConfig || {},
        };
      }
    } catch {
      // ignore
    }
  }

  return JSON.parse(JSON.stringify(DEFAULT_REPO_CONFIG));
}

// In-memory cache for Universal-DB full.json to respect 2 GB RAM TV
let universalDbCache = null;
let universalDbCachePromise = null;
let universalDbCacheTime = 0;
const CACHE_TTL_MS = 10 * 60 * 1000;

async function getUniversalDbFull() {
  const now = Date.now();
  if (universalDbCache && now - universalDbCacheTime < CACHE_TTL_MS) {
    return universalDbCache;
  }
  if (universalDbCachePromise) return universalDbCachePromise;

  universalDbCachePromise = (async () => {
    const urls = [
      "https://db.universal-team.net/data/full.json",
      "https://raw.githubusercontent.com/Universal-Team/db/master/docs/data/full.json",
    ];
    try {
      for (const u of urls) {
        try {
          const data = await nativeFetchJson(u, {
            sourceId: "universal-db",
            cacheTtlSec: 600,
          });
          if (Array.isArray(data) && data.length > 0) {
            universalDbCache = data;
            universalDbCacheTime = Date.now();
            return universalDbCache;
          }
        } catch {
          // try next mirror
        }
      }
      return universalDbCache || [];
    } finally {
      universalDbCachePromise = null;
    }
  })();

  return universalDbCachePromise;
}

/**
 * 1. Homebrew Hub fetcher (GB, GBC, GBA, NES)
 */
async function fetchHomebrewHubGames(consoleId) {
  const platformMap = { gb: "GB", gbc: "GBC", gba: "GBA", nes: "NES" };
  const platform = platformMap[consoleId];
  if (!platform) return [];

  const url = `https://hh3.gbdev.io/api/search?platform=${encodeURIComponent(platform)}&page=1&page_elements=50`;
  const data = await nativeFetchJson(url, { sourceId: "homebrew-hub", cacheTtlSec: 1800 });
  const results = Array.isArray(data?.entries)
    ? data.entries
    : Array.isArray(data?.results)
    ? data.results
    : Array.isArray(data)
    ? data
    : [];

  const encodeRelPath = (p) => String(p || "").replace(/^\/+/, "").split("/").map(encodeURIComponent).join("/");
  const games = [];
  for (const item of results) {
    if (!item) continue;
    const typ = String(item.typetag || item.type || "").toLowerCase();
    if (typ === "music" || typ === "audio") continue;

    const slug = item.slug || item.id || "";
    let downloadUrl = item.download_url || item.url || "";
    let filename = item.filename || item.file || "";

    if (!downloadUrl && Array.isArray(item.files) && item.files.length > 0) {
      const chosen =
        item.files.find((f) => f && typeof f === "object" && f.default && f.playable !== false) ||
        item.files.find((f) => f && typeof f === "object" && f.playable !== false && f.type !== "manual") ||
        item.files[0];
      if (typeof chosen === "string") {
        downloadUrl = `https://hh3.gbdev.io/api/entry/${encodeURIComponent(slug)}/${encodeRelPath(chosen)}`;
        filename = chosen.split("/").pop() || chosen;
      } else if (chosen && (chosen.filename || chosen.name)) {
        const rawPath = chosen.filename || chosen.name;
        downloadUrl = chosen.url || `https://hh3.gbdev.io/api/entry/${encodeURIComponent(slug)}/${encodeRelPath(rawPath)}`;
        filename = rawPath.split("/").pop() || rawPath;
      }
    } else if (!downloadUrl && slug) {
      filename = `${slug}.zip`;
      downloadUrl = `https://hh3.gbdev.io/api/entry/${encodeURIComponent(slug)}/${encodeURIComponent(filename)}`;
    }

    if (!downloadUrl) continue;

    const resolveImg = (s) => {
      if (!s) return null;
      if (s.startsWith("http")) return s;
      if (s.startsWith("/")) return `https://hh3.gbdev.io${s}`;
      return `https://hh3.gbdev.io/api/entry/${encodeURIComponent(slug)}/${encodeRelPath(s)}`;
    };

    let boxUrl = null;
    let snapUrl = null;
    if (Array.isArray(item.screenshots) && item.screenshots.length > 0) {
      boxUrl = resolveImg(item.screenshots[0]);
      snapUrl = resolveImg(item.screenshots[1] || item.screenshots[0]);
    } else if (item.image) {
      boxUrl = resolveImg(item.image);
    }

    games.push({
      title: item.title || item.name || slug,
      file: filename || `${slug}.zip`,
      url: downloadUrl,
      size: Number(item.file_size || item.size || 0),
      boxUrl,
      snapUrl,
      synopsis: item.description || item.summary || "",
      developer: item.developer || item.author || item.creator || "",
      year: item.date ? Number(String(item.date).slice(0, 4)) || undefined : item.year ? Number(item.year) : undefined,
      _sourceId: "homebrew-hub",
      _sourceLabel: "Homebrew Hub",
      _license: item.license || "Open Source / Homebrew",
    });
  }

  return games;
}

/**
 * 2. Universal-DB fetcher (NDS, 3DS)
 */
async function fetchUniversalDbGames(consoleId) {
  if (consoleId !== "nds" && consoleId !== "3ds") return [];
  const full = await getUniversalDbFull();
  const games = [];

  for (const item of full) {
    if (!item) continue;
    const cats = Array.isArray(item.categories) ? item.categories.map((c) => String(c).toLowerCase()) : [];
    if (!cats.some((c) => c.includes("game"))) continue;

    const systems = Array.isArray(item.systems)
      ? item.systems.map((s) => String(s).toLowerCase())
      : [String(item.system || "").toLowerCase()];

    let downloadUrl = "";
    let filename = "";
    const downloads = item.downloads || item.attachments || {};

    if (consoleId === "nds") {
      const isDs = systems.some((s) => s.includes("ds") && !s.includes("3ds"));
      for (const [key, val] of Object.entries(downloads)) {
        const strVal = typeof val === "string" ? val : val?.url || "";
        const strKey = String(key).toLowerCase();
        if (strKey.endsWith(".nds") || strVal.toLowerCase().endsWith(".nds")) {
          downloadUrl = strVal;
          filename = strKey.endsWith(".nds") ? strKey : strVal.split("/").pop() || "game.nds";
          break;
        }
      }
      if (!downloadUrl && isDs && item.download) {
        downloadUrl = item.download;
        filename = downloadUrl.split("/").pop() || `${item.slug || "game"}.nds`;
      }
    } else if (consoleId === "3ds") {
      const is3ds = systems.some((s) => s.includes("3ds"));
      for (const [key, val] of Object.entries(downloads)) {
        const strVal = typeof val === "string" ? val : val?.url || "";
        const strKey = String(key).toLowerCase();
        // Ignore .t3x or tools, look for .3dsx
        if (strKey.endsWith(".3dsx") || strVal.toLowerCase().endsWith(".3dsx")) {
          downloadUrl = strVal;
          filename = strKey.endsWith(".3dsx") ? strKey : strVal.split("/").pop() || "game.3dsx";
          break;
        }
      }
      if (!downloadUrl && is3ds && item.download && !item.download.endsWith(".t3x")) {
        downloadUrl = item.download;
        filename = downloadUrl.split("/").pop() || `${item.slug || "game"}.3dsx`;
      }
    }

    if (!downloadUrl) continue;

    const boxUrl = item.image || item.icon || item.avatar || null;
    games.push({
      title: item.title || item.name || filename,
      file: filename,
      url: downloadUrl,
      size: Number(item.size || 0),
      boxUrl,
      snapUrl: null,
      synopsis: item.description || item.summary || "",
      developer: item.author || item.creator || "",
      _sourceId: "universal-db",
      _sourceLabel: "Universal-DB",
      _license: item.license || "Open Source / Homebrew",
    });
  }

  return games;
}

/**
 * 3. PSP Homebrew DB fetcher (PSP)
 */
async function fetchPspdevGames(consoleId) {
  if (consoleId !== "psp") return [];
  try {
    const data = await nativeFetchJson("https://pspdev.github.io/homebrew/catalog.json", {
      sourceId: "pspdev-homebrew",
      cacheTtlSec: 1800,
    });
    const list = Array.isArray(data?.apps)
      ? data.apps
      : Array.isArray(data?.entries)
      ? data.entries
      : Array.isArray(data)
      ? data
      : [];
    const games = [];
    for (const item of list) {
      if (!item) continue;
      const cat = String(item.category || "").toLowerCase();
      const cats = Array.isArray(item.categories) ? item.categories.map((c) => String(c).toLowerCase()) : [];
      if ((cat || cats.length > 0) && cat !== "game" && !cats.some((c) => c.includes("game"))) continue;

      const rel = Array.isArray(item.releases) && item.releases.length > 0 ? item.releases[0] : null;
      const downloadUrl = rel?.url || item.download_url || item.url || item.download || "";
      if (!downloadUrl) continue;
      const filename = item.filename || downloadUrl.split("/").pop() || `${item.id || "game"}.zip`;
      const rawIcon = item.media?.icon || item.icon || item.icon_url || item.image || null;
      const boxUrl = rawIcon
        ? rawIcon.startsWith("http")
          ? rawIcon
          : `https://pspdev.github.io/homebrew/${rawIcon.replace(/^\/+/, "")}`
        : null;
      const snapUrl = Array.isArray(item.media?.screenshots) && item.media.screenshots[0]
        ? item.media.screenshots[0]
        : item.screenshot || null;
      games.push({
        title: item.title || item.name || filename,
        file: filename,
        url: downloadUrl,
        size: Number(rel?.size || item.size || 0),
        boxUrl,
        snapUrl,
        synopsis: item.summary || item.description || "",
        developer: String(item.author || "").trim(),
        _sourceId: "pspdev-homebrew",
        _sourceLabel: "PSPDEV",
        _license: item.license || "The Unlicense / Homebrew",
      });
    }
    return games;
  } catch {
    return [];
  }
}

/**
 * 4. PPSSPP Homebrew Store fetcher (PSP)
 */
async function fetchPpssppStoreGames(consoleId) {
  if (consoleId !== "psp") return [];
  try {
    const data = await nativeFetchJson("http://store.ppsspp.org/index.json", {
      sourceId: "ppsspp-store",
      cacheTtlSec: 1800,
    });
    const list = Array.isArray(data) ? data : Array.isArray(data?.games) ? data.games : [];
    return list
      .filter((item) => item && item.download_url)
      .map((item) => {
        const filename = item.download_url.split("/").pop() || `${item.name}.zip`;
        return {
          title: item.name || filename,
          file: filename,
          url: item.download_url,
          size: Number(item.size || 0),
          boxUrl: item.icon_url || null,
          snapUrl: null,
          synopsis: item.description || "",
          developer: item.author || "",
          _sourceId: "ppsspp-store",
          _sourceLabel: "PPSSPP Store",
          _license: "Freeware / Open Source",
        };
      });
  } catch {
    return [];
  }
}

/**
 * 5. Libretro Buildbot Content Downloader (.index-extended)
 */
const LIBRETRO_BUILDBOT_DIRS = {
  nes: "Nintendo - Nintendo Entertainment System",
  snes: "Nintendo - Super Nintendo Entertainment System",
  gb: "Nintendo - Game Boy",
  gbc: "Nintendo - Game Boy Color",
  gba: "Nintendo - Game Boy Advance",
  megadrive: "Sega - Mega Drive - Genesis",
  atari2600: "Atari - 2600",
  atari7800: "Atari - 7800",
  lynx: "Atari - Lynx",
  psx: "Sony - PlayStation",
  pce: "NEC - PC Engine - TurboGrafx 16",
  psp: "Sony - PlayStation Portable",
  dos: "DOS",
};

async function fetchLibretroBuildbotGames(consoleId) {
  const dir = LIBRETRO_BUILDBOT_DIRS[consoleId];
  if (!dir) return [];

  const url = `https://buildbot.libretro.com/assets/cores/${encodeURIComponent(dir)}/.index-extended`;
  try {
    const text = await nativeFetchText(url, { sourceId: "libretro-buildbot", cacheTtlSec: 3600 });
    const lines = text.split("\n");
    const games = [];

    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line) continue;
      // .index-extended line format: "YYYY-MM-DD HH:MM:SS <checksum> <filename>" or "<date> <filename>"
      const tokens = line.split(/\s+/);
      const filename = tokens[tokens.length - 1];
      if (!filename || filename.startsWith(".")) continue;

      const dotIdx = filename.lastIndexOf(".");
      const stem = dotIdx > 0 ? filename.slice(0, dotIdx) : filename;
      const cleanTitle = stem.replace(/[-_]/g, " ").trim();
      const downloadUrl = `https://buildbot.libretro.com/assets/cores/${encodeURIComponent(dir)}/${encodeURIComponent(filename)}`;

      games.push({
        title: cleanTitle,
        file: filename,
        url: downloadUrl,
        size: 0,
        boxUrl: null,
        snapUrl: null,
        _sourceId: "libretro-buildbot",
        _sourceLabel: "Libretro Buildbot",
        _license: "Public Domain / Homebrew",
      });
    }

    return games;
  } catch {
    return [];
  }
}

/**
 * 6. Internet Archive MS-DOS Shareware & Demos
 */
async function fetchIaDosGames(consoleId) {
  if (consoleId !== "dos") return [];
  const query = encodeURIComponent("collection:(softwarelibrary_msdos_shareware OR softwarelibrary_msdos_demos)");
  const url = `https://archive.org/advancedsearch.php?q=${query}&fl[]=identifier,title,year,creator,item_size&sort[]=downloads%20desc&rows=120&page=1&output=json`;

  try {
    const data = await nativeFetchJson(url, { sourceId: "ia-dos-shareware", cacheTtlSec: 3600 });
    const docs = Array.isArray(data?.response?.docs) ? data.response.docs : [];

    return docs.map((doc) => {
      const id = String(doc.identifier || "");
      return {
        title: doc.title || id,
        file: `${id}.zip`,
        archiveIdentifier: id,
        url: `https://archive.org/download/${id}/${id}.zip`,
        boxUrl: `https://archive.org/services/img/${id}`,
        snapUrl: null,
        year: doc.year ? Number(doc.year) : undefined,
        developer: doc.creator || "",
        size: Number(doc.item_size || 0),
        _sourceId: "ia-dos-shareware",
        _sourceLabel: "Internet Archive",
        _license: "Shareware / Demo",
      };
    });
  } catch {
    return [];
  }
}

/**
 * 7. FreeDOS Games Repository (listing.csv)
 */
async function fetchFreedosGames(consoleId) {
  if (consoleId !== "dos") return [];
  const url = "https://www.ibiblio.org/pub/micro/pc-stuff/freedos/files/repositories/1.4/listing.csv";
  try {
    const text = await nativeFetchText(url, { sourceId: "freedos-games", cacheTtlSec: 3600 });
    const lines = text.split("\n");
    const games = [];

    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line || line.toLowerCase().startsWith("package,")) continue;
      const cols = line.split(",");
      if (cols.length < 3) continue;

      const pkgName = cols[0].trim();
      const titleCol = cols[1] ? cols[1].replace(/^"|"$/g, "").trim() : "";
      const group = cols[2].trim().toLowerCase();
      const desc = cols[9] ? cols[9].replace(/^"|"$/g, "").trim() : "";

      if (group !== "games" && !group.includes("game")) continue;

      const filename = `${pkgName}.zip`;
      const downloadUrl = `https://www.ibiblio.org/pub/micro/pc-stuff/freedos/files/repositories/1.4/games/${encodeURIComponent(filename)}`;

      games.push({
        title: titleCol || pkgName,
        file: filename,
        url: downloadUrl,
        size: 0,
        boxUrl: null,
        snapUrl: null,
        synopsis: desc,
        _sourceId: "freedos-games",
        _sourceLabel: "FreeDOS",
        _license: "Open Source (GPL/MIT/BSD/PD)",
      });
    }

    return games;
  } catch {
    return [];
  }
}

/**
 * 8. Pouët MS-DOS Demoscene
 */
async function fetchPouetDosGames(consoleId) {
  if (consoleId !== "dos") return [];
  const url = "https://api.pouet.net/v1/search/prod/?what=msdos";
  try {
    const data = await nativeFetchJson(url, { sourceId: "pouet-dos", cacheTtlSec: 3600 });
    const list = Array.isArray(data?.results) ? data.results : Array.isArray(data) ? data : [];
    const games = [];

    for (const item of list) {
      if (!item) continue;
      const download = item.download || item.url || "";
      if (!download || !download.toLowerCase().endsWith(".zip")) continue;
      const filename = download.split("/").pop() || `${item.id || "prod"}.zip`;

      games.push({
        title: item.name || filename,
        file: filename,
        url: download,
        size: 0,
        boxUrl: item.screenshot || null,
        snapUrl: null,
        synopsis: item.type || "MS-DOS Demoscene Production",
        developer: item.group?.name || "",
        _sourceId: "pouet-dos",
        _sourceLabel: "Pouët",
        _license: "Freeware / Demoscene",
      });
    }

    return games;
  } catch {
    return [];
  }
}

/** Direct files from the user-selected Internet Archive collections.
 * Only metadata is fetched here. Do not use archiveIdentifier: that field is
 * reserved for the DOS lazy-ZIP resolver and would replace the selected file.
 */
async function fetchArchiveFiles(consoleId, systemId, identifier, extension, sourceId, label, prefix = "", exposeRestricted = false, maxBytes = 2 * 1024 * 1024) {
  if (consoleId !== systemId) return [];
  const metadata = await nativeFetchJson(`https://archive.org/metadata/${encodeURIComponent(identifier)}`, {
    sourceId,
    cacheTtlSec: 3600,
    maxBytes,
  });
  if (!exposeRestricted && [true, 1, "true", "1"].includes(metadata?.metadata?.["access-restricted-item"])) return [];
  const files = Array.isArray(metadata?.files) ? metadata.files : [];
  return files.flatMap((entry) => {
    const filename = String(entry?.name || "");
    const parts = filename.split("/");
    if (!filename.startsWith(prefix) || !filename.toLowerCase().endsWith(extension) || filename.includes("\\") ||
        parts.some((part) => !part || part === "." || part === "..") ||
        (!exposeRestricted && [true, 1, "true", "1"].includes(entry?.private))) return [];
    const restricted = [true, 1, "true", "1"].includes(entry?.private) ||
      [true, 1, "true", "1"].includes(metadata?.metadata?.["access-restricted-item"]);
    const basename = parts[parts.length - 1];
    const size = Number(entry.size);
    const region = /\((?:USA|US|U)(?:\)|,)/i.test(basename) ? "USA"
      : /\((?:Europe|E)(?:\)|,)/i.test(basename) ? "Europe"
      : /\((?:Japan|J)(?:\)|,)/i.test(basename) ? "Japan"
      : /\(World\)/i.test(basename) ? "World" : "Other";
    return [{
      title: basename.slice(0, -extension.length),
      file: filename,
      url: `https://archive.org/download/${encodeURIComponent(identifier)}/${parts.map(encodeURIComponent).join("/")}`,
      size: Number.isSafeInteger(size) && size > 0 ? size : 0,
      region,
      ext: extension.slice(1),
      _sourceId: sourceId,
      _sourceLabel: label,
      ...(restricted ? { _downloadBlockedReason: "Esta coleção está com acesso restrito no Internet Archive. O servidor não disponibiliza este arquivo para download público." } : {}),
      _license: "Conforme cada item",
    }];
  });
}

// Verified public individual-file collections. Restricted items are excluded at refresh.
export const PUBLIC_ARCHIVE_SOURCES = [
  {
    "id": "ia-gg-public",
    "systemId": "gg",
    "name": "Game Gear ZIP",
    "identifier": "sega-game-gear-romset-ultra-us",
    "extension": ".zip",
    "prefix": ""
  },
  {
    "id": "ia-segacd-chd",
    "systemId": "segacd",
    "name": "Sega CD CHD",
    "identifier": "sega-mega-sega-cd-redump-collection",
    "extension": ".chd",
    "prefix": ""
  },
  {
    "id": "ia-ngp-public",
    "systemId": "ngp",
    "name": "Neo Geo Pocket",
    "identifier": "CentralArquivista-NEOGEOPOCKET",
    "extension": ".ngp",
    "prefix": ""
  },
  {
    "id": "ia-ngc-public",
    "systemId": "ngc",
    "name": "Neo Geo Pocket Color",
    "identifier": "CentralArquivista-NEOGEO-POCKETCOLOR",
    "extension": ".ngc",
    "prefix": ""
  },
  {
    "id": "ia-ws-public",
    "systemId": "ws",
    "name": "WonderSwan",
    "identifier": "CentralArquivista-BandaiWonderSwan",
    "extension": ".ws",
    "prefix": ""
  },
  {
    "id": "ia-wsc-public",
    "systemId": "wsc",
    "name": "WonderSwan Color ZIP",
    "identifier": "ef_bandai_wonderswan_color_no-intro_2024-04-08",
    "extension": ".zip",
    "prefix": ""
  },
  {
    "id": "ia-fbneo-parent",
    "systemId": "fbneo",
    "name": "FBNeo 1.0.0.3 Parent",
    "identifier": "fbneo-parent",
    "extension": ".zip",
    "prefix": "fbneo_1_0_0_3_Parent/Parent games/"
  },
  {
    "id": "ia-mame2003plus-public",
    "systemId": "mame2003plus",
    "name": "MAME 2003-Plus Non-Merged",
    "identifier": "MAME_2003-Plus_Reference",
    "extension": ".zip",
    "prefix": "roms/"
  },
  {
    "id": "ia-ps1-chd-public",
    "systemId": "psx",
    "name": "PS1 CHD Complementar",
    "identifier": "psx_chd_torrent_2_20220105",
    "extension": ".chd",
    "prefix": ""
  }
];

export const BUILTIN_SOURCES = [
  {
    id: "bundled",
    name: "Catálogo Integrado",
    description: "Catálogo padrão empacotado no app (11 sistemas).",
    license: "Várias (Freeware / Preservação)",
    systems: ["mame", "snes", "nes", "megadrive", "gba", "gbc", "gb", "n64", "mastersystem", "atari2600", "nds"],
    defaultEnabled: true,
    isBuiltIn: true,
  },
  {
    id: "homebrew-hub",
    name: "Homebrew Hub",
    description: "Catálogo comunitário de jogos homebrew (GB, GBC, GBA, NES).",
    license: "Open Source / Homebrew",
    systems: ["gb", "gbc", "gba", "nes"],
    defaultEnabled: true,
    fetchGames: fetchHomebrewHubGames,
  },
  {
    id: "universal-db",
    name: "Universal-DB",
    description: "Jogos homebrew abertos para Nintendo DS e 3DS.",
    license: "Open Source / Homebrew",
    systems: ["nds", "3ds"],
    defaultEnabled: true,
    fetchGames: fetchUniversalDbGames,
  },
  {
    id: "ia-psp-cso",
    name: "PSP CSO",
    description: "Coleção psp-cso-collection em arquivos CSO para PSP.",
    license: "Conforme cada item",
    systems: ["psp"],
    defaultEnabled: true,
    fetchGames: (consoleId) => fetchArchiveFiles(consoleId, "psp", "psp-cso-collection", ".cso", "ia-psp-cso", "PSP CSO"),
  },
  {
    id: "ia-psp-psn",
    name: "PSP PSN",
    description: "Coleção PSNCollectionByGhostware em arquivos ISO para PSP.",
    license: "Conforme cada item",
    systems: ["psp"],
    defaultEnabled: true,
    fetchGames: (consoleId) => fetchArchiveFiles(consoleId, "psp", "PSNCollectionByGhostware", ".iso", "ia-psp-psn", "PSP PSN"),
  },
  {
    id: "ia-ps1-rip-chd-ck",
    name: "PS1 Rip CHD",
    description: "Coleção ps1-rip-chd-ck em arquivos CHD para PlayStation.",
    license: "Conforme cada item",
    systems: ["psx"],
    defaultEnabled: true,
    fetchGames: (consoleId) => fetchArchiveFiles(consoleId, "psx", "ps1-rip-chd-ck", ".chd", "ia-ps1-rip-chd-ck", "PS1 Rip CHD", "", true),
  },
  {
    id: "ia-exodos",
    name: "eXoDOS v5.2",
    description: "Pacotes ZIP individuais da pasta eXo/eXoDOS de exov5_2. A compatibilidade de cada pacote depende de seu conteúdo.",
    license: "Conforme cada item",
    systems: ["dos"],
    defaultEnabled: true,
    // Metadata currently exceeds 2 MiB; retain a bounded limit for this larger item only.
    fetchGames: (consoleId) => fetchArchiveFiles(consoleId, "dos", "exov5_2", ".zip", "ia-exodos", "eXoDOS v5.2", "eXo/eXoDOS/", true, 4 * 1024 * 1024),
  },
  ...PUBLIC_ARCHIVE_SOURCES.map((source) => ({
    id: source.id,
    name: source.name,
    description: source.systemId === "fbneo" || source.systemId === "mame2003plus"
      ? `Arquivos individuais de ${source.identifier}. O ROMset deve corresponder à versão do núcleo escolhido.`
      : `Arquivos individuais de ${source.identifier} no Internet Archive.`,
    license: "Conforme cada item",
    systems: [source.systemId],
    defaultEnabled: true,
    fetchGames: (consoleId) => fetchArchiveFiles(consoleId, source.systemId, source.identifier, source.extension, source.id, source.name, source.prefix),
  })),
  {
    id: "libretro-buildbot",
    name: "Libretro Buildbot Content",
    description: "Conteúdo livre, demos e ferramentas do repositório oficial Libretro.",
    license: "Public Domain / Open Source",
    systems: ["nes", "snes", "gb", "gbc", "gba", "megadrive", "atari2600", "atari7800", "lynx", "pce", "dos"],
    defaultEnabled: true,
    fetchGames: fetchLibretroBuildbotGames,
  },
  {
    id: "ia-dos-shareware",
    name: "Internet Archive MS-DOS Shareware",
    description: "Shareware, freeware e demos clássicos de MS-DOS do Internet Archive.",
    license: "Shareware / Demo",
    systems: ["dos"],
    defaultEnabled: true,
    fetchGames: fetchIaDosGames,
  },
  {
    id: "freedos-games",
    name: "FreeDOS Games",
    description: "Jogos 100% de código aberto do repositório oficial FreeDOS.",
    license: "Open Source (GPL/MIT/BSD/PD)",
    systems: ["dos"],
    defaultEnabled: true,
    fetchGames: fetchFreedosGames,
  },
  {
    id: "pouet-dos",
    name: "Pouët MS-DOS Demoscene",
    description: "Demoscene e produções históricas MS-DOS (demos, intros).",
    license: "Freeware / Demoscene",
    systems: ["dos"],
    defaultEnabled: false,
    fetchGames: fetchPouetDosGames,
  },
];

export function getBuiltInSourceMeta() {
  return BUILTIN_SOURCES.map((s) => ({
    id: s.id,
    name: s.name,
    description: s.description,
    systems: s.systems,
    defaultEnabled: s.defaultEnabled,
    license: s.license,
  }));
}

/**
 * Custom Source Adapters: repo_json, romm, http_autoindex, webdav
 */

function parseGamelistXml(xmlText) {
  const result = new Map();
  if (!xmlText) return result;
  // Simple XML tag parser for <game><path>...</path><name>...</name><desc>...</desc><image>...</image></game>
  const gameBlocks = xmlText.match(/<game>([\s\S]*?)<\/game>/gi) || [];
  for (const block of gameBlocks) {
    const getTag = (tag) => {
      const m = block.match(new RegExp(`<${tag}>([\\s\\S]*?)<\\/${tag}>`, "i"));
      return m ? m[1].trim() : "";
    };
    const path = getTag("path");
    if (!path) continue;
    const filename = path.replace(/^(\.\/|\/)/, "").split("/").pop();
    result.set(filename.toLowerCase(), {
      name: getTag("name"),
      desc: getTag("desc"),
      image: getTag("image"),
      rating: getTag("rating"),
      genre: getTag("genre"),
      developer: getTag("developer"),
      publisher: getTag("publisher"),
    });
  }
  return result;
}

async function fetchCustomGamelist(baseUrl, sourceId) {
  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  const gamelistUrl = baseUrl.endsWith("/") ? `${baseUrl}gamelist.xml` : `${baseUrl}/gamelist.xml`;
  if (native && typeof native.fetchGamelistXml === "function") {
    try {
      const res = await native.fetchGamelistXml({ url: gamelistUrl, sourceId });
      if (res && res.ok && Array.isArray(res.games)) {
        const map = new Map();
        for (const g of res.games) {
          const fn = (g.path || "").split("/").pop().toLowerCase();
          if (fn) map.set(fn, g);
        }
        return map;
      }
    } catch {
      // Fallback to text parsing
    }
  }

  try {
    const xml = await nativeFetchText(gamelistUrl, { sourceId, cacheTtlSec: 1800 });
    return parseGamelistXml(xml);
  } catch {
    return new Map();
  }
}

async function fetchCustomRepoJson(src, consoleId) {
  if (src.consoleId && src.consoleId !== consoleId) return [];
  const url = src.baseUrl;
  const raw = await nativeFetchJson(url, { sourceId: src.id, cacheTtlSec: 1800 });
  const baseUrl = String(raw.baseUrl || src.baseUrl.substring(0, src.baseUrl.lastIndexOf("/") + 1));
  const rawGames = Array.isArray(raw.games) ? raw.games : [];
  const fields = Array.isArray(raw.fields) ? raw.fields : [];
  const fLen = fields.length;

  const games = [];
  for (let i = 0; i < rawGames.length; i++) {
    const row = rawGames[i];
    let obj = {};
    if (Array.isArray(row)) {
      for (let j = 0; j < fLen; j++) {
        obj[fields[j]] = row[j];
      }
    } else if (row && typeof row === "object") {
      obj = { ...row };
    }
    const relFile = obj.file || obj.rom || "";
    const isAbs = String(obj.url || "").startsWith("http://") || String(obj.url || "").startsWith("https://");
    const downloadUrl = isAbs ? obj.url : baseUrl + relFile.split("/").map(encodeURIComponent).join("/");

    games.push({
      ...obj,
      title: obj.title || relFile || `Jogo #${i + 1}`,
      file: relFile,
      url: downloadUrl,
      size: Number(obj.size || 0),
      _sourceId: src.id,
      _sourceLabel: src.name || "Repo JSON",
    });
  }
  return games;
}

async function fetchCustomRomm(src, consoleId) {
  const base = src.baseUrl.replace(/\/+$/, "");
  const platforms = await nativeFetchJson(`${base}/api/platforms`, { sourceId: src.id, cacheTtlSec: 1800 });
  const pList = Array.isArray(platforms) ? platforms : [];
  const plat = pList.find((p) => {
    const slug = String(p.slug || p.name || "").toLowerCase();
    return slug === consoleId || slug.includes(consoleId);
  });
  if (!plat) return [];

  const romsData = await nativeFetchJson(`${base}/api/roms?platform_id=${plat.id}&limit=100`, {
    sourceId: src.id,
    cacheTtlSec: 600,
  });
  const roms = Array.isArray(romsData) ? romsData : Array.isArray(romsData?.items) ? romsData.items : [];

  return roms.map((rom) => {
    const fn = rom.file_name || rom.fs_path?.split("/").pop() || `${rom.id}.zip`;
    return {
      title: rom.name || rom.title || fn,
      file: fn,
      url: `${base}/api/roms/${rom.id}/download`,
      boxUrl: `${base}/api/roms/${rom.id}/cover`,
      snapUrl: null,
      size: Number(rom.file_size || 0),
      synopsis: rom.description || "",
      year: rom.year ? Number(rom.year) : undefined,
      developer: rom.developer || "",
      _sourceId: src.id,
      _sourceLabel: src.name || "RomM",
    };
  });
}

const CONSOLE_EXTENSIONS = {
  snes: [".sfc", ".smc", ".zip", ".7z"],
  nes: [".nes", ".zip", ".7z"],
  megadrive: [".md", ".gen", ".bin", ".zip", ".7z"],
  gba: [".gba", ".zip", ".7z"],
  gbc: [".gbc", ".zip", ".7z"],
  gb: [".gb", ".zip", ".7z"],
  n64: [".n64", ".z64", ".v64", ".zip", ".7z"],
  nds: [".nds", ".zip", ".7z"],
  "3ds": [".3ds", ".3dsx", ".cci", ".zip"],
  psx: [".chd", ".cue", ".iso", ".pbp"],
  psp: [".iso", ".cso", ".pbp", ".zip"],
  mastersystem: [".sms", ".zip", ".7z"],
  gg: [".gg", ".zip", ".7z"],
  segacd: [".chd", ".cue", ".iso"],
  pce: [".pce", ".chd", ".cue", ".zip"],
  atari2600: [".a26", ".bin", ".zip"],
  atari7800: [".a78", ".bin", ".zip"],
  lynx: [".lnx", ".zip"],
  ngp: [".ngp", ".zip"],
  ngc: [".ngc", ".zip"],
  ws: [".ws", ".zip"],
  wsc: [".wsc", ".zip"],
  dos: [".zip", ".dosz"],
  mame: [".zip", ".7z"],
  fbneo: [".zip", ".7z"],
  mame2003plus: [".zip", ".7z"],
};

function matchesConsoleExt(filename, consoleId) {
  const allowed = CONSOLE_EXTENSIONS[consoleId] || [".zip"];
  const lower = String(filename || "").toLowerCase();
  return allowed.some((ext) => lower.endsWith(ext));
}

const FOLDER_CONSOLE_PATTERNS = [
  { id: "psx", re: /\b(psx|ps1|psone|playstation(?:\s*1)?)\b(?!.*\bportable\b)/i },
  { id: "psp", re: /\b(psp|playstation[\s_-]*portable)\b/i },
  { id: "snes", re: /\b(snes|sfc|super[\s_-]*nintendo|super[\s_-]*famicom)\b/i },
  { id: "nes", re: /\b(nes|fc|famicom|nintendinho)\b(?!.*\bsuper\b)/i },
  { id: "n64", re: /\b(n64|nintendo[\s_-]*64)\b/i },
  { id: "gba", re: /\b(gba|game[\s_-]*boy[\s_-]*advance)\b/i },
  { id: "gbc", re: /\b(gbc|game[\s_-]*boy[\s_-]*color)\b/i },
  { id: "gb", re: /\b(gb|game[\s_-]*boy)\b(?!.*\b(advance|color)\b)/i },
  { id: "nds", re: /\b(nds|nintendo[\s_-]*ds)\b(?!.*\b3ds\b)/i },
  { id: "3ds", re: /\b(3ds|nintendo[\s_-]*3ds)\b/i },
  { id: "megadrive", re: /\b(megadrive|mega[\s_-]*drive|genesis|md)\b/i },
  { id: "mastersystem", re: /\b(mastersystem|master[\s_-]*system|sms)\b/i },
  { id: "gg", re: /\b(game[\s_-]*gear|gg)\b/i },
  { id: "segacd", re: /\b(segacd|sega[\s_-]*cd|megacd|mega[\s_-]*cd|scd)\b/i },
  { id: "pce", re: /\b(pce|pc[\s_-]*engine|turbografx|tg16)\b/i },
  { id: "atari2600", re: /\b(atari[\s_-]*2600|a2600|2600)\b/i },
  { id: "atari7800", re: /\b(atari[\s_-]*7800|a7800|7800)\b/i },
  { id: "lynx", re: /\b(lynx|atari[\s_-]*lynx)\b/i },
  { id: "ngc", re: /\b(ngpc|ngc|neo[\s_-]*geo[\s_-]*pocket[\s_-]*color)\b/i },
  { id: "ngp", re: /\b(ngp|neo[\s_-]*geo[\s_-]*pocket)\b(?!.*\bcolor\b)/i },
  { id: "wsc", re: /\b(wsc|wonderswan[\s_-]*color)\b/i },
  { id: "ws", re: /\b(ws|wonderswan)\b(?!.*\bcolor\b)/i },
  { id: "dos", re: /\b(ms[\s_-]*dos|msdos|dosbox|dos)\b/i },
  { id: "fbneo", re: /\b(fbneo|fba|finalburn)\b/i },
  { id: "mame", re: /\b(mame|arcade)\b/i },
];

export function inferConsoleFromName(rawName) {
  const clean = String(rawName || "").replace(/[_\-/]+/g, " ").trim();
  if (!clean) return null;
  for (const entry of FOLDER_CONSOLE_PATTERNS) {
    if (entry.re.test(clean)) return entry.id;
  }
  return null;
}

const UNIQUE_EXT_TO_CONSOLE = {
  ".sfc": "snes",
  ".smc": "snes",
  ".nes": "nes",
  ".gba": "gba",
  ".gbc": "gbc",
  ".gb": "gb",
  ".n64": "n64",
  ".z64": "n64",
  ".v64": "n64",
  ".nds": "nds",
  ".3ds": "3ds",
  ".3dsx": "3ds",
  ".cci": "3ds",
  ".cso": "psp",
  ".pbp": "psp",
  ".md": "megadrive",
  ".gen": "megadrive",
  ".sms": "mastersystem",
  ".gg": "gg",
  ".pce": "pce",
  ".a26": "atari2600",
  ".a78": "atari7800",
  ".lnx": "lynx",
  ".ngp": "ngp",
  ".ngc": "ngc",
  ".ws": "ws",
  ".wsc": "wsc",
  ".dosz": "dos",
};

const IGNORED_INDEX_EXTS = [
  ".xml", ".sqlite", ".torrent", ".txt", ".md", ".json", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".html", ".htm", ".css", ".js", ".nfo", ".sfv", ".md5", ".sha1",
];

function safeDecodeHref(raw) {
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
}

function buildChildUrl(dirUrl, rawHref, decodedName) {
  const base = dirUrl.endsWith("/") ? dirUrl : `${dirUrl}/`;
  if (rawHref && !rawHref.startsWith("http://") && !rawHref.startsWith("https://")) {
    const cleanRel = rawHref.replace(/^\.\//, "").replace(/^\/+/, "");
    return `${base}${cleanRel}`;
  }
  const encoded = String(decodedName || "")
    .split("/")
    .map((seg) => encodeURIComponent(seg))
    .join("/");
  return `${base}${encoded}`;
}

async function listHttpDirectory(dirUrl, sourceId) {
  const base = dirUrl.endsWith("/") ? dirUrl : `${dirUrl}/`;
  const files = [];
  const dirs = [];

  try {
    const jsonRes = await nativeFetchJson(base, {
      sourceId,
      headers: { Accept: "application/json" },
      cacheTtlSec: 600,
    });
    if (Array.isArray(jsonRes)) {
      for (const e of jsonRes) {
        if (!e || !e.name) continue;
        const name = String(e.name).replace(/\/+$/, "");
        if (!name || name === "." || name === "..") continue;
        const isDir = Boolean(e.is_dir || e.type === "directory" || String(e.name).endsWith("/"));
        const rawHref = e.url && !String(e.url).startsWith("http") ? String(e.url) : "";
        const fullUrl = isDir
          ? `${buildChildUrl(base, rawHref, name).replace(/\/+$/, "")}/`
          : buildChildUrl(base, rawHref, name);
        if (isDir) dirs.push({ name, url: fullUrl });
        else files.push({ name, size: Number(e.size || 0), url: fullUrl });
      }
      return { ok: true, format: "json", files, dirs };
    }
  } catch {
    // Fallback to HTML directory listing
  }

  try {
    const html = await nativeFetchText(base, { sourceId, cacheTtlSec: 600 });
    const linkRe = /<a\s+(?:[^>]*?\s+)?href=["']([^"']+)["'][^>]*>([\s\S]*?)<\/a>/gi;
    const seen = new Set();
    let m;
    while ((m = linkRe.exec(html)) !== null) {
      const href = String(m[1] || "").trim();
      if (
        !href ||
        href.startsWith("?") ||
        href.startsWith("#") ||
        href.startsWith("/") ||
        href.startsWith("..") ||
        href.includes("://") ||
        href.startsWith("mailto:") ||
        href.startsWith("javascript:")
      ) {
        continue;
      }
      const cleanHref = href.replace(/^\.\//, "");
      if (!cleanHref || cleanHref === "./" || seen.has(cleanHref)) continue;
      seen.add(cleanHref);

      const isDir = cleanHref.endsWith("/");
      const decoded = safeDecodeHref(cleanHref.replace(/\/+$/, ""));
      if (!decoded || decoded === "." || decoded === "..") continue;

      if (isDir) {
        dirs.push({ name: decoded, url: `${base}${cleanHref}` });
      } else {
        const lower = decoded.toLowerCase();
        if (IGNORED_INDEX_EXTS.some((ext) => lower.endsWith(ext))) continue;
        files.push({ name: decoded, size: 0, url: `${base}${cleanHref}` });
      }
    }
    return { ok: true, format: "html", files, dirs };
  } catch {
    return { ok: false, format: "none", files: [], dirs: [] };
  }
}

/**
 * Probes any user-provided HTTP(S) URL to auto-detect repository type, suggested name,
 * console(s), subfolders, and sample file count before saving.
 */
export async function probeAndIdentifyRepository(rawUrl, opts = {}) {
  const url = String(rawUrl || "").trim();
  if (!/^https?:\/\//i.test(url)) {
    return { ok: false, error: "Informe uma URL válida começando com http:// ou https://" };
  }

  const cleanBase = url.replace(/\/+$/, "");
  const fallbackName = (() => {
    try {
      const u = new URL(url);
      const segs = u.pathname.split("/").filter(Boolean).map(safeDecodeHref);
      return segs[segs.length - 1] || u.hostname;
    } catch {
      return "Meu Repositório";
    }
  })();

  // 1. Check if it looks like a RomM server
  try {
    const platforms = await nativeFetchJson(`${cleanBase}/api/platforms`, {
      cacheTtlSec: 60,
      maxBytes: 2 * 1024 * 1024,
    });
    if (Array.isArray(platforms) && platforms.length > 0 && (platforms[0]?.slug || platforms[0]?.name)) {
      const detected = [];
      for (const p of platforms) {
        const inferred = inferConsoleFromName(p.slug || p.name);
        if (inferred && !detected.includes(inferred)) detected.push(inferred);
      }
      return {
        ok: true,
        detectedType: "romm",
        suggestedName: `RomM (${fallbackName})`,
        detectedConsoles: detected,
        suggestedConsoleId: "",
        sampleFilesCount: platforms.reduce((s, p) => s + Number(p.rom_count || 0), 0),
        subfolderCount: platforms.length,
        summary: `Servidor RomM identificado • ${platforms.length} plataforma(s)`,
      };
    }
  } catch {
    // Not RomM
  }

  // 2. Check if URL itself is a repo_json manifest
  if (url.toLowerCase().endsWith(".json") || opts.hintType === "repo_json") {
    try {
      const raw = await nativeFetchJson(url, { cacheTtlSec: 60 });
      if (raw && typeof raw === "object" && (Array.isArray(raw.games) || Array.isArray(raw.consoles))) {
        const consolesFound = Array.isArray(raw.consoles)
          ? raw.consoles.map((c) => c.id).filter(Boolean)
          : raw.id
          ? [String(raw.id).toLowerCase()]
          : [];
        const total = Array.isArray(raw.games)
          ? raw.games.length
          : Array.isArray(raw.consoles)
          ? raw.consoles.reduce((s, c) => s + Number(c.count || 0), 0)
          : 0;
        return {
          ok: true,
          detectedType: "repo_json",
          suggestedName: raw.name || fallbackName,
          detectedConsoles: consolesFound,
          suggestedConsoleId: consolesFound.length === 1 ? consolesFound[0] : "",
          sampleFilesCount: total,
          subfolderCount: consolesFound.length,
          summary: `Manifesto JSON identificado • ${total} jogo(s)`,
        };
      }
    } catch {
      // Not JSON manifest
    }
  }

  // 3. Check HTTP Directory Index (Nginx / Caddy / HTML autoindex + subfolders)
  const dir = await listHttpDirectory(url, opts.sourceId || "");
  if (dir.ok && (dir.files.length > 0 || dir.dirs.length > 0)) {
    const detected = new Set();
    const urlConsole = inferConsoleFromName(safeDecodeHref(url));
    if (urlConsole) detected.add(urlConsole);

    for (const d of dir.dirs) {
      const c = inferConsoleFromName(d.name);
      if (c) detected.add(c);
    }
    for (const f of dir.files.slice(0, 60)) {
      const lower = f.name.toLowerCase();
      for (const [ext, cid] of Object.entries(UNIQUE_EXT_TO_CONSOLE)) {
        if (lower.endsWith(ext)) {
          detected.add(cid);
          break;
        }
      }
    }

    const consoleList = Array.from(detected);
    const suggestedConsoleId = consoleList.length === 1 ? consoleList[0] : "";
    const parts = [];
    if (dir.files.length > 0) parts.push(`${dir.files.length} arquivo(s)`);
    if (dir.dirs.length > 0) parts.push(`${dir.dirs.length} subpasta(s)`);
    if (consoleList.length > 0) parts.push(`Sistemas: ${consoleList.map((c) => c.toUpperCase()).join(", ")}`);

    return {
      ok: true,
      detectedType: "http_autoindex",
      suggestedName: fallbackName,
      detectedConsoles: consoleList,
      suggestedConsoleId,
      sampleFilesCount: dir.files.length,
      subfolderCount: dir.dirs.length,
      summary: `Diretório HTTP (${dir.format.toUpperCase()}) • ${parts.join(" • ")}`,
    };
  }

  return {
    ok: false,
    error: "Não foi possível ler arquivos ou pastas nesta URL. Verifique o endereço ou se exige login.",
  };
}

const MAX_HTTP_SUBDIRS = 35;
const MAX_HTTP_GAMES_PER_SOURCE = 2000;

async function fetchCustomHttpAutoindex(src, consoleId) {
  if (src.consoleId && src.consoleId !== consoleId) return [];
  const base = src.baseUrl.endsWith("/") ? src.baseUrl : `${src.baseUrl}/`;
  const gamelistPromise = fetchCustomGamelist(base, src.id);

  const rootDir = await listHttpDirectory(base, src.id);
  if (!rootDir.ok) return [];

  const collected = [];
  const seenUrls = new Set();
  const pushFile = (f) => {
    if (!f || !f.name || !matchesConsoleExt(f.name, consoleId)) return;
    if (seenUrls.has(f.url)) return;
    seenUrls.add(f.url);
    collected.push(f);
  };

  // 1. Collect matching files directly in root
  for (const f of rootDir.files) {
    pushFile(f);
    if (collected.length >= MAX_HTTP_GAMES_PER_SOURCE) break;
  }

  // 2. Traverse relevant subdirectories (max depth 2, bounded for 2 GB RAM TV)
  if (rootDir.dirs.length > 0 && collected.length < MAX_HTTP_GAMES_PER_SOURCE) {
    let targetDirs = [];
    if (src.consoleId) {
      // Source is dedicated to this console: scan subfolders (e.g., per-game or alphabetical folders)
      targetDirs = rootDir.dirs.slice(0, MAX_HTTP_SUBDIRS);
    } else {
      // Multi-system root: enter only subfolders whose name matches this consoleId
      targetDirs = rootDir.dirs
        .filter((d) => inferConsoleFromName(d.name) === consoleId)
        .slice(0, MAX_HTTP_SUBDIRS);
    }

    let scannedSubdirs = 0;
    for (const sub of targetDirs) {
      if (scannedSubdirs >= MAX_HTTP_SUBDIRS || collected.length >= MAX_HTTP_GAMES_PER_SOURCE) break;
      scannedSubdirs++;
      const subListing = await listHttpDirectory(sub.url, src.id);
      if (!subListing.ok) continue;

      for (const f of subListing.files) {
        pushFile(f);
        if (collected.length >= MAX_HTTP_GAMES_PER_SOURCE) break;
      }

      // Depth 2: if a console subfolder itself contains per-game or region subfolders
      if (subListing.dirs.length > 0 && collected.length < MAX_HTTP_GAMES_PER_SOURCE) {
        for (const deep of subListing.dirs) {
          if (scannedSubdirs >= MAX_HTTP_SUBDIRS || collected.length >= MAX_HTTP_GAMES_PER_SOURCE) break;
          scannedSubdirs++;
          const deepListing = await listHttpDirectory(deep.url, src.id);
          if (!deepListing.ok) continue;
          for (const f of deepListing.files) {
            pushFile(f);
            if (collected.length >= MAX_HTTP_GAMES_PER_SOURCE) break;
          }
        }
      }
    }
  }

  const gamelist = await gamelistPromise;
  const games = [];

  for (const entry of collected) {
    const name = entry.name || "";
    const lower = name.toLowerCase();
    const gm = gamelist.get(lower);
    const title = gm?.name || name.replace(/\.[^/.]+$/, "");
    const boxUrl = gm?.image ? (gm.image.startsWith("http") ? gm.image : `${base}${gm.image.replace(/^\.\//, "")}`) : null;

    games.push({
      title,
      file: name,
      url: entry.url || `${base}${encodeURIComponent(name)}`,
      size: Number(entry.size || 0),
      boxUrl,
      snapUrl: null,
      synopsis: gm?.desc || "",
      developer: gm?.developer || "",
      _sourceId: src.id,
      _sourceLabel: src.name || "HTTP Index",
    });
  }

  return games;
}

async function fetchCustomWebDav(src, consoleId) {
  if (src.consoleId && src.consoleId !== consoleId) return [];
  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  if (!native || typeof native.fetchWebDavDir !== "function") return [];

  try {
    const res = await native.fetchWebDavDir({ sourceId: src.id, path: src.path || "" });
    if (!res || !res.ok || !Array.isArray(res.entries)) return [];

    const base = src.baseUrl.endsWith("/") ? src.baseUrl : `${src.baseUrl}/`;
    const gamelist = await fetchCustomGamelist(base, src.id);
    const games = [];

    for (const entry of res.entries) {
      if (!entry || entry.isDir) continue;
      const name = entry.name || "";
      if (!matchesConsoleExt(name, consoleId)) continue;

      const lower = name.toLowerCase();
      const gm = gamelist.get(lower);
      const title = gm?.name || name.replace(/\.[^/.]+$/, "");
      const downloadUrl = entry.url || `${base}${encodeURIComponent(name)}`;
      const boxUrl = gm?.image ? (gm.image.startsWith("http") ? gm.image : `${base}${gm.image.replace(/^\.\//, "")}`) : null;

      games.push({
        title,
        file: name,
        url: downloadUrl,
        size: Number(entry.size || 0),
        boxUrl,
        snapUrl: null,
        synopsis: gm?.desc || "",
        developer: gm?.developer || "",
        _sourceId: src.id,
        _sourceLabel: src.name || "WebDAV",
      });
    }

    return games;
  } catch {
    return [];
  }
}

/**
 * Dispatches to all enabled external and custom sources for a given consoleId.
 * Failure of any external source NEVER affects others (Promise.allSettled).
 */
export async function fetchGamesFromExternalSources(consoleId, onUpdate = null) {
  const config = await getRepoConfigSafe();
  const tasks = [];

  // Built-in external sources
  for (const src of BUILTIN_SOURCES) {
    if (src.id === "bundled") continue;
    if (consoleId === "psp" && !["ia-psp-cso", "ia-psp-psn"].includes(src.id)) continue;
    if (consoleId === "psx" && !["ia-ps1-rip-chd-ck", "ia-ps1-chd-public"].includes(src.id)) continue;
    if (config.enabledBuiltIns?.[src.id] === false) continue;
    if (Array.isArray(src.systems) && src.systems.includes(consoleId) && typeof src.fetchGames === "function") {
      tasks.push(src.fetchGames(consoleId));
    }
  }

  // Custom sources
  for (const custom of ["psp", "psx"].includes(consoleId) ? [] : config.customSources || []) {
    if (!custom || !custom.type || !custom.baseUrl) continue;
    if (custom.consoleId && custom.consoleId !== consoleId) continue;

    switch (custom.type) {
      case "repo_json":
        tasks.push(fetchCustomRepoJson(custom, consoleId));
        break;
      case "romm":
        tasks.push(fetchCustomRomm(custom, consoleId));
        break;
      case "http_autoindex":
        tasks.push(fetchCustomHttpAutoindex(custom, consoleId));
        break;
      case "webdav":
        tasks.push(fetchCustomWebDav(custom, consoleId));
        break;
      default:
        break;
    }
  }

  const partial = new Array(tasks.length);
  const results = await Promise.allSettled(tasks.map((task, index) =>
    Promise.resolve(task).then((value) => {
      partial[index] = Array.isArray(value) ? value.filter((g) => g && typeof g === "object") : [];
      if (typeof onUpdate === "function") {
        // Preserve configured source priority, independent of network completion order.
        try { onUpdate(partial.flatMap((items) => items || [])); } catch (_) { /* UI isolation */ }
      }
      return value;
    })
  ));
  const games = [];
  for (const r of results) {
    if (r.status === "fulfilled" && Array.isArray(r.value)) {
      for (const g of r.value) {
        if (g && typeof g === "object") games.push(g);
      }
    }
  }

  return games;
}

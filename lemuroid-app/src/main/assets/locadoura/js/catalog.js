/**
 * Multi-console catalog & Libretro artwork loader for Locadoura.
 * Supports bundled offline JSONs + external repositories & homebrew connectors.
 */

import {
  ALL_SYSTEMS,
  PUBLIC_ARCHIVE_SOURCES,
  isMameConsole,
  getSystemMeta,
  getRepoConfigSafe,
  fetchGamesFromExternalSources,
  nativeFetchJson,
} from "./sources.js";

const LIBRETRO_CDN_ROOT = "https://thumbnails.libretro.com/";
const LIBRETRO_GITHUB_ROOT = "https://raw.githubusercontent.com/libretro-thumbnails/";

let consolesCache = null;
let consolesPromise = null;

function getMaxCachedConsoles() {
  const isTv = typeof document !== "undefined" && document.documentElement?.dataset?.mode === "tv";
  const lowRam = typeof navigator !== "undefined" && typeof navigator.deviceMemory === "number" && navigator.deviceMemory <= 2;
  return isTv || lowRam ? 2 : 4;
}

function putWithEviction(cache, key, value) {
  if (cache.has(key)) cache.delete(key);
  cache.set(key, value);
  const maxCached = getMaxCachedConsoles();
  while (cache.size > maxCached) {
    const oldestKey = cache.keys().next().value;
    if (oldestKey === undefined) break;
    cache.delete(oldestKey);
  }
}

const consoleDataCache = new Map();
const consoleDataPromises = new Map();
const consolePartialData = new Map();
const consoleProgressListeners = new Map();
let catalogGeneration = 0;

function publishConsoleProgress(consoleId, bundle, generation) {
  if (generation !== catalogGeneration) return;
  putWithEviction(consolePartialData, consoleId, bundle);
  for (const cb of consoleProgressListeners.get(consoleId) || []) {
    try { cb(bundle); } catch (_) { /* A view cannot break catalog loading. */ }
  }
}

/** Emits available data before slow sources finish; the returned promise is the final bundle. */
export function loadConsoleGamesProgressive(consoleId, onUpdate) {
  if (typeof onUpdate !== "function") return loadConsoleGames(consoleId);
  const cached = consoleDataCache.get(consoleId) || consolePartialData.get(consoleId);
  let listeners = consoleProgressListeners.get(consoleId);
  if (!listeners) {
    listeners = new Set();
    consoleProgressListeners.set(consoleId, listeners);
  }
  listeners.add(onUpdate);
  if (cached) {
    try { onUpdate(cached); } catch (_) { /* UI isolation */ }
  }
  return loadConsoleGames(consoleId).finally(() => {
    listeners.delete(onUpdate);
    if (!listeners.size && consoleProgressListeners.get(consoleId) === listeners) {
      consoleProgressListeners.delete(consoleId);
    }
  });
}

const artCache = new Map();
const artPromises = new Map();

export function invalidateCatalogCache() {
  catalogGeneration += 1;
  consolesCache = null;
  consolesPromise = null;
  consoleDataCache.clear();
  consoleDataPromises.clear();
  consolePartialData.clear();
  consoleProgressListeners.clear();
  artCache.clear();
  artPromises.clear();
}

export function getAllSystemsCatalogMeta() {
  return ALL_SYSTEMS;
}

async function fetchJson(url) {
  const res = await fetch(url);
  if (!res.ok) {
    throw new Error(`HTTP ${res.status} ao carregar ${url}`);
  }
  return res.json();
}

function hydrateGames(fields, rows, consoleId) {
  if (!Array.isArray(rows) || !Array.isArray(fields)) return [];
  const count = rows.length;
  const result = new Array(count);
  const fLen = fields.length;
  const isMame = isMameConsole(consoleId);

  for (let i = 0; i < count; i++) {
    const row = rows[i];
    if (Array.isArray(row)) {
      const obj = {};
      for (let j = 0; j < fLen; j++) {
        obj[fields[j]] = row[j];
      }
      obj._key = isMame ? obj.rom : obj.file || obj.rom;
      obj._sourceId = "bundled";
      obj._sourceLabel = "Integrado";
      result[i] = obj;
    } else if (row && typeof row === "object") {
      result[i] = {
        ...row,
        _key: row._key || (isMame ? row.rom : row.file || row.rom),
        _sourceId: row._sourceId || "bundled",
        _sourceLabel: row._sourceLabel || "Integrado",
      };
    }
  }
  return result;
}

/**
 * Loads `data/consoles.json` (if bundled enabled) and merges with enabled systems from ALL_SYSTEMS.
 */
export async function loadConsoles() {
  if (consolesCache) return consolesCache;
  if (consolesPromise) return consolesPromise;

  const generation = catalogGeneration;
  consolesPromise = (async () => {
    try {
      const config = await getRepoConfigSafe();
      const isBundledEnabled = config.enabledBuiltIns?.bundled !== false;

      let bundledList = [];
      if (isBundledEnabled) {
        try {
          const data = await fetchJson("data/consoles.json");
          if (Array.isArray(data?.consoles)) {
            bundledList = data.consoles;
          }
        } catch {
          bundledList = [];
        }
      }

      const activeSystems = new Set();
      if (isBundledEnabled) {
        for (const c of bundledList) if (!["psp", "psx"].includes(c.id)) activeSystems.add(c.id);
      }

      // Check which systems are activated by external built-ins or custom sources
      const builtIns = config.enabledBuiltIns || {};
      if (builtIns["homebrew-hub"] !== false) {
        ["gb", "gbc", "gba", "nes"].forEach((s) => activeSystems.add(s));
      }
      if (builtIns["universal-db"] !== false) {
        ["nds", "3ds"].forEach((s) => activeSystems.add(s));
      }
      if (["ia-psp-cso", "ia-psp-psn"].some((id) => builtIns[id] !== false)) {
        activeSystems.add("psp");
      }
      if (builtIns["ia-ps1-rip-chd-ck"] !== false) activeSystems.add("psx");
      for (const source of PUBLIC_ARCHIVE_SOURCES) {
        if (builtIns[source.id] !== false) activeSystems.add(source.systemId);
      }
      if (builtIns["libretro-buildbot"] !== false) {
        ["nes", "snes", "gb", "gbc", "gba", "megadrive", "atari2600", "atari7800", "lynx", "pce", "dos"].forEach((s) =>
          activeSystems.add(s)
        );
      }
      if (builtIns["ia-exodos"] !== false || builtIns["ia-dos-shareware"] !== false || builtIns["freedos-games"] !== false || builtIns["pouet-dos"] === true) {
        activeSystems.add("dos");
      }

      for (const custom of config.customSources || []) {
        if (custom?.consoleId) {
          if (!["psp", "psx"].includes(custom.consoleId)) activeSystems.add(custom.consoleId);
        } else if (custom?.type) {
          // If custom source has no specific consoleId, keep existing systems or add ALL_SYSTEMS
          ALL_SYSTEMS.forEach((s) => { if (!["psp", "psx"].includes(s.id)) activeSystems.add(s.id); });
        }
      }

      // Merge consoles: preserve bundled entries with their count and totalSize,
      // and append newly enabled systems from ALL_SYSTEMS
      const result = [];
      const seenIds = new Set();

      for (const c of bundledList) {
        if (activeSystems.has(c.id)) {
          const sysMeta = getSystemMeta(c.id);
          result.push({
            ...c,
            archNote: c.archNote || sysMeta?.archNote,
            libretroCdnName: sysMeta?.libretroCdnName || c.libretroRepo?.replace(/_/g, " "),
          });
          seenIds.add(c.id);
        }
      }

      for (const sys of ALL_SYSTEMS) {
        if (activeSystems.has(sys.id) && !seenIds.has(sys.id)) {
          result.push({
            id: sys.id,
            name: sys.name,
            shortName: sys.shortName,
            count: 0,
            totalSize: 0,
            dataFile: null,
            isRemoteOnly: true,
            isMame: Boolean(sys.isMame),
            libretroRepo: sys.libretroRepo,
            libretroCdnName: sys.libretroCdnName,
            archNote: sys.archNote,
          });
          seenIds.add(sys.id);
        }
      }

      if (generation === catalogGeneration) consolesCache = result;
      return result;
    } finally {
      if (generation === catalogGeneration) consolesPromise = null;
    }
  })();

  return consolesPromise;
}

/**
 * Returns cached console metadata by id (or null if not yet loaded).
 */
export function getConsoleMeta(consoleId) {
  if (!consolesCache) return null;
  return consolesCache.find((c) => c.id === consoleId) || null;
}

/**
 * Loads and caches the game list for a given consoleId, merging bundled games
 * and enabled external / custom sources with stable deduplication.
 */
export async function loadConsoleGames(consoleId) {
  if (consoleDataCache.has(consoleId)) {
    return consoleDataCache.get(consoleId);
  }
  if (consoleDataPromises.has(consoleId)) {
    return consoleDataPromises.get(consoleId);
  }

  const generation = catalogGeneration;
  const promise = (async () => {
    try {
      const consoles = await loadConsoles();
      const meta = consoles.find((c) => c.id === consoleId) || getSystemMeta(consoleId) || null;
      const config = await getRepoConfigSafe();
      const isBundledEnabled = !["psp", "psx"].includes(consoleId) && config.enabledBuiltIns?.bundled !== false;

      let bundledGames = [];
      let baseUrl = "";
      let libretroRepo = (meta && meta.libretroRepo) || "";
      let fields = [];

      // 1. Load bundled data if enabled and available
      if (isBundledEnabled) {
        const dataFile =
          (meta && meta.dataFile) ||
          (isMameConsole(consoleId) && consoleId === "mame"
            ? "data/games.json"
            : `data/consoles/${consoleId}.json`);

        try {
          const raw = await fetchJson(dataFile);
          fields = Array.isArray(raw.fields) ? raw.fields : [];
          baseUrl = String(raw.baseUrl || "");
          libretroRepo = raw.libretroRepo || libretroRepo;
          bundledGames = hydrateGames(fields, raw.games, consoleId);
          // Download links remain valid if another console evicts the four-entry cache.
          for (const game of bundledGames) if (game) game._baseUrl = baseUrl;
        } catch {
          // No bundled file for this console (e.g. PSP, 3DS, DOS)
        }
      }

      const isMame = isMameConsole(consoleId);
      const preparedExternalGames = new WeakMap();
      function mergeGames(externalGames) {
        if (!externalGames || externalGames.length === 0) return bundledGames;
        const seenExternal = new Set();
        const added = [];
        for (let i = 0; i < externalGames.length; i++) {
          const eg = externalGames[i];
          if (!eg || typeof eg !== "object") continue;
          const k = isMame ? eg.rom || eg.file : eg.file || eg.rom || eg.title;
          const lowerK = k ? `${eg._sourceId || "external"}:${String(k).toLowerCase()}` : "";
          if (lowerK && seenExternal.has(lowerK)) continue;
          if (lowerK) seenExternal.add(lowerK);
          let prepared = preparedExternalGames.get(eg);
          if (!prepared) {
            prepared = {
              ...eg,
              _key: `${eg._sourceId || "external"}:${eg._key || k}`,
              // Persisted favorites retain their identity; focus distinguishes repository copies.
              _favoriteKey: eg._key || k,
              _sourceId: eg._sourceId || "external",
              _sourceLabel: eg._sourceLabel || "Externo",
              url: eg.url || "",
              boxUrl: eg.boxUrl || null,
              snapUrl: eg.snapUrl || null,
            };
            preparedExternalGames.set(eg, prepared);
          }
          added.push(prepared);
        }
        return added.length > 0 ? bundledGames.concat(added) : bundledGames;
      }

      const makeBundle = (games, loadingSources) => ({
        id: consoleId, meta, baseUrl, libretroRepo, fields, games, loadingSources,
      });
      // Local JSONs are ready now; remote connectors must not hold the first screen hostage.
      publishConsoleProgress(consoleId, makeBundle(bundledGames, true), generation);
      let externalGames = [];
      try {
        externalGames = await fetchGamesFromExternalSources(consoleId, (partial) => {
          publishConsoleProgress(consoleId, makeBundle(mergeGames(partial), true), generation);
        });
      } catch {
        externalGames = [];
      }
      const games = mergeGames(externalGames);

      if (meta && generation === catalogGeneration) {
        meta.count = games.length;
        meta._loaded = true;
      }

      const bundle = {
        id: consoleId,
        meta,
        baseUrl,
        libretroRepo,
        fields,
        games,
        loadingSources: false,
      };

      if (generation === catalogGeneration) {
        putWithEviction(consoleDataCache, consoleId, bundle);
        publishConsoleProgress(consoleId, bundle, generation);
        consolePartialData.delete(consoleId);
      }
      return bundle;
    } finally {
      if (generation === catalogGeneration) consoleDataPromises.delete(consoleId);
    }
  })();

  consoleDataPromises.set(consoleId, promise);
  return promise;
}

/**
 * Loads and caches the verified Libretro art index `data/art/<id>.json`.
 */
export async function loadConsoleArt(consoleId) {
  if (artCache.has(consoleId)) {
    return artCache.get(consoleId);
  }
  if (artPromises.has(consoleId)) {
    return artPromises.get(consoleId);
  }

  const generation = catalogGeneration;
  const promise = (async () => {
    try {
      const raw = await fetchJson(`data/art/${consoleId}.json`);
      const index = {
        id: consoleId,
        repo: raw.repo || "",
        entries: raw.entries || {},
      };
      if (generation === catalogGeneration) putWithEviction(artCache, consoleId, index);
      return index;
    } catch {
      const fallback = { id: consoleId, repo: "", entries: {} };
      if (generation === catalogGeneration) putWithEviction(artCache, consoleId, fallback);
      return fallback;
    } finally {
      if (generation === catalogGeneration) artPromises.delete(consoleId);
    }
  })();

  artPromises.set(consoleId, promise);
  return promise;
}

/**
 * Returns the unique game key for a game object within a console.
 */
export function getGameKey(consoleId, game) {
  if (!game) return "";
  if (game._key) return game._key;
  return isMameConsole(consoleId) ? String(game.rom || "") : String(game.file || game.rom || "");
}

/**
 * Builds the direct download URL for a game in a given console.
 */
export function getDownloadUrl(consoleId, game) {
  if (!game) return "";
  if (game.url && (game.url.startsWith("http://") || game.url.startsWith("https://"))) {
    return game.url;
  }
  const bundle = consoleDataCache.get(consoleId) || consolePartialData.get(consoleId);
  const baseUrl = game._baseUrl || (bundle ? bundle.baseUrl : "");
  if (isMameConsole(consoleId)) {
    return baseUrl + encodeURIComponent(`${game.rom}.zip`);
  }
  const pathParts = String(game.file || game.filename || "").split("/");
  return baseUrl + pathParts.map(encodeURIComponent).join("/");
}

/**
 * Resolves the true download target (URL, filename, sourceId),
 * handling lazy resolution of Internet Archive .zip files via /metadata/{id}.
 */
export async function resolveDownloadTarget(consoleId, game) {
  if (!game) return { url: "", filename: "", sourceId: "" };

  if (game.archiveIdentifier) {
    try {
      const metaUrl = `https://archive.org/metadata/${encodeURIComponent(game.archiveIdentifier)}`;
      const data = await nativeFetchJson(metaUrl, {
        sourceId: game._sourceId || "ia-dos-shareware",
        cacheTtlSec: 3600,
      });
      const files = Array.isArray(data?.files) ? data.files : [];
      // Filter valid zip files, ignoring metadata/derivative artifacts
      const validZips = files.filter((f) => {
        const name = String(f?.name || "").toLowerCase();
        return (
          name.endsWith(".zip") &&
          !name.endsWith("_meta.xml") &&
          !name.endsWith("_thumb.jpg") &&
          !name.endsWith("_archive.torrent") &&
          !name.endsWith("_files.xml")
        );
      });

      if (validZips.length > 0) {
        // Choose zip that matches identifier or largest zip
        let chosen = validZips.find((f) => f.name.toLowerCase() === `${game.archiveIdentifier.toLowerCase()}.zip`);
        if (!chosen) {
          validZips.sort((a, b) => Number(b.size || 0) - Number(a.size || 0));
          chosen = validZips[0];
        }
        const filename = chosen.name;
        const downloadUrl = `https://archive.org/download/${encodeURIComponent(game.archiveIdentifier)}/${encodeURIComponent(filename)}`;
        return {
          url: downloadUrl,
          filename,
          sourceId: game._sourceId || "ia-dos-shareware",
        };
      }
    } catch {
      // Fallback to direct archive URL
    }
  }

  const url = getDownloadUrl(consoleId, game);
  const filename = game.file
    ? String(game.file).split("/").pop()
    : game.rom
    ? `${game.rom}.zip`
    : "rom.zip";

  return {
    url,
    filename,
    sourceId: game._sourceId || "",
  };
}

/**
 * Builds verified Libretro Boxart & Snap URLs for a game using:
 * 1. Direct game.boxUrl / game.snapUrl if provided by external source
 * 2. Cached art index data/art/<id>.json + ALL_SYSTEMS:
 *    - Primary: thumbnails.libretro.com/<libretroCdnName>/Named_Boxarts/<name>.png
 *    - Fallback: raw.githubusercontent.com/libretro-thumbnails/<repo>/master/Named_Boxarts/<name>.png
 */
export function getArtUrls(consoleId, game) {
  const art = getWebArtUrls(consoleId, game);
  const nativeMedia = typeof window !== "undefined" &&
    (window.LemuroidLocadoraNative || window.__lemuroidNativeMedia === true);
  if (!nativeMedia || !game) return art;

  // Index entries are optional hints. The native resolver owns identification,
  // custom library covers, fallback ordering and the same image cache as Jogar.
  const endpoint = (kind, hint) => {
    const params = new URLSearchParams({
      system: String(consoleId || ""),
      file: String(game.file || game.rom || ""),
      title: String(game.title || ""),
    });
    if (game.docUri || game.docId) params.set("docUri", String(game.docUri || game.docId));
    if (game.treeUri) params.set("treeUri", String(game.treeUri));
    if (typeof hint === "string" && /^https?:\/\//i.test(hint) &&
        !/^https?:\/\/locadoura\.local(?:[/:]|$)/i.test(hint)) params.set("hint", hint);
    return `https://locadoura.local/__game_media/${kind}?${params}`;
  };
  return {
    ...art,
    hasEntry: true,
    boxUrl: endpoint("cover", art.boxUrl),
    snapUrl: endpoint("snap", art.snapUrl),
    titleUrl: endpoint("title", art.titleUrl),
    boxFallbackUrl: null,
    snapFallbackUrl: null,
    titleFallbackUrl: null,
  };
}

function getWebArtUrls(consoleId, game) {
  const extraScreenshots = Array.isArray(game?.screenshots) ? game.screenshots.filter(Boolean) : [];
  if (game && (game.boxUrl || game.snapUrl || game.titleUrl)) {
    return {
      indexLoaded: true,
      hasEntry: true,
      boxUrl: game.boxUrl || null,
      snapUrl: game.snapUrl || null,
      titleUrl: game.titleUrl || null,
      boxFallbackUrl: null,
      snapFallbackUrl: null,
      titleFallbackUrl: null,
      screenshots: extraScreenshots,
    };
  }

  const index = artCache.get(consoleId);
  const sysMeta = getSystemMeta(consoleId);
  const repo = (index && index.repo) || (sysMeta && sysMeta.libretroRepo) || "";
  const cdnName = (sysMeta && sysMeta.libretroCdnName) || repo.replace(/_/g, " ");

  if (!index || !index.entries || !repo || !game) {
    return {
      indexLoaded: Boolean(index),
      hasEntry: extraScreenshots.length > 0,
      boxUrl: null,
      snapUrl: null,
      titleUrl: null,
      boxFallbackUrl: null,
      snapFallbackUrl: null,
      titleFallbackUrl: null,
      screenshots: extraScreenshots,
    };
  }

  const key = isMameConsole(consoleId) ? game.rom : game.file;
  const val = Object.prototype.hasOwnProperty.call(index.entries, key)
    ? index.entries[key]
    : undefined;

  if (!val) {
    return {
      indexLoaded: true,
      hasEntry: extraScreenshots.length > 0,
      boxUrl: null,
      snapUrl: null,
      titleUrl: null,
      boxFallbackUrl: null,
      snapFallbackUrl: null,
      titleFallbackUrl: null,
      screenshots: extraScreenshots,
    };
  }

  let boxName = "";
  let snapName = "";
  let titleName = "";

  if (typeof val === "string") {
    boxName = val;
    snapName = val;
    titleName = val;
  } else if (Array.isArray(val)) {
    boxName = val[0] ? String(val[0]) : "";
    snapName = val[1] ? String(val[1]) : "";
    titleName = val[2] ? String(val[2]) : "";
  }

  const encCdn = encodeURIComponent(cdnName);
  const encRepo = encodeURIComponent(repo);

  const boxEnc = boxName ? encodeURIComponent(`${boxName}.png`) : "";
  const snapEnc = snapName
    ? encodeURIComponent(`${snapName}.png`)
    : titleName
    ? encodeURIComponent(`${titleName}.png`)
    : "";
  const titleEnc = titleName ? encodeURIComponent(`${titleName}.png`) : "";

  const boxUrl = boxEnc ? `${LIBRETRO_CDN_ROOT}${encCdn}/Named_Boxarts/${boxEnc}` : null;
  const boxFallbackUrl = boxEnc
    ? `${LIBRETRO_GITHUB_ROOT}${encRepo}/master/Named_Boxarts/${boxEnc}`
    : null;

  const snapSub = snapName ? "Named_Snaps" : titleName ? "Named_Titles" : "";
  const snapUrl = snapEnc && snapSub ? `${LIBRETRO_CDN_ROOT}${encCdn}/${snapSub}/${snapEnc}` : null;
  const snapFallbackUrl =
    snapEnc && snapSub ? `${LIBRETRO_GITHUB_ROOT}${encRepo}/master/${snapSub}/${snapEnc}` : null;

  const titleUrl =
    titleEnc && snapSub !== "Named_Titles"
      ? `${LIBRETRO_CDN_ROOT}${encCdn}/Named_Titles/${titleEnc}`
      : null;
  const titleFallbackUrl =
    titleEnc && snapSub !== "Named_Titles"
      ? `${LIBRETRO_GITHUB_ROOT}${encRepo}/master/Named_Titles/${titleEnc}`
      : null;

  return {
    indexLoaded: true,
    hasEntry: Boolean(boxUrl || snapUrl || titleUrl || extraScreenshots.length > 0),
    boxUrl,
    snapUrl,
    titleUrl,
    boxFallbackUrl,
    snapFallbackUrl,
    titleFallbackUrl,
    screenshots: extraScreenshots,
  };
}

/**
 * Formats byte count into human-readable string.
 */
export function formatBytes(bytes) {
  const num = Number(bytes);
  if (!Number.isFinite(num) || num <= 0) return "0 B";
  const units = ["B", "KB", "MB", "GB", "TB"];
  let idx = 0;
  let val = num;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val >= 100 || idx === 0 ? val.toFixed(0) : val.toFixed(1)} ${units[idx]}`;
}

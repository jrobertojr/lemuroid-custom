/**
 * Local ROM Library Sync & Identification Engine for Locadoura.
 *
 * Scans configured Android SAF folders on startup (and on demand) and matches
 * local files against catalog games using 3 strict tiers:
 *   1. Exact filename (e.g. "sf2.zip")
 *   2. Exact stem ignoring extension (e.g. "Super Mario World (U) [!].smc")
 *   3. Strict normalized base title for PT-BR translations / hacks / mods
 *      (e.g. "Chrono Trigger (PT-BR) [T+Por].sfc" -> "Chrono Trigger (USA).zip")
 */

import { getSettings } from "./state.js";
import { isMameConsole } from "./sources.js";

const BRACKET_TAG_RE = /\s*[\(\[][^\)\]]*[\)\]]/g;
const LEADING_NUM_RE = /^\d{4}\s*-\s*/;
const PUNCT_RE = /[:\-_'\.\!\?,/]+/g;
const MULTI_SPACE_RE = /\s+/g;
const MOD_MARKER_RE = /\b(pt[\s_-]?br|t[\+\-_ ]?(?:por|pt|br)|trad(?:uzid[oa]|u[cç][aã]o)?|hack|mod|dublado|v\d+(?:\.\d+)?)\b/i;
const TRAILING_MOD_TOKENS_RE = /(?:\s+(?:pt[\s_-]?br|ptbr|traduzido|traducao|tradução|dublado|hack|mod|br))+$/i;
const DISC_SUFFIX_RE = /\s+(?:CD|Disc|Disk)\s*\d+.*$/i;
const VERSION_SUFFIX_RE = /\s+v\d+(?:\.\d+)*$/i;
const TOKEN_NORMALIZATIONS = {
  ii: "2",
  iii: "3",
  iv: "4",
  vi: "6",
  vii: "7",
  viii: "8",
  ix: "9",
  bros: "brothers",
  vs: "versus",
};
const STOP_WORDS = new Set(["the", "and", "for", "of", "a", "an", "pt", "br", "unl", "hack", "remastered", "ultimate", "traduzido", "traducao", "dublado", "portugues", "espanhol", "ingles", "edition", "rev", "plus"]);


function getTokenList(rawName) {
  let s = stripExtension(rawName);
  s = s.replace(LEADING_NUM_RE, "");
  while (true) {
    const next = s.replace(BRACKET_TAG_RE, "").trim();
    if (next === s) break;
    s = next;
  }
  s = s.replace(DISC_SUFFIX_RE, "").replace(VERSION_SUFFIX_RE, "").trim();
  const base = normalizeBaseTitle(s);
  const out = [];
  for (const tok of base.split(" ")) {
    if (!tok) continue;
    const norm = TOKEN_NORMALIZATIONS[tok] || tok;
    if (STOP_WORDS.has(norm)) continue;
    if (norm.length >= 2 || /^\d+$/.test(norm)) {
      out.push(norm);
    }
  }
  return out;
}

function tokenizeStrict(rawName) {
  return getTokenList(rawName).join(" ");
}


let lastSyncAt = 0;
let lastTotalFiles = 0;
let isSyncing = false;
let activeSyncPromise = null;
let mutationSequence = 0;
const pendingFileMutations = new Map();
let lastSyncError = "";
let activeScanTriggersRescan = false;
let pendingTriggerRescan = false;
let consoleIndexes = new Map(); // consoleId -> FolderIndex
let defaultIndex = null;
const scopedDefaultIndexes = new WeakMap();
const syncListeners = new Set();
let libraryRevision = 0;
let lastNativeRevision = -1;
let localMatchCache = new WeakMap();
let unifiedViewCache = null;

function invalidateLocalMatches() {
  libraryRevision += 1;
  localMatchCache = new WeakMap();
  unifiedViewCache = null;
}

function stripExtension(filename) {
  const str = String(filename || "").trim();
  const dot = str.lastIndexOf(".");
  return dot > 0 ? str.slice(0, dot) : str;
}

export function normalizeBaseTitle(rawName) {
  let s = stripExtension(rawName);
  s = LEADING_NUM_RE.sub ? s : s.replace(LEADING_NUM_RE, "");

  // Remove all (...) and [...] tags iteratively
  while (true) {
    const next = s.replace(BRACKET_TAG_RE, "").trim();
    if (next === s) break;
    s = next;
  }

  s = s.replace(TRAILING_MOD_TOKENS_RE, "").trim();

  // Move trailing ", The" / ", A" / ", An" to front
  const lower = s.toLowerCase();
  for (const article of [", the", ", a", ", an"]) {
    if (lower.endsWith(article)) {
      const word = article.slice(2);
      s = `${word} ${s.slice(0, -article.length)}`;
      break;
    }
  }

  s = s
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/&/g, " and ")
    .replace(PUNCT_RE, " ")
    .replace(MULTI_SPACE_RE, " ")
    .trim();

  return s;
}

function buildFolderIndex(files) {
  const entries = new Map(); // physical document identity -> fileObj (names can collide)
  const exactNames = new Map(); // lower filename -> first matching fileObj
  const stems = new Map(); // lower stem -> fileObj
  const baseKeys = new Map(); // strict base title -> fileObj
  const tokenKeys = new Map(); // Lemuroid normalized token key -> fileObj

  for (const f of files || []) {
    if (!f || !f.name) continue;
    const lowerName = String(f.name).toLowerCase();
    const stem = stripExtension(lowerName);
    const isMod = MOD_MARKER_RE.test(f.name) || MOD_MARKER_RE.test(f.innerName || "");
    const entry = {
      ...f,
      name: f.name,
      innerName: f.innerName || "",
      size: Number(f.size || 0),
      isMod,
      docId: f.docId || f.uri || "",
      treeUri: f.treeUri || "",
    };

    if (entries.has(fileIdentity(entry))) continue;
    entries.set(fileIdentity(entry), entry);
    if (!exactNames.has(lowerName)) exactNames.set(lowerName, entry);
    if (!stems.has(stem)) stems.set(stem, entry);

    const bk = normalizeBaseTitle(f.name);
    if (bk && !baseKeys.has(bk)) baseKeys.set(bk, entry);

    const tk = tokenizeStrict(f.name);
    if (tk && !tokenKeys.has(tk)) tokenKeys.set(tk, entry);

    // Also index innerName from .zip files (e.g. "jogo1.zip" containing "Super Mario World (USA).sfc")
    if (f.innerName) {
      const innerLower = String(f.innerName).toLowerCase();
      const innerStem = stripExtension(innerLower);
      if (!stems.has(innerStem)) stems.set(innerStem, entry);
      const ibk = normalizeBaseTitle(f.innerName);
      if (ibk && !baseKeys.has(ibk)) baseKeys.set(ibk, entry);
      const itk = tokenizeStrict(f.innerName);
      if (itk && !tokenKeys.has(itk)) tokenKeys.set(itk, entry);
    }
  }

  return { entries, exactNames, stems, baseKeys, tokenKeys, count: entries.size };
}

function notifySyncListeners() {
  const snapshot = getSyncStatus();
  for (const cb of syncListeners) {
    try {
      cb(snapshot);
    } catch {
      // ignore listener errors
    }
  }
}

export function subscribeLibrarySync(cb) {
  if (typeof cb !== "function") return () => {};
  syncListeners.add(cb);
  return () => syncListeners.delete(cb);
}

export function getSyncStatus() {
  const hasNativeBridge = Boolean(
    typeof window !== "undefined" &&
      (window.__lemuroidGlobalRomUri || window.Capacitor?.Plugins?.LocadouraNative)
  );
  return {
    revision: libraryRevision,
    isSyncing,
    lastSyncAt,
    lastTotalFiles,
    error: lastSyncError,
    hasFolders: Boolean(
      hasNativeBridge ||
        getSettings().folderUris?.games ||
        Object.keys(getSettings().consoleFolderUris || {}).length > 0
    ),
  };
}

/**
 * Registers a newly downloaded file immediately in memory so UI updates without rescan.
 */
function fileIdentity(entry) {
  const document = String(entry.docId || entry.uri || "");
  return document ? `uri:${document}` : `name:${entry.treeUri || ""}:${String(entry.name || entry.localName || "").toLowerCase()}`;
}

function samePhysicalFile(entry, match) {
  const entryDoc = String(entry.docId || entry.uri || "");
  const matchDoc = String(match.docId || match.uri || "");
  if (matchDoc) return entryDoc === matchDoc;
  return String(entry.name).toLowerCase() === String(match.localName || match.name).toLowerCase() &&
    (!match.treeUri || entry.treeUri === match.treeUri);
}

function indexFingerprint() {
  const rows = [];
  const append = (consoleId, index) => {
    for (const entry of index?.entries.values() || []) {
      rows.push(JSON.stringify([consoleId, fileIdentity(entry), entry.name, entry.innerName || "",
        entry.size || 0, entry.treeUri || "", entry.title || "", entry.displayName || "",
        entry.customName || "", entry.gameId ?? null, entry.coverFrontUrl || "",
        entry.customCoverUri || "", entry.coverUrl || "", Boolean(entry.isMod)]));
    }
  };
  for (const [consoleId, index] of consoleIndexes) append(consoleId, index);
  append("__default__", defaultIndex);
  return rows.sort().join("\n");
}

function recountFiles() {
  const ids = new Set();
  for (const index of [...consoleIndexes.values(), defaultIndex]) {
    for (const entry of index?.entries.values() || []) ids.add(fileIdentity(entry));
  }
  lastTotalFiles = ids.size;
}

export function registerLocalFile(consoleId, filename, size = 0, docId = "", treeUri = "") {
  if (!consoleId || !filename) return;
  lastNativeRevision = -1;
  const mutation = { kind: "register", consoleId, filename, size, docId, treeUri, sequence: ++mutationSequence };
  pendingFileMutations.set(`${consoleId}:${fileIdentity({ name: filename, docId, treeUri })}`, mutation);
  addRegisteredFile(consoleId, filename, size, docId, treeUri);
  lastSyncAt = Date.now();
  invalidateLocalMatches();
  notifySyncListeners();
}

function addRegisteredFile(consoleId, filename, size, docId, treeUri) {
  const current = [...(consoleIndexes.get(consoleId)?.entries.values() || [])];
  const entry = {
    name: filename, size: Number(size || 0), isMod: MOD_MARKER_RE.test(filename),
    docId: docId || "", treeUri: treeUri || "",
  };
  const previous = current.find((value) => samePhysicalFile(value, { ...entry, localName: filename }));
  const remaining = current.filter((value) => !samePhysicalFile(value, { ...entry, localName: filename }));
  consoleIndexes.set(consoleId, buildFolderIndex([...remaining, { ...previous, ...entry }]));
  recountFiles();
}

function removeIndexedFile(consoleId, match) {
  for (const [cid, index] of consoleIndexes) {
    if (!match.docId && !match.uri && cid !== consoleId) continue;
    consoleIndexes.set(cid, buildFolderIndex([...index.entries.values()].filter((entry) => !samePhysicalFile(entry, match))));
  }
  if (defaultIndex) defaultIndex = buildFolderIndex([...defaultIndex.entries.values()].filter((entry) => !samePhysicalFile(entry, match)));
  recountFiles();
}

/** Shared scans serialize native results; registrations/deletions are replayed over each snapshot. */
export function syncLocalLibrary(options = {}) {
  if (activeSyncPromise) {
    if (options.triggerRescan && !activeScanTriggersRescan) pendingTriggerRescan = true;
    return activeSyncPromise;
  }
  let triggerRescan = Boolean(options.triggerRescan);
  activeScanTriggersRescan = triggerRescan;
  activeSyncPromise = Promise.resolve().then(async () => {
    do {
      triggerRescan = triggerRescan || pendingTriggerRescan;
      pendingTriggerRescan = false;
      activeScanTriggersRescan = triggerRescan;
      await runLocalLibraryScan({ triggerRescan });
      triggerRescan = pendingTriggerRescan;
    } while (triggerRescan);
    return getSyncStatus();
  }).finally(() => {
    activeSyncPromise = null;
    activeScanTriggersRescan = false;
  });
  return activeSyncPromise;
}

/**
 * Scans configured Android SAF folders via LocadouraNative.scanFolders().
 */
async function runLocalLibraryScan(options = {}) {
  const native = window.Capacitor?.Plugins?.LocadouraNative;
  const settings = getSettings();
  const consoleUris = settings.consoleFolderUris || {};
  const consolePaths = settings.consoleFolders || {};
  const defaultUri = settings.folderUris?.games || "";
  const defaultPath = settings.folders?.games || "";

  if (!native || typeof native.scanFolders !== "function") {
    return getSyncStatus();
  }

  const nativeGlobalUri =
    typeof window !== "undefined" ? String(window.__lemuroidGlobalRomUri || "") : "";
  const effectiveDefaultUri = defaultUri || nativeGlobalUri;

  const hasAny =
    Boolean(effectiveDefaultUri) ||
    Boolean(native) ||
    defaultPath.startsWith("/") ||
    Object.keys(consoleUris).length > 0 ||
    Object.keys(consolePaths).length > 0;

  if (!hasAny) {
    consoleIndexes = new Map();
    defaultIndex = null;
    lastTotalFiles = 0;
    lastSyncAt = Date.now();
    invalidateLocalMatches();
    notifySyncListeners();
    return getSyncStatus();
  }

  const scanStartedAtMutation = mutationSequence;
  const triggerRescan = Boolean(options && options.triggerRescan);
  const canSkipIfUnchanged = !triggerRescan && pendingFileMutations.size === 0 && lastNativeRevision > 0;
  let unchangedShortCircuit = false;
  isSyncing = true;
  lastSyncError = "";
  if (!canSkipIfUnchanged) {
    notifySyncListeners();
  }

  try {
    const scanOpts = {
      folders: consoleUris,
      folderPaths: consolePaths,
      defaultUri: effectiveDefaultUri,
      defaultPath,
      triggerRescan,
    };
    if (canSkipIfUnchanged) {
      scanOpts.knownRevision = lastNativeRevision;
    }
    const res = await native.scanFolders(scanOpts);

    if (res?.unchanged === true) {
      if (typeof res.revision === "number" && Number.isFinite(res.revision)) {
        lastNativeRevision = res.revision;
      }
      lastSyncAt = Date.now();
      unchangedShortCircuit = true;
      return getSyncStatus();
    }

    if (res?.folderPlan && typeof window !== "undefined") {
      window.__lemuroidFolderPlan = res.folderPlan;
    }

    if (!res || typeof res.filesByConsole !== "object" || res.filesByConsole === null ||
        Array.isArray(res.filesByConsole) || !Array.isArray(res.defaultFiles)) {
      throw new Error(res?.error || "Resposta de sincronização incompleta.");
    }
    const previousFingerprint = indexFingerprint();
    const previousIndexes = consoleIndexes;
    const previousDefaultIndex = defaultIndex;
    const lists = Object.entries(res.filesByConsole);
    if (lists.some(([, list]) => !Array.isArray(list))) throw new Error("Lista de arquivos inválida.");
    // Only an explicit complete snapshot can remove previously known documents.
    const complete = res.complete === true && !res.error;
    const nextMap = complete ? new Map() : new Map(consoleIndexes);
    for (const [cid, list] of lists) {
      const previous = complete ? [] : [...(nextMap.get(cid)?.entries.values() || [])];
      const merged = new Map(previous.map((entry) => [fileIdentity(entry), entry]));
      for (const entry of list) if (entry?.name) merged.set(fileIdentity(entry), entry);
      nextMap.set(cid, buildFolderIndex([...merged.values()]));
    }
    const defaultFiles = complete ? [] : [...(defaultIndex?.entries.values() || [])];
    const mergedDefault = new Map(defaultFiles.map((entry) => [fileIdentity(entry), entry]));
    for (const entry of res.defaultFiles) if (entry?.name) mergedDefault.set(fileIdentity(entry), entry);
    consoleIndexes = nextMap;
    defaultIndex = buildFolderIndex([...mergedDefault.values()]);
    // Mutations survive slow native DB indexing; they are retired only after a complete
    // scan started after the mutation acknowledges the physical file's final state.
    const scannedEntries = [...consoleIndexes.values(), defaultIndex].flatMap((index) => [...(index?.entries.values() || [])]);
    for (const [key, mutation] of [...pendingFileMutations].sort((a, b) => a[1].sequence - b[1].sequence)) {
      const match = mutation.kind === "register"
        ? { localName: mutation.filename, docId: mutation.docId, treeUri: mutation.treeUri }
        : mutation.match;
      const acknowledged = complete && mutation.sequence <= scanStartedAtMutation &&
        scannedEntries.some((entry) => samePhysicalFile(entry, match));
      if (complete && mutation.sequence <= scanStartedAtMutation &&
          (mutation.kind === "register" ? acknowledged : !acknowledged)) {
        pendingFileMutations.delete(key);
        continue;
      }
      if (mutation.kind === "register") addRegisteredFile(mutation.consoleId, mutation.filename, mutation.size, mutation.docId, mutation.treeUri);
      else removeIndexedFile(mutation.consoleId, mutation.match);
    }
    recountFiles();
    lastSyncError = String(res.error || (complete ? "" : "Sincronização parcial; arquivos anteriores preservados."));
    lastSyncAt = Date.now();
    if (complete && pendingFileMutations.size === 0 && typeof res.revision === "number" && Number.isFinite(res.revision)) {
      lastNativeRevision = res.revision;
    } else if (!complete) {
      lastNativeRevision = -1;
    }
    if (indexFingerprint() !== previousFingerprint) {
      invalidateLocalMatches();
    } else {
      // Polling the same Room snapshot must retain list identity, focus and warm caches.
      consoleIndexes = previousIndexes;
      defaultIndex = previousDefaultIndex;
    }
  } catch (error) {
    // Keep the previous index and local mutations on any incomplete/failed response.
    lastNativeRevision = -1;
    lastSyncError = error?.message || "Falha ao sincronizar a biblioteca.";
  } finally {
    isSyncing = false;
    if (!unchangedShortCircuit) {
      notifySyncListeners();
    }
  }

  return getSyncStatus();
}

if (typeof window !== "undefined") {
  window.__lemuroidSyncLibrary = syncLocalLibrary;
}

function lookupInIndex(idx, expectedFilename, expectedStem, baseTitleKey, tokenKey) {
  if (!idx) return null;

  const toResult = (entry, kind) => ({
    localName: entry.name,
    localSize: entry.size,
    kind,
    docId: entry.docId || "",
    treeUri: entry.treeUri || "",
  });

  if (expectedFilename) {
    const exact = idx.exactNames.get(expectedFilename);
    if (exact) return toResult(exact, exact.isMod ? "mod" : "exact");
  }

  if (expectedStem) {
    const byStem = idx.stems.get(expectedStem);
    if (byStem) return toResult(byStem, byStem.isMod ? "mod" : "extracted");
  }

  if (baseTitleKey) {
    const byBase = idx.baseKeys.get(baseTitleKey);
    if (byBase) return toResult(byBase, byBase.isMod ? "mod" : "variant");
  }

  if (tokenKey && idx.tokenKeys) {
    const byTok = idx.tokenKeys.get(tokenKey);
    if (byTok) return toResult(byTok, byTok.isMod ? "mod" : "variant");
  }

  return null;
}

/**
 * Checks whether a catalog game is already downloaded locally.
 * Returns null or { localName, localSize, kind: "exact" | "extracted" | "variant" | "mod" }.
 */
export function matchLocalRom(consoleId, game) {
  if (!game || typeof game !== "object") return null;
  let byConsole = localMatchCache.get(game);
  if (byConsole?.has(consoleId)) return byConsole.get(consoleId);
  const match = findLocalRom(consoleId, game);
  if (!byConsole) {
    byConsole = new Map();
    localMatchCache.set(game, byConsole);
  }
  byConsole.set(consoleId, match);
  return match;
}

function findLocalRom(consoleId, game) {
  if (!game) return null;
  const cIdx = consoleIndexes.get(consoleId);
  if (!cIdx && !defaultIndex) return null;
  // A shared folder can contain the same title on several consoles. Build each
  // inferred platform index once, rather than treating every default document as
  // a download for every system (or rebuilding an index for every visible card).
  let scopedDefault = null;
  if (defaultIndex) {
    let byConsole = scopedDefaultIndexes.get(defaultIndex);
    if (!byConsole) {
      byConsole = new Map();
      scopedDefaultIndexes.set(defaultIndex, byConsole);
    }
    if (!byConsole.has(consoleId)) {
      const files = [...defaultIndex.entries.values()].filter((entry) =>
        (entry.consoleId || guessConsoleByExt(entry.innerName || entry.name)) === consoleId);
      byConsole.set(consoleId, buildFolderIndex(files));
    }
    scopedDefault = byConsole.get(consoleId);
  }

  const rawFile = game.file
    ? String(game.file).split("/").pop()
    : game.rom
    ? `${game.rom}.zip`
    : "";
  const expectedFilename = rawFile.toLowerCase();
  const expectedStem = stripExtension(expectedFilename);

  // For MAME / Arcade, do NOT match by generic base title across unrelated games unless stem matches;
  // for consoles, match by strict normalized base title & Lemuroid token key.
  const baseTitleKey = isMameConsole(consoleId) ? "" : normalizeBaseTitle(game.title || expectedStem);
  const tokenKey = isMameConsole(consoleId) ? "" : tokenizeStrict(game.title || expectedStem);

  return (
    lookupInIndex(cIdx, expectedFilename, expectedStem, baseTitleKey, tokenKey) ||
    lookupInIndex(scopedDefault, expectedFilename, expectedStem, baseTitleKey, tokenKey)
  );
}

const EXT_TO_CONSOLE = {
  sfc: "snes",
  smc: "snes",
  nes: "nes",
  gba: "gba",
  gbc: "gbc",
  gb: "gb",
  n64: "n64",
  z64: "n64",
  v64: "n64",
  md: "megadrive",
  gen: "megadrive",
  sms: "mastersystem",
  gg: "gg",
  a26: "atari2600",
  a78: "atari7800",
  lnx: "lynx",
  nds: "nds",
  "3ds": "3ds",
  "3dsx": "3ds",
  cci: "3ds",
  psx: "psx",
  chd: "psx",
  cue: "psx",
  iso: "psp",
  cso: "psp",
  pbp: "psp",
  pce: "pce",
  ngp: "ngp",
  ngc: "ngc",
  ws: "ws",
  wsc: "wsc",
  dosz: "dos",
};

function guessConsoleByExt(filename) {
  const dot = String(filename || "").lastIndexOf(".");
  if (dot < 0) return null;
  const ext = filename.slice(dot + 1).toLowerCase();
  return EXT_TO_CONSOLE[ext] || null;
}

/**
 * Builds a unified library across all consoles that have local files.
 * Returns { items: [{ consoleId, consoleName, game, match }], totalCount }.
 */
export async function getUnifiedLibrary(consolesList, _loadGamesFn, _loadArtFn) {
  const labelsKey = JSON.stringify((consolesList || []).map(({ id, name, shortName }) => [id, name, shortName]));
  if (unifiedViewCache?.revision === libraryRevision && unifiedViewCache.labelsKey === labelsKey) {
    if (unifiedViewCache.value.error !== lastSyncError) {
      unifiedViewCache.value = { ...unifiedViewCache.value, error: lastSyncError };
    }
    return unifiedViewCache.value;
  }
  // Biblioteca is a view of local documents, never a remote catalogue query. The
  // native indexed records carry Jogar's title/cover when available.
  const consoles = new Map((consolesList || []).map((console) => [console.id, console]));
  const items = [];
  const seen = new Set();
  const add = (consoleId, entry) => {
    const id = fileIdentity(entry);
    if (seen.has(id)) return;
    seen.add(id);
    const console = consoles.get(consoleId);
    const title = entry.displayName || entry.customName || entry.title || stripExtension(entry.name);
    items.push({
      consoleId, consoleName: console?.shortName || console?.name || consoleId,
      isUnmatched: !entry.title && !entry.displayName,
      game: {
        title, file: entry.name, size: entry.size, gameId: entry.gameId,
        docUri: entry.docId || entry.uri || "", treeUri: entry.treeUri || "",
        boxUrl: entry.customCoverUri || entry.coverFrontUrl || entry.coverUrl || "",
      },
      match: {
        localName: entry.name, localSize: entry.size, kind: entry.isMod ? "mod" : "local",
        docId: entry.docId || entry.uri || "", treeUri: entry.treeUri || "",
      },
    });
  };
  for (const [consoleId, index] of consoleIndexes) {
    for (const entry of index.entries.values()) add(consoleId, entry);
  }
  for (const entry of defaultIndex?.entries.values() || []) add(guessConsoleByExt(entry.name) || "local", entry);
  const value = { items, totalCount: items.length, revision: libraryRevision, error: lastSyncError };
  unifiedViewCache = { revision: libraryRevision, labelsKey, value };
  return value;
}

/**
 * Deletes a downloaded ROM file from the device and removes it from the in-memory index.
 */
export async function deleteLocalRom(consoleId, match) {
  if (!match || !match.localName) return false;
  const native = window.Capacitor?.Plugins?.LocadouraNative;
  if (!native || typeof native.deleteLocalFile !== "function") {
    return false;
  }

  const settings = getSettings();
  const treeUri =
    match.treeUri ||
    settings.consoleFolderUris?.[consoleId] ||
    settings.folderUris?.games ||
    "";

  if (!match.docId) {
    const candidates = [...(consoleIndexes.get(consoleId)?.entries.values() || []), ...(defaultIndex?.entries.values() || [])]
      .filter((entry) => samePhysicalFile(entry, match));
    if (new Set(candidates.map(fileIdentity)).size > 1) return false;
  }
  const res = await native.deleteLocalFile({
    docId: match.docId || "",
    treeUri,
    filename: match.localName,
  });

  if (!res?.deleted) return false;

  lastNativeRevision = -1;
  pendingFileMutations.set(`${consoleId}:${fileIdentity({ name: match.localName, ...match })}`, {
    kind: "delete", consoleId, match: { ...match }, sequence: ++mutationSequence,
  });
  removeIndexedFile(consoleId, match);
  invalidateLocalMatches();
  notifySyncListeners();
  return true;
}

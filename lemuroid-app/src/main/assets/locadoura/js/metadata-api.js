/**
 * Enriched Game Metadata & Hash Verification Engine for Locadoura.
 *
 * Integrates with LocadouraNative.fetchGameMetadata & LocadouraNative.hashLocalFile,
 * with bounded TTL/singleflight caching. Android delegates all fallbacks to Jogar;
 * standalone browser previews retain lightweight Wikipedia fallback (PT->EN).
 */

const MAX_LRU_ENTRIES = 60;
const SUCCESS_TTL_MS = 5 * 60 * 1000;
const MISS_TTL_MS = 15 * 1000;
const NATIVE_TIMEOUT_MS = 30 * 1000;
const metadataLruCache = new Map();
const pendingMetadata = new Map();

function putLru(key, value) {
  if (!key || value?.cancelled || value?.timedOut) return;
  metadataLruCache.delete(key);
  metadataLruCache.set(key, { value, expires: Date.now() + (value?.ok ? SUCCESS_TTL_MS : MISS_TTL_MS) });
  while (metadataLruCache.size > MAX_LRU_ENTRIES) {
    metadataLruCache.delete(metadataLruCache.keys().next().value);
  }
}

function nativePlugin() {
  return typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
}

function nativeExpected() {
  return typeof window !== "undefined" && Boolean(window.LemuroidLocadoraNative || window.__lemuroidNativeMedia === true);
}

// Unknown identity stays unknown: never send a filename, boolean or an
// incomplete hash as evidence of a ROM match.
export function normalizeRomHashes(value) {
  const hashes = {};
  if (!value || typeof value !== "object" || Array.isArray(value)) return hashes;
  for (const [name, length] of [["crc32", 8], ["md5", 32], ["sha1", 40]]) {
    const hash = typeof value[name] === "string" ? value[name].trim() : "";
    if (hash.length === length && /^[a-f0-9]+$/i.test(hash)) hashes[name] = hash.toLowerCase();
  }
  return hashes;
}

function errorResult(error) {
  const message = String(error?.message || error?.error || error || "Falha ao consultar metadados");
  const code = String(error?.code || error?.name || "");
  const cancelled = error?.cancelled === true || /cancel|abort/i.test(code + " " + message);
  const timedOut = error?.timedOut === true || /timeout|timed?\s*out|tempo.*esgot/i.test(code + " " + message);
  return { ok: false, error: message, ...(cancelled ? { cancelled: true } : {}), ...(timedOut ? { timedOut: true } : {}) };
}

async function withNativeTimeout(request) {
  let timer;
  try {
    return await Promise.race([
      request,
      new Promise((_, reject) => {
        timer = setTimeout(() => reject({ code: "Timeout", message: "Tempo de consulta esgotado", timedOut: true }), NATIVE_TIMEOUT_MS);
      }),
    ]);
  } finally {
    clearTimeout(timer);
  }
}

function cleanTitleForSearch(rawTitle) {
  let s = String(rawTitle || "").trim();
  // Strip bracketed tags (USA), [!], [T+Por], etc.
  s = s.replace(/\s*[\(\[][^\)\]]*[\)\]]/g, "").trim();
  // Strip version suffixes (v1.0, etc.)
  s = s.replace(/\s+v\d+(?:\.\d+)*$/i, "").trim();
  // Move trailing articles ", The" -> "The "
  const lower = s.toLowerCase();
  for (const art of [", the", ", a", ", an"]) {
    if (lower.endsWith(art)) {
      s = `${art.slice(2)} ${s.slice(0, -art.length)}`;
      break;
    }
  }
  return s.trim();
}

function normalizeTitleTokens(str) {
  return String(str || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim()
    .split(/\s+/)
    .filter((t) => t.length > 1 || /^\d+$/.test(t));
}

function isWikipediaTitleMatch(queryTitle, wikiTitle) {
  const qTokens = normalizeTitleTokens(queryTitle);
  const wTokens = new Set(normalizeTitleTokens(wikiTitle));
  if (qTokens.length === 0 || wTokens.size === 0) return false;

  let matched = 0;
  for (const t of qTokens) {
    if (wTokens.has(t)) matched++;
  }
  // Require at least 50% of query tokens or full match for short titles
  return matched >= Math.ceil(qTokens.length * 0.5);
}

async function fetchWikipediaSummary(title) {
  const clean = cleanTitleForSearch(title);
  if (!clean || clean.length < 2) return null;

  // Try Portuguese Wikipedia first
  try {
    const ptUrl = `https://pt.wikipedia.org/api/rest_v1/page/summary/${encodeURIComponent(clean)}`;
    const ptRes = await fetch(ptUrl);
    if (ptRes.ok) {
      const data = await ptRes.json();
      if (
        data &&
        data.type !== "disambiguation" &&
        data.extract &&
        isWikipediaTitleMatch(clean, data.title)
      ) {
        return {
          ok: true,
          synopsis: data.extract,
          synopsisLang: "pt",
          synopsisSource: "Wikipedia (PT)",
          heroUrl: data.originalimage?.source || data.thumbnail?.source || null,
        };
      }
    }
  } catch {
    // Ignore and fallback to English
  }

  // Fallback to English Wikipedia
  try {
    const enUrl = `https://en.wikipedia.org/api/rest_v1/page/summary/${encodeURIComponent(clean)}`;
    const enRes = await fetch(enUrl);
    if (enRes.ok) {
      const data = await enRes.json();
      if (
        data &&
        data.type !== "disambiguation" &&
        data.extract &&
        isWikipediaTitleMatch(clean, data.title)
      ) {
        return {
          ok: true,
          synopsis: data.extract,
          synopsisLang: "en",
          synopsisSource: "Wikipedia (EN)",
          heroUrl: data.originalimage?.source || data.thumbnail?.source || null,
        };
      }
    }
  } catch {
    // Ignore
  }

  return null;
}

/**
 * Fetches enriched metadata (synopsis, dev, publisher, year, genres, heroes)
 * for a game modal or hero banner.
 */
export async function fetchEnrichedMetadata(consoleId, game, localMatch) {
  if (!game) return { ok: false, error: "Jogo não informado" };
  const native = nativePlugin();
  const useNative = nativeExpected() || typeof native?.fetchGameMetadata === "function";
  const hash = normalizeRomHashes(localMatch?.hash || localMatch || game.hash);
  const request = {
    consoleId,
    title: game.title || "",
    rom: game.rom || "",
    file: game.file || "",
    hash,
    docUri: localMatch?.docId || localMatch?.docUri || game.docUri || game.docId || "",
    treeUri: localMatch?.treeUri || game.treeUri || "",
  };
  const cacheKey = JSON.stringify([useNative ? "native" : "web", consoleId, request.file,
    request.rom, request.title, hash, request.docUri, request.treeUri]);
  const cached = metadataLruCache.get(cacheKey);
  if (cached && cached.expires > Date.now()) {
    metadataLruCache.delete(cacheKey);
    metadataLruCache.set(cacheKey, cached);
    return cached.value;
  }
  metadataLruCache.delete(cacheKey);
  if (pendingMetadata.has(cacheKey)) return pendingMetadata.get(cacheKey);

  const pending = (async () => {
    if (useNative) {
      // A failed/closed Android bridge must not launch a second independent
      // Wikipedia pipeline. The shared native service owns all fallbacks.
      if (typeof native?.fetchGameMetadata !== "function") {
        return { ok: false, error: "Ponte nativa de metadados indisponível", cancelled: true };
      }
      try {
        const res = await withNativeTimeout(native.fetchGameMetadata(request));
        if (!res?.ok) return errorResult(res || "Nenhum metadado adicional encontrado");
        return {
          ...res,
          ok: true,
          synopsis: res.synopsis || game.synopsis || "",
          synopsisSource: res.synopsisSource || "",
          synopsisLang: res.synopsisLang || "",
          year: res.year || game.year,
          genre: res.genre || game.genre,
          developer: res.developer || game.developer,
          publisher: res.publisher || game.publisher,
          players: res.players || game.players,
          rating: res.rating || game.rating,
          coverUrl: res.coverUrl || null,
          snapUrl: res.snapUrl || null,
          titleUrl: res.titleUrl || null,
          heroUrl: res.heroUrl || null,
          logoUrl: res.logoUrl || null,
          hashMatch: res.hashMatch?.matched === true,
        };
      } catch (error) {
        return errorResult(error);
      }
    }
    // Standalone browser preview has no Android metadata service.
    if (game.synopsis) {
      return { ok: true, synopsis: game.synopsis, synopsisSource: "Catálogo", synopsisLang: "pt",
        year: game.year, developer: game.developer, genre: game.genre };
    }
    const wiki = await fetchWikipediaSummary(game.title);
    return wiki ? { ...wiki, year: game.year, developer: game.developer, genre: game.genre }
      : { ok: false, error: "Nenhum metadado adicional encontrado" };
  })();
  pendingMetadata.set(cacheKey, pending);
  while (pendingMetadata.size > MAX_LRU_ENTRIES) pendingMetadata.delete(pendingMetadata.keys().next().value);
  try {
    const result = await pending;
    putLru(cacheKey, result);
    return result;
  } finally {
    if (pendingMetadata.get(cacheKey) === pending) pendingMetadata.delete(cacheKey);
  }
}

/**
 * Computes hashes for a local file and verifies against Hasheous/database.
 */
export async function verifyLocalRomHash(consoleId, localMatch) {
  if (!localMatch) {
    return { ok: false, error: "Arquivo local não especificado" };
  }

  const native = nativePlugin();
  if (!native || typeof native.hashLocalFile !== "function") {
    return { ok: false, error: "Ponte nativa de hash (LocadouraNative.hashLocalFile) indisponível" };
  }

  try {
    const hashRes = await native.hashLocalFile({
      docUri: localMatch.docId || localMatch.docUri || "",
      treeUri: localMatch.treeUri || "",
      filename: localMatch.localName || localMatch.name || "",
    });

    if (!hashRes || !hashRes.ok) {
      return { ok: false, error: hashRes?.error || "Falha ao calcular hash do arquivo" };
    }

    let metaRes = null;
    if (typeof native.fetchGameMetadata === "function") {
      try {
        metaRes = await withNativeTimeout(native.fetchGameMetadata({
          consoleId,
          title: localMatch.localName || localMatch.name || "",
          file: localMatch.localName || localMatch.name || "",
          hash: normalizeRomHashes(hashRes),
        }));
      } catch {
        // ignore
      }
    }

    return {
      ok: true,
      size: Number(hashRes.size || 0),
      crc32: hashRes.crc32 || "",
      md5: hashRes.md5 || "",
      sha1: hashRes.sha1 || "",
      hashMatch: metaRes?.hashMatch?.matched === true,
      metadata: metaRes,
    };
  } catch (err) {
    return { ok: false, error: err?.message || "Erro no cálculo de hash" };
  }
}

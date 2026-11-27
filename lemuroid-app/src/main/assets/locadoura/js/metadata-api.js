/**
 * Enriched Game Metadata & Hash Verification Engine for Locadoura.
 *
 * Integrates with LocadouraNative.fetchGameMetadata & LocadouraNative.hashLocalFile,
 * with LRU memory caching (max 60 entries) and lightweight Wikipedia fallback (PT->EN).
 */

const MAX_LRU_ENTRIES = 60;
const metadataLruCache = new Map();

function putLru(key, value) {
  if (!key) return;
  if (metadataLruCache.has(key)) metadataLruCache.delete(key);
  metadataLruCache.set(key, value);
  while (metadataLruCache.size > MAX_LRU_ENTRIES) {
    const oldest = metadataLruCache.keys().next().value;
    if (oldest === undefined) break;
    metadataLruCache.delete(oldest);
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

  const cacheKey = `${consoleId}:${game.title || game.file || game.rom || ""}`;
  if (metadataLruCache.has(cacheKey)) {
    return metadataLruCache.get(cacheKey);
  }

  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
  if (native && typeof native.fetchGameMetadata === "function") {
    try {
      const res = await native.fetchGameMetadata({
        consoleId,
        title: game.title || "",
        rom: game.rom || "",
        file: game.file || "",
        hash: localMatch?.sha1 || localMatch?.md5 || localMatch?.crc32 || "",
      });
      if (res && res.ok) {
        const enriched = {
          ok: true,
          synopsis: res.synopsis || game.synopsis || "",
          synopsisSource: res.synopsisSource || "Lemuroid/Hasheous",
          synopsisLang: res.synopsisLang || "pt",
          year: res.year || game.year,
          genre: res.genre || game.genre,
          developer: res.developer || game.developer,
          publisher: res.publisher || game.publisher,
          players: res.players || game.players,
          rating: res.rating || game.rating,
          heroUrl: res.heroUrl || null,
          logoUrl: res.logoUrl || null,
          hashMatch: Boolean(res.hashMatch),
        };
        putLru(cacheKey, enriched);
        return enriched;
      }
    } catch {
      // Fallback below
    }
  }

  // Web / Node / Offline fallback
  if (game.synopsis) {
    const existing = {
      ok: true,
      synopsis: game.synopsis,
      synopsisSource: "Catálogo",
      synopsisLang: "pt",
      year: game.year,
      developer: game.developer,
      genre: game.genre,
    };
    putLru(cacheKey, existing);
    return existing;
  }

  const wiki = await fetchWikipediaSummary(game.title);
  if (wiki) {
    const enriched = {
      ...wiki,
      year: game.year,
      developer: game.developer,
      genre: game.genre,
    };
    putLru(cacheKey, enriched);
    return enriched;
  }

  const fallback = { ok: false, error: "Nenhum metadado adicional encontrado" };
  putLru(cacheKey, fallback);
  return fallback;
}

/**
 * Computes hashes for a local file and verifies against Hasheous/database.
 */
export async function verifyLocalRomHash(consoleId, localMatch) {
  if (!localMatch) {
    return { ok: false, error: "Arquivo local não especificado" };
  }

  const native = typeof window !== "undefined" ? window.Capacitor?.Plugins?.LocadouraNative : null;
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
        metaRes = await native.fetchGameMetadata({
          consoleId,
          title: localMatch.localName,
          hash: hashRes.sha1 || hashRes.md5 || hashRes.crc32,
        });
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
      hashMatch: Boolean(metaRes?.hashMatch || (metaRes && metaRes.ok)),
      metadata: metaRes,
    };
  } catch (err) {
    return { ok: false, error: err?.message || "Erro no cálculo de hash" };
  }
}

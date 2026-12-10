import { getRepositoryFilter, setRepositoryFilter, getRepositoryOptions, matchesRepository } from "./repository-filter.js";
/**
 * Main Orchestrator for Locadoura.
 * Bootstraps state, themes, sound, catalog, sidebar, mobile/TV views,
 * gamepad + D-Pad focus engine, search modal, game detail modal, and toasts.
 */

import {
  getSettings,
  updateSetting,
  subscribeSettings,
  applyThemeAndMode,
  resolveEffectiveMode,
  isFavorite,
  toggleFavorite,
  reloadSettingsFromStorage,
} from "./state.js";
import {
  loadConsoles,
  loadConsoleGames,
  loadConsoleGamesProgressive,
  loadConsoleArt,
  getGameKey,
  getDownloadUrl,
  getArtUrls,
  formatBytes,
  invalidateCatalogCache,
} from "./catalog.js";
import { fetchEnrichedMetadata, verifyLocalRomHash } from "./metadata-api.js";
import { initStorageStatus, refreshStorageStatus, setStorageConsole } from "./storage-status.js";
import {
  syncLocalLibrary,
  subscribeLibrarySync,
  matchLocalRom,
  getUnifiedLibrary,
  deleteLocalRom,
} from "./library-sync.js";
import {
  initDownloadQueueBridge,
  enqueueDownload,
  getDownloadQueue,
  getActiveDownloadCount,
  cancelDownloadItem,
  clearCompletedDownloads,
  subscribeDownloadQueue,
} from "./download-queue.js";
import {
  playMove,
  playConfirm,
  playBack,
  playSwitch,
  playError,
} from "./sound.js";
import {
  startInputLoop,
  onGamepadConnectionChange,
  getConnectedGamepads,
  getButtonLabels,
  triggerRumble,
} from "./gamepad.js";
import {
  move as focusMove,
  refreshFocus,
  focusFirst,
  focusElement,
  getCurrentFocused,
  clearFocus,
} from "./focus-engine.js";
import {
  initSidebar,
  openSidebar,
  closeSidebar,
  isSidebarOpen,
  cycleSidebarTab,
} from "./sidebar.js";
import {
  initMobileView,
  setMobileData,
  renderMobileGames,
  refreshMobileCatalog,
  invalidateMobileLibrary,
  trimMobileThumbnails,
} from "./views-mobile.js";
import {
  initTvView,
  setTvData,
  renderTvPrompts,
  renderTvGameGrid,
  updateTvGamepadIndicator,
  cycleTvConsole,
  trimTvThumbnails,
} from "./views-tv.js";

let consoles = [];
let currentConsoleId = "snes";
let currentGames = [];
let currentEffectiveMode = "mobile";
let lastLayerDismissedAt = -Infinity;

let searchModalRegion = "all";
let searchModalSource = "all";
let searchModalResults = [];
let activeGameModal = null;
let activeModalPhotos = [];
let activeModalPhotoIndex = 0;
let photoZoomReturnFocus = null;
let rightStickVelocity = 0;
let rightStickRafId = null;
let rightStickLastTs = 0;
const RIGHT_STICK_SCROLL_PX_PER_SEC = 520;

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

export async function downloadGame(consoleId, game) {
  if (game?._downloadBlockedReason) { showToast(game._downloadBlockedReason, 6000); return null; }
  return enqueueDownload(consoleId, game, { onToast: showToast });
}

export function showToast(message, durationMs = 3000) {
  const container = document.getElementById("toast-container");
  if (!container || !message) return;

  const toast = document.createElement("div");
  toast.className = "toast";
  toast.textContent = message;
  container.appendChild(toast);

  setTimeout(() => {
    toast.style.opacity = "0";
    toast.style.transition = "opacity 0.2s ease";
    setTimeout(() => toast.remove(), 220);
  }, durationMs);
}

function syncAppMode(settings = getSettings()) {
  applyThemeAndMode(settings);
  const nextMode = resolveEffectiveMode(settings.mode);
  const appEl = document.getElementById("app");
  if (appEl) {
    appEl.dataset.mode = nextMode;
  }

  const changed = nextMode !== currentEffectiveMode;
  currentEffectiveMode = nextMode;

  if (changed) {
    if (nextMode === "tv") {
      refreshFocus({ silent: true });
    } else {
      clearFocus();
    }
  }
}

let consoleLoadSequence = 0;

function showCatalogSourceStatus(loading) {
  for (const [id, anchorId] of [["mobile-catalog-sources", "mobile-result-count"], ["tv-catalog-sources", "tv-shelf-count"]]) {
    let status = document.getElementById(id);
    const anchor = document.getElementById(anchorId);
    if (!status && anchor?.parentElement) {
      status = document.createElement("span");
      status.id = id;
      status.className = "catalog-source-status";
      status.setAttribute("role", "status");
      anchor.parentElement.appendChild(status);
    }
    if (status) status.textContent = loading ? "Consultando fontes online…" : "";
  }
}

async function selectConsole(consoleId) {
  const loadSequence = ++consoleLoadSequence;
  currentConsoleId = consoleId;
  currentGames = [];
  setStorageConsole(consoleId);
  setMobileData({ consoles, consoleId, games: [], loading: true });
  setTvData({ consoles, consoleId, games: [], loading: true });

  showCatalogSourceStatus(true);
  let received = false;
  let focusedInitialGames = false;
  let releaseInitial;
  const initialReady = new Promise((resolve) => { releaseInitial = resolve; });
  const applyBundle = (bundle) => {
    if (loadSequence !== consoleLoadSequence) { releaseInitial(); return; }
    received = true;
    currentGames = Array.isArray(bundle?.games) ? bundle.games : [];
    const loading = !currentGames.length && Boolean(bundle?.loadingSources);
    setMobileData({ consoles, consoleId, games: currentGames, loading });
    setTvData({ consoles, consoleId, games: currentGames, loading });
    showCatalogSourceStatus(Boolean(bundle?.loadingSources));
    if (!focusedInitialGames && currentGames.length && currentEffectiveMode === "tv" && !isSidebarOpen() && !isAnyModalOpen()) {
      focusedInitialGames = true;
      focusFirst(document.getElementById("tv-game-grid"), { silent: true });
    }
    releaseInitial();
  };
  // Artwork enriches available cards independently; online sources never block the shell.
  loadConsoleArt(consoleId).then(() => {
    if (loadSequence !== consoleLoadSequence || !received) return;
    refreshMobileCatalog();
    if (currentEffectiveMode === "tv" && !isSidebarOpen() && !isAnyModalOpen()) renderTvGameGrid();
  }).catch(() => {});
  loadConsoleGamesProgressive(consoleId, applyBundle).then((bundle) => {
    if (!received) applyBundle(bundle);
  }).catch((err) => {
    if (loadSequence !== consoleLoadSequence) return;
    playError();
    if (!received) currentGames = [];
    setMobileData({ consoles, consoleId, games: currentGames, loading: false });
    setTvData({ consoles, consoleId, games: currentGames, loading: false });
    showCatalogSourceStatus(false);
    showToast(`Erro ao carregar ${consoleId}: ${err?.message || "falha de rede"}`);
  }).finally(releaseInitial);
  await initialReady;
}

/* ==========================================================================
   MODALS: SEARCH & GAME DETAILS
   ========================================================================== */

function isSearchModalOpen() {
  const el = document.getElementById("search-modal");
  return Boolean(el && !el.classList.contains("hidden"));
}

function isGameModalOpen() {
  const el = document.getElementById("game-modal");
  return Boolean(el && !el.classList.contains("hidden"));
}

function isUtilityModalOpen() {
  const el = document.getElementById("utility-modal");
  return Boolean(el && !el.classList.contains("hidden"));
}

function isConfirmModalOpen() {
  const el = document.getElementById("confirm-modal");
  return Boolean(el && !el.classList.contains("hidden"));
}

function isPhotoZoomOpen() {
  const el = document.getElementById("game-photo-lightbox");
  return Boolean(el && !el.classList.contains("hidden"));
}

function isAnyModalOpen() {
  return isPhotoZoomOpen() || isSearchModalOpen() || isGameModalOpen() || isUtilityModalOpen() || isConfirmModalOpen();
}

function renderSearchModalResults() {
  const input = document.getElementById("search-modal-input");
  const resultsEl = document.getElementById("search-modal-results");
  if (!resultsEl) return;

  const q = (input?.value || "").trim().toLowerCase();
  const matches = [];
  const visibility = getSettings().catalogVisibility;
  for (let i = 0; i < currentGames.length; i++) {
    const g = currentGames[i];
    if (!matchesRepository(currentConsoleId, g)) continue;
    if (visibility === "available" && matchLocalRom(currentConsoleId, g)) continue;
    if (visibility === "downloaded" && !matchLocalRom(currentConsoleId, g)) continue;
    if (searchModalRegion !== "all" && g.region !== searchModalRegion) continue;
    if (searchModalSource !== "all" && (g._sourceId || "bundled") !== searchModalSource) continue;
    if (q) {
      if (g._searchKey === undefined) {
        g._searchKey = `${g.title || ""} ${g.rom || ""} ${g.file || ""} ${g.maker || ""}`.toLowerCase();
      }
      if (!g._searchKey.includes(q)) continue;
    }
    matches.push(g);
    if (matches.length >= 80) break;
  }

  searchModalResults = matches;

  if (matches.length === 0) {
    resultsEl.innerHTML = `<p class="sb-desc">Nenhum título encontrado para "${escapeHtml(q)}".</p>`;
    return;
  }

  resultsEl.innerHTML = matches
    .map((g, idx) => {
      const key = getGameKey(currentConsoleId, g);
      const sub = [g.region, g.year, g.maker, g.size ? formatBytes(g.size) : ""]
        .filter(Boolean)
        .join(" • ");
      return `
        <button
          type="button"
          class="modal-result-row"
          data-search-idx="${idx}"
          data-focusable="true"
          data-focus-group="modal-search"
        >
          <div style="min-width:0;">
            <strong>${escapeHtml(g.title || key)}</strong>
            <div class="sb-desc">${escapeHtml(sub)}</div>
          </div>
          <span class="badge badge-accent">Abrir</span>
        </button>
      `;
    })
    .join("");
}

function openSearchModal(initialQuery = "") {
  const modal = document.getElementById("search-modal");
  const input = document.getElementById("search-modal-input");
  const titleEl = document.getElementById("search-modal-title");
  const filtersEl = document.getElementById("search-modal-filters");
  if (!modal) return;

  modal.setAttribute("data-focus-scope", "modal");
  modal.classList.remove("hidden");
  searchModalRegion = "all";
  searchModalSource = "all";

  if (titleEl) {
    const meta = consoles.find((c) => c.id === currentConsoleId);
    titleEl.textContent = initialQuery
      ? `Versões — ${meta ? meta.shortName || meta.name : currentConsoleId}`
      : `Buscar em ${meta ? meta.shortName || meta.name : currentConsoleId}`;
  }

  if (filtersEl) {
    const regions = new Set();
    const sourcesMap = new Map();
    for (const g of currentGames) {
      if (!matchesRepository(currentConsoleId, g)) continue;
      if (g.region) regions.add(g.region);
      const sId = g._sourceId || "bundled";
      const sLabel = g._sourceLabel || (sId === "bundled" ? "Oficial" : sId);
      sourcesMap.set(sId, sLabel);
    }
    const regionList = ["all", ...Array.from(regions).sort().slice(0, 8)];
    let filterPills = regionList
      .map(
        (r) => `
        <button
          type="button"
          class="sb-pill-btn ${r === searchModalRegion ? "is-active" : ""}"
          data-search-region="${escapeHtml(r)}"
          data-focusable="true"
          data-focus-group="modal-search"
        >${r === "all" ? "Todas Regiões" : escapeHtml(r)}</button>
      `
      )
      .join("");

    if (sourcesMap.size > 1) {
      filterPills += `
        <span style="border-left:1px solid var(--border-color);margin:0 4px;height:24px;display:inline-block;vertical-align:middle;"></span>
        <button
          type="button"
          class="sb-pill-btn ${searchModalSource === "all" ? "is-active" : ""}"
          data-search-source="all"
          data-focusable="true"
          data-focus-group="modal-search"
        >Todas Fontes</button>
      ` + Array.from(sourcesMap.entries())
        .map(
          ([sId, sLabel]) => `
          <button
            type="button"
            class="sb-pill-btn ${sId === searchModalSource ? "is-active" : ""}"
            data-search-source="${escapeHtml(sId)}"
            data-focusable="true"
            data-focus-group="modal-search"
          >${escapeHtml(sLabel)}</button>
        `
        )
        .join("");
    }

    filtersEl.innerHTML = filterPills;
  }

  if (input) {
    input.value = typeof initialQuery === "string" ? initialQuery : "";
    if (currentEffectiveMode === "tv") focusElement(input, { silent: true });
    else input.focus();
  }
  renderSearchModalResults();
}

function closeSearchModal() {
  const modal = document.getElementById("search-modal");
  if (!modal || modal.classList.contains("hidden")) return;
  modal.classList.add("hidden");
  modal.removeAttribute("data-focus-scope");
  if (currentEffectiveMode === "tv") refreshFocus({ silent: true });
}

function findMameClones(game) {
  const meta = consoles.find((c) => c.id === currentConsoleId);
  if (!meta?.isMame && currentConsoleId !== "mame") return [];
  const parentRom = game?.cloneof || game?.rom;
  if (!parentRom) return [];
  return currentGames.filter(
    (g) => g.rom !== game.rom && (g.cloneof === parentRom || g.rom === parentRom)
  );
}

function stopRightStickScroll() {
  rightStickVelocity = 0;
  rightStickLastTs = 0;
  if (rightStickRafId !== null && typeof cancelAnimationFrame === "function") {
    cancelAnimationFrame(rightStickRafId);
  }
  rightStickRafId = null;
}

function stepRightStickScroll(ts) {
  rightStickRafId = null;
  if (rightStickVelocity === 0 || !isGameModalOpen() || isPhotoZoomOpen()) {
    rightStickLastTs = 0;
    return;
  }
  const container = document.getElementById("game-modal-desc-scroll");
  if (!container) {
    rightStickLastTs = 0;
    return;
  }
  const now = typeof ts === "number" ? ts : Date.now();
  const dtMs = rightStickLastTs > 0 ? Math.min(50, Math.max(0, now - rightStickLastTs)) : 16;
  rightStickLastTs = now;
  const delta = rightStickVelocity * RIGHT_STICK_SCROLL_PX_PER_SEC * (dtMs / 1000);
  if (delta !== 0) {
    container.scrollTop = Math.max(0, container.scrollTop + delta);
  }
  if (rightStickVelocity !== 0 && isGameModalOpen() && !isPhotoZoomOpen() && typeof requestAnimationFrame === "function") {
    rightStickRafId = requestAnimationFrame(stepRightStickScroll);
  }
}

function setRightStickY(value) {
  const num = Number(value);
  const normalized = !Number.isFinite(num) || Math.abs(num) < 0.15 ? 0 : Math.max(-1, Math.min(1, num));
  rightStickVelocity = normalized;
  if (normalized === 0 || !isGameModalOpen() || isPhotoZoomOpen()) {
    stopRightStickScroll();
    return;
  }
  if (rightStickRafId === null && typeof requestAnimationFrame === "function") {
    rightStickLastTs = 0;
    rightStickRafId = requestAnimationFrame(stepRightStickScroll);
  }
}

function buildInitialGamePhotos(art) {
  const seen = new Set();
  const list = [];
  const push = (url, fallbackUrl, label) => {
    if (!url || seen.has(url)) return;
    seen.add(url);
    list.push({ url, fallbackUrl: fallbackUrl || null, label });
  };
  const upgradeDetailUrl = (url) =>
    typeof url === "string" && url.includes("/__game_media/cover?") && !url.includes("full=1")
      ? `${url}&full=1`
      : url;
  if (art?.boxUrl) push(upgradeDetailUrl(art.boxUrl), art.boxFallbackUrl, "Capa");
  if (art?.snapUrl) push(art.snapUrl, art.snapFallbackUrl, "Gameplay");
  if (art?.titleUrl) push(art.titleUrl, art.titleFallbackUrl, "Tela Título");
  if (Array.isArray(art?.screenshots)) {
    art.screenshots.forEach((src, idx) => {
      const url = typeof src === "string" ? src : src?.url;
      push(url, null, `Captura ${idx + 1}`);
    });
  }
  return list;
}

function syncGameGalleryStage() {
  const stage = document.getElementById("game-gallery-stage");
  let mainImg = document.getElementById("game-gallery-main-img");
  const placeholder = document.getElementById("game-gallery-placeholder");
  const caption = document.getElementById("game-gallery-caption");
  const thumbsWrap = document.getElementById("game-gallery-thumbs");
  const total = activeModalPhotos.length;

  if (total === 0) {
    activeModalPhotoIndex = 0;
    if (mainImg) {
      mainImg.removeAttribute("src");
      mainImg.classList.add("hidden");
    }
    if (placeholder) placeholder.classList.remove("hidden");
    if (caption) caption.textContent = "Sem imagem disponível";
    if (stage) stage.dataset.hasPhoto = "false";
    if (thumbsWrap) thumbsWrap.innerHTML = "";
    if (isPhotoZoomOpen()) closePhotoLightbox();
    return;
  }

  activeModalPhotoIndex = ((activeModalPhotoIndex % total) + total) % total;
  const current = activeModalPhotos[activeModalPhotoIndex];
  if (current.stageFailedUrl === current.url && current.fallbackUrl && current.fallbackUrl !== current.url) {
    current.url = current.fallbackUrl;
    current.fallbackUrl = null;
  }
  if (mainImg && (mainImg.__galleryPhoto !== current || mainImg.getAttribute("src") !== current.url)) {
    // Each request owns an element: even a late browser event can be attributed
    // to its exact modal, photo and URL, unlike a listener on a reused <img>.
    const image = mainImg.cloneNode(false);
    const requestModal = activeGameModal;
    const requestUrl = current.url;
    image.__galleryPhoto = current;
    const ownsRequest = () => activeGameModal === requestModal
      && document.getElementById("game-gallery-main-img") === image
      && activeModalPhotos[activeModalPhotoIndex] === current && current.url === requestUrl;
    image.addEventListener("load", () => {
      if (!ownsRequest()) return;
      current.loadedUrl = requestUrl;
      current.stageFailedUrl = null;
    });
    image.addEventListener("error", () => {
      if (!ownsRequest()) return;
      if (current.fallbackUrl && current.fallbackUrl !== requestUrl) {
        current.url = current.fallbackUrl;
        current.fallbackUrl = null;
      } else {
        // A thumbnail can load while the independent no-store stage request fails.
        // Retry this URL once, then keep the photo and show an explicit placeholder.
        current.stageRetriedUrls ||= new Set();
        if (!current.stageRetriedUrls.has(requestUrl)) {
          current.stageRetriedUrls.add(requestUrl);
          image.__galleryPhoto = null;
        } else current.stageFailedUrl = requestUrl;
      }
      syncGameGalleryStage();
    });
    mainImg.replaceWith(image);
    mainImg = image;
    image.src = requestUrl;
  }
  const failed = current.stageFailedUrl === current.url;
  if (mainImg) {
    mainImg.classList.toggle("hidden", failed);
    mainImg.alt = current.label;
  }
  if (placeholder) placeholder.classList.toggle("hidden", !failed);
  if (caption) caption.textContent = failed
    ? `${current.label} • Imagem indisponível no momento`
    : `${current.label} • ${activeModalPhotoIndex + 1} / ${total}`;
  if (stage) stage.dataset.hasPhoto = failed ? "false" : "true";

  if (thumbsWrap) {
    const btns = thumbsWrap.querySelectorAll("[data-photo-idx]");
    btns.forEach((btn) => {
      const idx = Number(btn.dataset.photoIdx);
      btn.classList.toggle("is-selected", idx === activeModalPhotoIndex);
      btn.setAttribute("aria-pressed", idx === activeModalPhotoIndex ? "true" : "false");
    });
  }

  if (isPhotoZoomOpen()) {
    syncPhotoLightbox();
  }
}

function renderGameGalleryThumbs() {
  const thumbsWrap = document.getElementById("game-gallery-thumbs");
  if (!thumbsWrap) return;
  if (activeModalPhotos.length === 0) {
    thumbsWrap.innerHTML = "";
    return;
  }
  const focusedButton = document.activeElement?.closest?.("[data-photo-idx]");
  const focusedPhoto = focusedButton && thumbsWrap.contains(focusedButton)
    ? activeModalPhotos[Number(focusedButton.dataset.photoIdx)] : null;
  thumbsWrap.innerHTML = activeModalPhotos
    .map(
      (photo, idx) => `
      <button
        type="button"
        class="game-gallery-thumb ${idx === activeModalPhotoIndex ? "is-selected" : ""}"
        data-photo-idx="${idx}"
        data-focusable="true"
        data-focus-group="modal-game-photos"
        aria-label="Selecionar ${escapeHtml(photo.label)} (${idx + 1} de ${activeModalPhotos.length})"
        aria-pressed="${idx === activeModalPhotoIndex ? "true" : "false"}"
      >
        <img
          src="${escapeHtml(photo.url)}"
          ${photo.fallbackUrl ? `data-fallback-src="${escapeHtml(photo.fallbackUrl)}"` : ""}
          alt="${escapeHtml(photo.label)}"
          loading="lazy"
          decoding="async"
        />
        <span class="game-gallery-thumb-label">${escapeHtml(photo.label)}</span>
      </button>
    `
    )
    .join("");

  thumbsWrap.querySelectorAll("img").forEach((img) => {
    const btn = img.closest("[data-photo-idx]");
    const photo = btn ? activeModalPhotos[Number(btn.dataset.photoIdx)] : null;
    if (!photo) return;
    img.addEventListener("load", () => {
      if (activeModalPhotos.includes(photo)) photo.loadedUrl = img.getAttribute("src");
    });
    img.addEventListener("error", () => {
      // A detached thumbnail may complete after metadata rebuilds the gallery or another
      // modal opens. Its old numeric index must never delete the new game's photo.
      if (!thumbsWrap.contains(img) || !activeModalPhotos.includes(photo)) return;
      if (photo.loadedUrl === img.getAttribute("src")) return;
      const fallback = photo.fallbackUrl;
      if (fallback) {
        photo.url = fallback;
        photo.fallbackUrl = null;
        img.removeAttribute("data-fallback-src");
        img.src = fallback;
        syncGameGalleryStage();
        return;
      }
      removeBrokenGamePhoto(activeModalPhotos.indexOf(photo));
    });
  });
  if (focusedPhoto && currentEffectiveMode === "tv") {
    const idx = activeModalPhotos.indexOf(focusedPhoto);
    const replacement = idx >= 0 ? thumbsWrap.querySelector(`[data-photo-idx="${idx}"]`) : null;
    if (replacement) focusElement(replacement, { silent: true });
  }
}

function removeBrokenGamePhoto(idx) {
  if (idx < 0 || idx >= activeModalPhotos.length) return;
  const wasFocused = document.activeElement?.closest?.("[data-photo-idx]");
  if (idx < activeModalPhotoIndex) activeModalPhotoIndex--;
  activeModalPhotos.splice(idx, 1);
  if (activeModalPhotoIndex >= activeModalPhotos.length) {
    activeModalPhotoIndex = Math.max(0, activeModalPhotos.length - 1);
  }
  renderGameGalleryThumbs();
  syncGameGalleryStage();
  if (wasFocused && currentEffectiveMode === "tv") {
    const thumbsWrap = document.getElementById("game-gallery-thumbs");
    const replacement = thumbsWrap?.querySelector(`[data-photo-idx="${activeModalPhotoIndex}"]`);
    if (replacement) focusElement(replacement, { silent: true });
    else {
      const modal = document.getElementById("game-modal");
      if (modal) focusFirst(modal, { silent: true });
    }
  }
}

function selectGamePhoto(index) {
  if (activeModalPhotos.length === 0) return;
  const clamped = ((index % activeModalPhotos.length) + activeModalPhotos.length) % activeModalPhotos.length;
  activeModalPhotoIndex = clamped;
  syncGameGalleryStage();
}

function appendEnrichedPhotos(meta) {
  if (!meta) return;
  const photoKey = (url) => {
    try {
      const parsed = new URL(url);
      if (parsed.origin === "https://locadoura.local" && /^\/__game_media\/(cover|snap|title)$/.test(parsed.pathname)) {
        return JSON.stringify([parsed.pathname, parsed.searchParams.get("system") || "", parsed.searchParams.get("file") || "", parsed.searchParams.get("docUri") || ""]);
      }
    } catch (_) { /* A direct image keeps its exact URL identity. */ }
    return url;
  };
  const existingPhotos = new Map(activeModalPhotos.map((p) => [photoKey(p.url), p]));
  let added = false;
  const extras = [
    { url: meta.coverUrl, label: "Capa" },
    { url: meta.snapUrl, label: "Jogo" },
    { url: meta.titleUrl, label: "Título" },
    { url: meta.wikiImageUrl, label: "Imagem" },
    { url: meta.heroUrl, label: "Banner" },
    { url: meta.logoUrl, label: "Logo" },
  ];
  for (const item of extras) {
    if (!item.url) continue;
    const key = photoKey(item.url);
    const existing = existingPhotos.get(key);
    if (existing) {
      if (existing.url !== item.url && !existing.fallbackUrl) {
        // Keep the already-visible image. Enrichment supplies an alternative, not a
        // reason to replace a working image with another request that may fail.
        existing.fallbackUrl = item.url;
        added = true;
      }
    } else {
      const photo = { url: item.url, fallbackUrl: null, label: item.label };
      existingPhotos.set(key, photo);
      activeModalPhotos.push(photo);
      added = true;
    }
  }
  if (added) {
    renderGameGalleryThumbs();
    syncGameGalleryStage();
  }
}

function syncPhotoLightbox() {
  const img = document.getElementById("photo-lightbox-img");
  const caption = document.getElementById("photo-lightbox-caption");
  const prevBtn = document.getElementById("photo-lightbox-prev");
  const nextBtn = document.getElementById("photo-lightbox-next");
  const total = activeModalPhotos.length;
  if (total === 0) return;
  activeModalPhotoIndex = ((activeModalPhotoIndex % total) + total) % total;
  const photo = activeModalPhotos[activeModalPhotoIndex];
  if (img) {
    img.dataset.fallbackSrc = photo.fallbackUrl || "";
    img.src = photo.url;
    img.alt = photo.label;
  }
  if (caption) {
    caption.textContent = `${photo.label} (${activeModalPhotoIndex + 1} / ${total})`;
  }
  const multi = total > 1;
  if (prevBtn) prevBtn.classList.toggle("hidden", !multi);
  if (nextBtn) nextBtn.classList.toggle("hidden", !multi);
}

function openPhotoLightbox(index = activeModalPhotoIndex) {
  const lightbox = document.getElementById("game-photo-lightbox");
  if (!lightbox || activeModalPhotos.length === 0) return false;
  stopRightStickScroll();
  photoZoomReturnFocus = getCurrentFocused() || document.activeElement || null;
  activeModalPhotoIndex = index;
  syncPhotoLightbox();
  lightbox.classList.remove("hidden");
  return true;
}

function closePhotoLightbox({ restoreFocus = true } = {}) {
  const lightbox = document.getElementById("game-photo-lightbox");
  if (!lightbox || lightbox.classList.contains("hidden")) return false;
  lightbox.classList.add("hidden");
  if (restoreFocus && photoZoomReturnFocus) {
    const modal = document.getElementById("game-modal");
    if (modal && modal.contains(photoZoomReturnFocus)) {
      focusElement(photoZoomReturnFocus, { silent: true });
    }
  }
  photoZoomReturnFocus = null;
  return true;
}

function stepPhotoLightbox(delta) {
  if (activeModalPhotos.length <= 1) return false;
  activeModalPhotoIndex = (activeModalPhotoIndex + delta + activeModalPhotos.length) % activeModalPhotos.length;
  syncPhotoLightbox();
  syncGameGalleryStage();
  return true;
}

export function openGameModal(consoleId, game) {
  setStorageConsole(consoleId);
  const modal = document.getElementById("game-modal");
  const titleEl = document.getElementById("game-modal-title");
  const bodyEl = document.getElementById("game-modal-body");
  if (!modal || !bodyEl || !game) return;

  stopRightStickScroll();
  closePhotoLightbox({ restoreFocus: false });
  activeGameModal = { consoleId, game };
  const modalRequest = activeGameModal;
  modal.setAttribute("data-focus-scope", "modal");
  modal.classList.remove("hidden");

  const key = getGameKey(consoleId, game);
  const fav = isFavorite(consoleId, game._favoriteKey || key);
  const art = getArtUrls(consoleId, game);
  const consoleMeta = consoles.find((c) => c.id === consoleId);
  const clones = (consoleMeta?.isMame || consoleId === "mame") ? findMameClones(game) : [];

  activeModalPhotos = buildInitialGamePhotos(art);
  activeModalPhotoIndex = 0;

  if (titleEl) {
    titleEl.textContent = game.title || key;
  }

  const metaBadges = [];
  if (game._sourceId && game._sourceId !== "bundled") {
    metaBadges.push(`<span class="badge badge-source">${escapeHtml(game._sourceLabel || game._sourceId)}</span>`);
  }
  if (game._license) {
    metaBadges.push(`<span class="badge">${escapeHtml(game._license)}</span>`);
  }
  if (consoleId === "3ds" || consoleMeta?.archNote) {
    metaBadges.push(`<span class="badge badge-arch-64">${escapeHtml(consoleMeta?.archNote || "64-bit")}</span>`);
  }
  if (game.rom) metaBadges.push(`<span class="badge">ROM: ${escapeHtml(game.rom)}</span>`);
  if (game.file) metaBadges.push(`<span class="badge">Arquivo: ${escapeHtml(game.file)}</span>`);
  if (game.region) metaBadges.push(`<span class="badge">Região: ${escapeHtml(game.region)}</span>`);
  if (game.year) metaBadges.push(`<span class="badge">Ano: ${escapeHtml(game.year)}</span>`);
  if (game.maker) metaBadges.push(`<span class="badge">Fabricante: ${escapeHtml(game.maker)}</span>`);
  if (game.players) metaBadges.push(`<span class="badge">Jogadores: ${escapeHtml(game.players)}</span>`);
  if (game.status) metaBadges.push(`<span class="badge">Status: ${escapeHtml(game.status)}</span>`);
  if (game.size) metaBadges.push(`<span class="badge">${formatBytes(game.size)}</span>`);

  const localMatch = matchLocalRom(consoleId, game);
  const localBanner = localMatch
    ? `<p class="sb-desc game-modal-local-banner">✓ ${
        localMatch.kind === "mod" || localMatch.kind === "variant"
          ? "Já baixado (Mod / Tradução)"
          : "Já baixado no aparelho"
      }: <code>${escapeHtml(localMatch.localName)}</code></p>`
    : "";

  bodyEl.innerHTML = `
    <div class="game-modal-split">
      <section class="game-modal-gallery" aria-label="Galeria de imagens">
        <div id="game-gallery-stage" class="game-gallery-stage" data-has-photo="${activeModalPhotos.length > 0 ? "true" : "false"}">
          <img id="game-gallery-main-img" class="game-gallery-main-img ${activeModalPhotos.length === 0 ? "hidden" : ""}" src="" alt="Imagem do jogo" />
          <div id="game-gallery-placeholder" class="game-gallery-placeholder ${activeModalPhotos.length > 0 ? "hidden" : ""}" aria-hidden="true">🎮</div>
          <div class="game-gallery-caption-bar">
            <span id="game-gallery-caption" class="game-gallery-caption"></span>
            <span class="game-gallery-zoom-hint">L3 Ampliar</span>
          </div>
        </div>
        <div id="game-gallery-thumbs" class="game-gallery-thumbs" role="list" aria-label="Miniaturas do jogo"></div>
      </section>

      <section class="game-modal-info-col" aria-label="Informações e sinopse">
        <div class="game-modal-meta-head">
          ${localBanner}
          <div class="mobile-game-meta game-modal-badges">
            ${metaBadges.join("")}
          </div>
          <p class="sb-desc game-modal-dest">Destino: <code>${escapeHtml(getSettings().consoleFolders?.[consoleId] || `${getSettings().folders.games}/${consoleId}`)}</code></p>
        </div>

        <div class="game-modal-desc-header">
          <span class="game-modal-desc-label">Descrição</span>
          <span class="game-modal-desc-hint">Analógico Direito ↕</span>
        </div>
        <div id="game-modal-desc-scroll" class="game-modal-desc-scroll">
          <div id="game-modal-metadata" class="game-modal-metadata">
            <span class="sb-desc">Carregando sinopse e metadados...</span>
          </div>
          <div id="game-modal-hash-result" class="game-modal-hash-result hidden"></div>
          ${
            clones.length > 0
              ? `
            <div class="game-modal-clones-wrap">
              <h3 class="sb-group-title" style="margin-bottom:8px;">Versões & Clones (${clones.length})</h3>
              <div class="game-modal-clones-list">
                ${clones
                  .slice(0, 25)
                  .map(
                    (c) => `
                  <button
                    type="button"
                    class="clone-row"
                    tabindex="-1"
                    data-clone-rom="${escapeHtml(c.rom)}"
                  >
                    <span><strong>${escapeHtml(c.title || c.rom)}</strong> <span class="sb-desc">(${escapeHtml(c.rom)})</span></span>
                    <span class="badge">${formatBytes(c.size || 0)}</span>
                  </button>
                `
                  )
                  .join("")}
              </div>
            </div>
          `
              : ""
          }
        </div>

        <div class="game-modal-actions">
          <button
            type="button"
            class="tv-primary-btn"
            tabindex="-1"
            data-modal-action="download"
          >${(typeof getButtonLabels === "function" ? getButtonLabels(getSettings().gamepadStyle).confirm?.svg : "") || "<strong>A</strong>"}<span>${game._downloadBlockedReason ? "🔒 Download restrito" : "⬇ Baixar Agora"}</span></button>
          ${game._downloadBlockedReason ? `<p class="sb-desc" role="status">${escapeHtml(game._downloadBlockedReason)}</p>` : ""}
          <button
            type="button"
            class="tv-secondary-btn"
            tabindex="-1"
            data-modal-action="fav"
          >${(typeof getButtonLabels === "function" ? getButtonLabels(getSettings().gamepadStyle).search?.svg : "") || "<strong>Y</strong>"}<span>${fav ? "★ Remover Favorito" : "☆ Favoritar"}</span></button>
          <button
            type="button"
            class="tv-secondary-btn"
            tabindex="-1"
            data-modal-action="copy"
          >${(typeof getButtonLabels === "function" ? getButtonLabels(getSettings().gamepadStyle).menu?.svg : "") || "<strong>X</strong>"}<span>🔗 Copiar Link</span></button>
          ${
            localMatch
              ? `<button
                  type="button"
                  class="tv-secondary-btn"
                  tabindex="-1"
                  data-modal-action="hash"
                >${(typeof getButtonLabels === "function" ? getButtonLabels(getSettings().gamepadStyle).prevTab?.svg : "") || "<strong>L1</strong>"}<span>🔍 Hash</span></button>
                <button
                  type="button"
                  class="tv-secondary-btn"
                  tabindex="-1"
                  data-modal-action="delete"
                  style="color:#f87171;border-color:rgba(248,113,113,0.4);"
                >${(typeof getButtonLabels === "function" ? getButtonLabels(getSettings().gamepadStyle).nextTab?.svg : "") || "<strong>R1</strong>"}<span>🗑️ Excluir</span></button>`
              : ""
          }
        </div>
      </section>
    </div>

    <div class="game-modal-footer-hints" aria-hidden="true">
      <span><strong>L-Stick / D-Pad</strong> Selecionar fotos</span>
      <span><strong>L3</strong> Ampliar / Voltar foto</span>
      <span><strong>R-Stick ↕</strong> Rolar descrição</span>
      <span><strong>A</strong> Baixar</span>
      <span><strong>Y</strong> Favoritar</span>
      <span><strong>X</strong> Copiar link</span>
      ${localMatch ? `<span><strong>L1</strong> Hash</span><span><strong>R1</strong> Excluir</span>` : ""}
      <span><strong>B</strong> Voltar</span>
    </div>
  `;

  renderGameGalleryThumbs();
  syncGameGalleryStage();

  const descScroll = document.getElementById("game-modal-desc-scroll");
  if (descScroll) descScroll.scrollTop = 0;

  // Fetch enriched metadata asynchronously
  fetchEnrichedMetadata(consoleId, game, localMatch)
    .then((meta) => {
      if (activeGameModal !== modalRequest) return;
      const metaContainer = document.getElementById("game-modal-metadata");
      if (!metaContainer) return;

      if (!meta || !meta.ok) {
        metaContainer.innerHTML = `<span class="sb-desc">Sinopse indisponível no momento.</span>`;
        return;
      }

      appendEnrichedPhotos(meta);

      const parts = [];
      if (meta.synopsis) {
        parts.push(`<div class="game-modal-synopsis">${escapeHtml(meta.synopsis)}</div>`);
      }
      const subParts = [];
      if (meta.synopsisSource) {
        subParts.push(`Fonte: ${escapeHtml(meta.synopsisSource)}${meta.synopsisLang ? ` (${escapeHtml(meta.synopsisLang.toUpperCase())})` : ""}`);
      }
      if (meta.developer) subParts.push(`Dev: ${escapeHtml(meta.developer)}`);
      if (meta.publisher) subParts.push(`Pub: ${escapeHtml(meta.publisher)}`);
      if (meta.genre) subParts.push(`Gênero: ${escapeHtml(meta.genre)}`);
      if (meta.year && !game.year) subParts.push(`Ano: ${escapeHtml(meta.year)}`);
      if (meta.players && !game.players) subParts.push(`Jogadores: ${escapeHtml(meta.players)}`);
      if (meta.rating) subParts.push(`Classificação: ${escapeHtml(meta.rating)}`);

      if (subParts.length > 0) {
        parts.push(`<div class="game-modal-synopsis-meta">${subParts.map((s) => `<span>${escapeHtml(s)}</span>`).join(" • ")}</div>`);
      }

      if (meta.hashMatch) {
        parts.push(`<div class="badge badge-accent" style="margin-top:6px;">✓ ROM Oficial / Verificada</div>`);
      }

      metaContainer.innerHTML = parts.length > 0 ? parts.join("") : `<span class="sb-desc">Sem sinopse adicional.</span>`;
    })
    .catch(() => {
      if (activeGameModal !== modalRequest) return;
      const metaContainer = document.getElementById("game-modal-metadata");
      if (metaContainer) {
        metaContainer.innerHTML = `<span class="sb-desc">Sinopse indisponível offline.</span>`;
      }
    });

  if (currentEffectiveMode === "tv") {
    focusFirst(modal, { silent: true });
  }
}

function closeGameModal() {
  stopRightStickScroll();
  closePhotoLightbox({ restoreFocus: false });
  setStorageConsole(currentConsoleId);
  const modal = document.getElementById("game-modal");
  if (!modal || modal.classList.contains("hidden")) return;
  modal.classList.add("hidden");
  modal.removeAttribute("data-focus-scope");
  activeGameModal = null;
  activeModalPhotos = [];
  activeModalPhotoIndex = 0;
  if (currentEffectiveMode === "tv") {
    renderTvGameGrid();
    refreshFocus({ silent: true });
  }
}

let activeUtilityTab = null; // "menu" | "library" | "downloads" | null
let utilityModalSeq = 0;
let tvLibraryCache = []; // Visible rows; detail/delete indices refer to this list.
let tvLibraryItems = [];
let libraryConsoleId = null;
let libraryQuery = "";
let libraryError = null;
let libraryPage = 0;
const LIBRARY_PAGE_SIZE = 24;
let pendingDeleteAction = null;

function closeConfirmModal() {
  const modal = document.getElementById("confirm-modal");
  if (!modal) return;
  modal.classList.add("hidden");
  pendingDeleteAction = null;
  if (currentEffectiveMode === "tv") refreshFocus({ silent: true });
}

export function confirmDeleteGame(consoleId, game, match, onDeleted) {
  const modal = document.getElementById("confirm-modal");
  const msgEl = document.getElementById("confirm-modal-message");
  if (!modal || !match) return;

  const title = game?.title || match.localName;
  if (msgEl) {
    msgEl.innerHTML = `Tem certeza que deseja excluir <strong>${escapeHtml(title)}</strong> (<code>${escapeHtml(match.localName)}</code>) do aparelho?<br><br>Esta ação remove o arquivo da pasta e não pode ser desfeita.`;
  }

  pendingDeleteAction = async () => {
    try {
      const ok = await deleteLocalRom(consoleId, match);
      if (ok) {
        playConfirm();
        showToast(`Excluído: ${match.localName}`);
        refreshStorageStatus();
        if (typeof onDeleted === "function") onDeleted();
      } else {
        playError();
        showToast("Não foi possível excluir o arquivo.");
      }
    } catch (err) {
      playError();
      showToast(`Erro ao excluir: ${err?.message || "falha nativa"}`);
    }
  };

  modal.classList.remove("hidden");
  focusFirst(modal, { silent: true });
}

function closeUtilityModal() {
  const modal = document.getElementById("utility-modal");
  if (!modal) return;
  modal.classList.add("hidden");
  activeUtilityTab = null;
  if (currentEffectiveMode === "tv") refreshFocus({ silent: true });
}

function renderUtilityDownloads() {
  const titleEl = document.getElementById("utility-modal-title");
  const bodyEl = document.getElementById("utility-modal-body");
  if (!bodyEl) return;
  if (titleEl) titleEl.textContent = "Downloads Ativos e Recentes";

  const queue = getDownloadQueue();
  const statusMap = {
    queued: "Na fila",
    downloading: "Baixando",
    completed: "Concluído",
    failed: "Erro",
    cancelled: "Cancelado",
  };

  if (queue.length === 0) {
    bodyEl.innerHTML = `<p class="sb-desc">Nenhum download na fila. Selecione um jogo e clique em "Baixar Agora".</p>`;
    return;
  }

  bodyEl.innerHTML = `
    <div style="display:flex;justify-content:flex-end;margin-bottom:10px;">
      <button type="button" class="sb-btn-secondary" data-util-action="clear-dl" data-focusable="true" data-focus-group="modal-utility">Limpar Concluídos</button>
    </div>
    <div class="game-modal-clones-list">
      ${queue
        .map((item) => {
          const pct = item.totalBytes > 0
            ? Math.min(100, Math.round((item.bytesDownloaded / item.totalBytes) * 100))
            : (item.status === "completed" ? 100 : 0);
          const isActive = item.status === "queued" || item.status === "downloading";
          return `
            <div class="clone-row" style="flex-direction:column;align-items:stretch;gap:6px;">
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;">
                <strong>${escapeHtml(item.title)}</strong>
                <span class="badge ${item.status === "completed" ? "badge-accent" : ""}">${escapeHtml(statusMap[item.status] || item.status)}</span>
              </div>
              <div class="dl-progress-track"><div class="dl-progress-fill" style="width:${pct}%;"></div></div>
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;">
                <span class="sb-desc">${escapeHtml(item.error || `${formatBytes(item.bytesDownloaded)} / ${formatBytes(item.totalBytes || item.bytesDownloaded)} (${pct}%)`)}</span>
                ${
                  isActive
                    ? `<button type="button" class="sb-btn-secondary" data-focus-key="download:${escapeHtml(item.id)}:cancel" data-util-action="cancel-dl" data-dl-id="${escapeHtml(item.id)}" data-focusable="true" data-focus-group="modal-utility">✕ Cancelar</button>`
                    : ""
                }
              </div>
            </div>
          `;
        })
        .join("")}
    </div>
  `;
}

async function openUtilityModal(tab, { keepPage = false } = {}) {
  const modal = document.getElementById("utility-modal");
  const titleEl = document.getElementById("utility-modal-title");
  const bodyEl = document.getElementById("utility-modal-body");
  if (!modal || !bodyEl) return;

  const changedTab = activeUtilityTab !== tab;
  const focusContent = () => {
    // A different utility page must not inherit the old page's nearest spatial neighbor.
    // Keep an explicit move to Close while the asynchronous library is loading.
    if (changedTab && document.activeElement !== document.getElementById("utility-modal-close")) {
      focusFirst(modal, { silent: true });
    } else refreshFocus({ silent: true });
  };
  activeUtilityTab = tab;
  if (!keepPage) libraryPage = 0;
  modal.classList.remove("hidden");

  if (tab === "menu") {
    ++utilityModalSeq;
    if (titleEl) titleEl.textContent = "Menu da Locadora";
    bodyEl.innerHTML = `
      <div class="tv-menu-actions">
        <button type="button" class="sb-btn-secondary" data-util-action="open-library" data-focus-default="true" data-focusable="true" data-focus-group="modal-utility">Biblioteca <span>Jogos no dispositivo</span></button>
        <button type="button" class="sb-btn-secondary" data-util-action="open-downloads" data-focusable="true" data-focus-group="modal-utility">Downloads <span>Fila e transferências recentes</span></button>
        <button type="button" class="sb-btn-secondary" data-util-action="open-settings" data-focusable="true" data-focus-group="modal-utility">Configurações <span>Pastas, fontes, som e controle</span></button>
      </div>`;
    focusFirst(modal, { silent: true });
    return;
  }
  if (tab === "downloads") {
    ++utilityModalSeq;
    renderUtilityDownloads();
    focusContent();
    return;
  }

  const requestedConsoleId = currentConsoleId;
  if (libraryConsoleId !== requestedConsoleId) tvLibraryCache = [];
  if (!keepPage || libraryConsoleId !== requestedConsoleId) {
    libraryQuery = "";
    libraryPage = 0;
  }
  libraryConsoleId = requestedConsoleId;
  const selectedConsole = consoles.find(c => c.id === requestedConsoleId);
  if (titleEl) titleEl.textContent = `Minha Biblioteca • ${selectedConsole?.shortName || selectedConsole?.name || requestedConsoleId}`;
  const reqSeq = ++utilityModalSeq;
  if (!keepPage || !tvLibraryCache.length) bodyEl.innerHTML = `<p class="sb-desc">Sincronizando biblioteca local...</p>`;
  const res = await getUnifiedLibrary(consoles, loadConsoleGames, loadConsoleArt);
  if (reqSeq !== utilityModalSeq || activeUtilityTab !== "library" || modal.classList.contains("hidden") || requestedConsoleId !== currentConsoleId) return;
  tvLibraryItems = (res.items || []).filter(entry => entry.consoleId === requestedConsoleId);
  libraryError = res.error || null;
  bodyEl.innerHTML = `
    <div class="library-search-controls">
      <label for="utility-library-search">Pesquisar neste sistema</label>
      <div class="library-search-row">
        <input id="utility-library-search" type="search" class="search-input" placeholder="Nome do jogo ou arquivo…"
          value="${escapeHtml(libraryQuery)}" autocomplete="off" data-focusable="true" data-focus-key="library-search" data-focus-group="modal-utility" />
        <button type="button" class="sb-btn-secondary" data-util-action="clear-library-search" data-focusable="true" data-focus-key="library-search-clear" data-focus-group="modal-utility">Limpar</button>
      </div>
      <span class="sb-desc">Use o campo de pesquisa ou o atalho de busca do controle.</span>
    </div>
    <div id="utility-library-results"></div>`;
  renderUtilityLibrary(false);
  focusContent();
}

function normalizeLibraryQuery(value) {
  return String(value || "").normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().trim();
}

function renderUtilityLibrary(restoreFocus = true) {
  const resultsEl = document.getElementById("utility-library-results");
  if (!resultsEl || activeUtilityTab !== "library") return;
  const query = normalizeLibraryQuery(libraryQuery);
  tvLibraryCache = tvLibraryItems.filter(entry => !query || normalizeLibraryQuery(
    `${entry.game.title || ""} ${entry.game.file || ""} ${entry.match.localName || ""}`,
  ).includes(query));
  libraryPage = Math.max(0, Math.min(libraryPage, Math.max(0, Math.ceil(tvLibraryCache.length / LIBRARY_PAGE_SIZE) - 1)));
  if (tvLibraryCache.length === 0) {
    resultsEl.innerHTML = `
      <p class="sb-desc">${libraryError ? escapeHtml(libraryError) : (query ? "Nenhum jogo corresponde à pesquisa neste sistema." : "Nenhum jogo deste sistema na biblioteca. Configure a pasta na Tela Inicial e sincronize.")}</p>
      <button type="button" class="sb-btn-secondary" data-util-action="sync-lib" data-focusable="true" data-focus-group="modal-utility" style="margin-top:10px;">🔄 Sincronizar Agora</button>
    `;
    if (restoreFocus) refreshFocus({ silent: true });
    return;
  }

  resultsEl.innerHTML = `
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;gap:8px;">
      <span class="sb-desc">${tvLibraryCache.length} jogo(s) detectado(s)</span>
      <button type="button" class="sb-btn-secondary" data-util-action="sync-lib" data-focusable="true" data-focus-group="modal-utility">🔄 Sincronizar</button>
    </div>
    <div class="game-modal-clones-list">
      ${tvLibraryCache
        .slice(libraryPage * LIBRARY_PAGE_SIZE, (libraryPage + 1) * LIBRARY_PAGE_SIZE)
        .map((entry, idx) => {
          const isMod = entry.match.kind === "mod" || entry.match.kind === "variant";
          return `
            <div class="library-entry">
            <button type="button" class="clone-row" data-focus-default="${idx === 0}" data-focus-key="${escapeHtml(`library:${entry.consoleId}:${entry.match.docId || entry.match.localName}:details`)}" data-util-lib-idx="${libraryPage * LIBRARY_PAGE_SIZE + idx}" data-focusable="true" data-focus-group="modal-utility" style="text-align:left;">
              <div>
                <strong>${escapeHtml(entry.game.title || entry.match.localName)}</strong>
                <div class="sb-desc">${escapeHtml(entry.consoleName)} • ${escapeHtml(entry.match.localName)}</div>
              </div>
              <span class="badge ${isMod ? "badge-warn" : "badge-accent"}">${isMod ? "✓ Mod/BR" : "✓ Baixado"}</span>
            </button>
            <button type="button" class="sb-btn-secondary" data-focus-key="${escapeHtml(`library:${entry.consoleId}:${entry.match.docId || entry.match.localName}:delete`)}" data-util-delete-idx="${libraryPage * LIBRARY_PAGE_SIZE + idx}" data-focusable="true" data-focus-group="modal-utility" aria-label="Excluir ${escapeHtml(entry.game.title || entry.match.localName)}">Excluir</button>
            </div>
          `;
        })
        .join("")}
    </div>
    <div class="library-pager">
      <button type="button" class="sb-btn-secondary" data-util-action="library-prev" data-focusable="true" data-focus-group="modal-utility" ${libraryPage === 0 ? "disabled" : ""}>Anterior</button>
      <span>${libraryPage * LIBRARY_PAGE_SIZE + 1}–${Math.min((libraryPage + 1) * LIBRARY_PAGE_SIZE, tvLibraryCache.length)} de ${tvLibraryCache.length}</span>
      <button type="button" class="sb-btn-secondary" data-util-action="library-next" data-focusable="true" data-focus-group="modal-utility" ${(libraryPage + 1) * LIBRARY_PAGE_SIZE >= tvLibraryCache.length ? "disabled" : ""}>Próxima</button>
    </div>
  `;
  if (restoreFocus) refreshFocus({ silent: true });
}

function bindModalEvents() {
  const searchModal = document.getElementById("search-modal");
  const searchClose = document.getElementById("search-modal-close");
  const searchInput = document.getElementById("search-modal-input");
  const searchFilters = document.getElementById("search-modal-filters");
  const searchResults = document.getElementById("search-modal-results");

  if (searchClose) {
    searchClose.addEventListener("click", () => {
      playBack();
      closeSearchModal();
    });
  }
  if (searchModal) {
    searchModal.addEventListener("click", (e) => {
      if (e.target === searchModal) {
        playBack();
        closeSearchModal();
      }
    });
  }
  if (searchInput) {
    searchInput.addEventListener("input", renderSearchModalResults);
  }
  if (searchFilters) {
    searchFilters.addEventListener("click", (e) => {
      const regBtn = e.target.closest("[data-search-region]");
      if (regBtn) {
        playSwitch();
        searchModalRegion = regBtn.dataset.searchRegion;
        for (const pill of searchFilters.querySelectorAll("[data-search-region]")) {
          pill.classList.toggle("is-active", pill === regBtn);
        }
        renderSearchModalResults();
        return;
      }
      const srcBtn = e.target.closest("[data-search-source]");
      if (srcBtn) {
        playSwitch();
        searchModalSource = srcBtn.dataset.searchSource;
        for (const pill of searchFilters.querySelectorAll("[data-search-source]")) {
          pill.classList.toggle("is-active", pill === srcBtn);
        }
        renderSearchModalResults();
      }
    });
  }
  if (searchResults) {
    searchResults.addEventListener("click", (e) => {
      const row = e.target.closest("[data-search-idx]");
      if (!row) return;
      const game = searchModalResults[Number(row.dataset.searchIdx)];
      if (!game) return;
      playConfirm();
      closeSearchModal();
      openGameModal(currentConsoleId, game);
    });
  }

  const gameModal = document.getElementById("game-modal");
  const gameClose = document.getElementById("game-modal-close");
  const gameBody = document.getElementById("game-modal-body");

  if (gameClose) {
    gameClose.addEventListener("click", () => {
      playBack();
      closeGameModal();
    });
  }
  if (gameModal) {
    gameModal.addEventListener("click", (e) => {
      if (e.target === gameModal) {
        playBack();
        closeGameModal();
      }
    });
  }
  if (gameBody) {
    gameBody.addEventListener("focusin", (e) => {
      const thumbBtn = e.target.closest("[data-photo-idx]");
      if (thumbBtn) {
        const idx = Number(thumbBtn.dataset.photoIdx);
        if (Number.isFinite(idx) && idx !== activeModalPhotoIndex) {
          selectGamePhoto(idx);
        }
      }
    });

    gameBody.addEventListener("click", async (e) => {
      if (!activeGameModal) return;
      const { consoleId, game } = activeGameModal;

      const thumbBtn = e.target.closest("[data-photo-idx]");
      if (thumbBtn) {
        const idx = Number(thumbBtn.dataset.photoIdx);
        if (Number.isFinite(idx)) {
          if (idx === activeModalPhotoIndex) {
            playConfirm();
            openPhotoLightbox(idx);
          } else {
            playSwitch();
            selectGamePhoto(idx);
          }
        }
        return;
      }

      if (e.target.closest("#game-gallery-stage")) {
        if (activeModalPhotos.length > 0) {
          playConfirm();
          openPhotoLightbox(activeModalPhotoIndex);
        }
        return;
      }

      const cloneBtn = e.target.closest("[data-clone-rom]");
      if (cloneBtn) {
        const cloneGame = currentGames.find((g) => g.rom === cloneBtn.dataset.cloneRom);
        if (cloneGame) {
          playConfirm();
          openGameModal(consoleId, cloneGame);
        }
        return;
      }

      const actionBtn = e.target.closest("[data-modal-action]");
      if (!actionBtn) return;
      await executeGameModalAction(actionBtn.dataset.modalAction);
    });
  }

  const photoLightbox = document.getElementById("game-photo-lightbox");
  const photoLightboxClose = document.getElementById("photo-lightbox-close");
  const photoLightboxPrev = document.getElementById("photo-lightbox-prev");
  const photoLightboxNext = document.getElementById("photo-lightbox-next");
  if (photoLightboxClose) {
    photoLightboxClose.addEventListener("click", () => {
      playBack();
      closePhotoLightbox();
    });
  }
  if (photoLightboxPrev) {
    photoLightboxPrev.addEventListener("click", (e) => {
      e.stopPropagation();
      if (stepPhotoLightbox(-1)) playMove();
    });
  }
  if (photoLightboxNext) {
    photoLightboxNext.addEventListener("click", (e) => {
      e.stopPropagation();
      if (stepPhotoLightbox(1)) playMove();
    });
  }
  if (photoLightbox) {
    photoLightbox.addEventListener("click", (e) => {
      if (e.target === photoLightbox || e.target.id === "photo-lightbox-img") {
        playBack();
        closePhotoLightbox();
      }
    });
  }

  const confirmModal = document.getElementById("confirm-modal");
  const confirmClose = document.getElementById("confirm-modal-close");
  const confirmCancel = document.getElementById("confirm-modal-cancel");
  const confirmOk = document.getElementById("confirm-modal-ok");
  if (confirmClose) confirmClose.addEventListener("click", () => { playBack(); closeConfirmModal(); });
  if (confirmCancel) confirmCancel.addEventListener("click", () => { playBack(); closeConfirmModal(); });
  if (confirmModal) {
    confirmModal.addEventListener("click", (e) => {
      if (e.target === confirmModal) { playBack(); closeConfirmModal(); }
    });
  }
  if (confirmOk) {
    confirmOk.addEventListener("click", async () => {
      const fn = pendingDeleteAction;
      closeConfirmModal();
      if (typeof fn === "function") await fn();
    });
  }

  const utilModal = document.getElementById("utility-modal");
  const utilClose = document.getElementById("utility-modal-close");
  const utilBody = document.getElementById("utility-modal-body");
  const tvLibBtn = document.getElementById("tv-library-btn");
  const tvDlBtn = document.getElementById("tv-downloads-btn");

  if (tvLibBtn) {
    tvLibBtn.addEventListener("click", () => {
      playConfirm();
      openUtilityModal("library");
    });
  }
  if (tvDlBtn) {
    tvDlBtn.addEventListener("click", () => {
      playConfirm();
      openUtilityModal("downloads");
    });
  }
  if (utilClose) {
    utilClose.addEventListener("click", () => {
      playBack();
      closeUtilityModal();
    });
  }
  if (utilModal) {
    utilModal.addEventListener("click", (e) => {
      if (e.target === utilModal) {
        playBack();
        closeUtilityModal();
      }
    });
  }
  if (utilBody) {
    utilBody.addEventListener("input", (e) => {
      if (activeUtilityTab !== "library" || e.target.id !== "utility-library-search") return;
      libraryQuery = e.target.value;
      libraryPage = 0;
      renderUtilityLibrary();
    });
    utilBody.addEventListener("click", async (e) => {
      const deleteButton = e.target.closest("[data-util-delete-idx]");
      if (deleteButton) {
        const entry = tvLibraryCache[Number(deleteButton.dataset.utilDeleteIdx)];
        if (entry) confirmDeleteGame(entry.consoleId, entry.game, entry.match, () => openUtilityModal("library", { keepPage: true }));
        return;
      }
      const libBtn = e.target.closest("[data-util-lib-idx]");
      if (libBtn) {
        const entry = tvLibraryCache[Number(libBtn.dataset.utilLibIdx)];
        if (entry) {
          playConfirm();
          closeUtilityModal();
          openGameModal(entry.consoleId, entry.game);
        }
        return;
      }
      const actBtn = e.target.closest("[data-util-action]");
      if (!actBtn) return;
      const act = actBtn.dataset.utilAction;
      if (act === "clear-library-search") {
        libraryQuery = "";
        libraryPage = 0;
        const input = document.getElementById("utility-library-search");
        if (input) input.value = "";
        renderUtilityLibrary();
        if (input) focusElement(input, { silent: true });
      } else if (act === "open-library" || act === "open-downloads") {
        playConfirm();
        await openUtilityModal(act === "open-library" ? "library" : "downloads");
      } else if (act === "open-settings") {
        playConfirm();
        closeUtilityModal();
        openSidebar();
      } else if (act === "library-prev" || act === "library-next") {
        libraryPage += act === "library-next" ? 1 : -1;
        await openUtilityModal("library", { keepPage: true });
      } else if (act === "cancel-dl") {
        playSwitch();
        await cancelDownloadItem(actBtn.dataset.dlId);
        renderUtilityDownloads();
      } else if (act === "clear-dl") {
        playSwitch();
        clearCompletedDownloads();
        renderUtilityDownloads();
      } else if (act === "sync-lib") {
        playConfirm();
        showToast("Iniciando rescan da biblioteca do VideoGame...");
        await syncLocalLibrary({ triggerRescan: true });
        openUtilityModal("library", { keepPage: true });
      }
    });
  }
}

async function executeGameModalAction(act) {
  if (!activeGameModal || !act) return;
  const { consoleId, game } = activeGameModal;

  if (act === "download") {
    playConfirm();
    await downloadGame(consoleId, game);
  } else if (act === "copy") {
    playConfirm();
    const url = getDownloadUrl(consoleId, game);
    try {
      await navigator.clipboard.writeText(url);
      showToast("Link copiado para a área de transferência!");
    } catch {
      showToast("Não foi possível copiar o link.");
    }
  } else if (act === "fav") {
    playConfirm();
    const key = getGameKey(consoleId, game);
    const nowFav = toggleFavorite(consoleId, game._favoriteKey || key);
    showToast(nowFav ? "Adicionado aos favoritos!" : "Removido dos favoritos.");
    openGameModal(consoleId, game);
    renderMobileGames();
  } else if (act === "hash") {
    const localMatch = matchLocalRom(consoleId, game);
    if (!localMatch) return;
    const modalRequest = activeGameModal;
    playConfirm();
    const hashResultEl = document.getElementById("game-modal-hash-result");
    if (hashResultEl) {
      hashResultEl.classList.remove("hidden");
      hashResultEl.innerHTML = `<span class="sb-desc">Calculando hashes (CRC32, MD5, SHA-1)...</span>`;
    }
    try {
      const res = await verifyLocalRomHash(consoleId, localMatch);
      if (activeGameModal !== modalRequest) return;
      if (!hashResultEl) return;
      if (!res || !res.ok) {
        hashResultEl.innerHTML = `<span style="color:#f87171;">Falha ao calcular hash: ${escapeHtml(res?.error || "arquivo inacessível ou > 64 MB")}</span>`;
        return;
      }
      const matchNotice = res.hashMatch
        ? `<div style="color:var(--accent);font-weight:700;margin-top:4px;">✓ Correspondência verificada no banco Hasheous</div>`
        : `<div class="sb-desc" style="margin-top:4px;">Sem correspondência exata no banco Hasheous.</div>`;

      hashResultEl.innerHTML = `
        <div><strong>Tamanho:</strong> ${formatBytes(res.size || localMatch?.localSize || 0)} (${(res.size || 0).toLocaleString("pt-BR")} bytes)</div>
        <div><strong>CRC32:</strong> ${escapeHtml(res.crc32 || "-")}</div>
        <div><strong>MD5:</strong> ${escapeHtml(res.md5 || "-")}</div>
        <div><strong>SHA-1:</strong> ${escapeHtml(res.sha1 || "-")}</div>
        ${matchNotice}
      `;
    } catch (err) {
      if (activeGameModal !== modalRequest) return;
      if (hashResultEl) {
        hashResultEl.innerHTML = `<span style="color:#f87171;">Erro: ${escapeHtml(err?.message || "falha na verificação")}</span>`;
      }
    }
  } else if (act === "delete") {
    const localMatch = matchLocalRom(consoleId, game);
    if (localMatch) {
      playSwitch();
      confirmDeleteGame(consoleId, game, localMatch, () => {
        openGameModal(consoleId, game);
        renderMobileGames();
      });
    }
  }
}

/* ==========================================================================
   GAMEPAD & D-PAD INPUT ROUTING
   ========================================================================== */

function handleInputAction(action) {
  const modalOpen = isAnyModalOpen();
  const sidebarOpen = isSidebarOpen();

  // Photo zoom lightbox owns L3, Back, and Left/Right photo cycling exclusively.
  if (isPhotoZoomOpen()) {
    if (action === "zoomPhoto" || action === "back") {
      lastLayerDismissedAt = Date.now();
      playBack();
      closePhotoLightbox();
    } else if (action === "left") {
      if (stepPhotoLightbox(-1)) playMove();
    } else if (action === "right") {
      if (stepPhotoLightbox(1)) playMove();
    }
    return;
  }

  if (action === "zoomPhoto") {
    if (isGameModalOpen() && !isConfirmModalOpen() && activeModalPhotos.length > 0) {
      playConfirm();
      openPhotoLightbox(activeModalPhotoIndex);
    }
    return;
  }

  // Inside Game Details Modal, cursor navigates ONLY gallery photos; all other actions use controller shortcuts.
  if (isGameModalOpen() && !isConfirmModalOpen()) {
    switch (action) {
      case "up":
      case "down":
      case "left":
      case "right": {
        const moved = focusMove(action);
        if (moved) playMove();
        break;
      }
      case "confirm":
        triggerRumble(45, 0.2, 0.3);
        executeGameModalAction("download");
        break;
      case "search":
        executeGameModalAction("fav");
        break;
      case "menu":
        executeGameModalAction("copy");
        break;
      case "prevTab":
        executeGameModalAction("hash");
        break;
      case "nextTab":
        executeGameModalAction("delete");
        break;
      case "back":
        lastLayerDismissedAt = Date.now();
        playBack();
        closeGameModal();
        break;
      default:
        break;
    }
    return;
  }

  // In Mobile mode, only handle back/menu shortcuts when modals or sidebar are open
  if (currentEffectiveMode === "mobile" && !modalOpen && !sidebarOpen && action !== "toggleDownloaded" && action !== "cycleRepository") {
    return;
  }

  switch (action) {
    case "cycleRepository": {
      if (modalOpen || sidebarOpen) break;
      const options = getRepositoryOptions(currentConsoleId, currentGames);
      const index = options.findIndex(option => option.id === getRepositoryFilter(currentConsoleId));
      const next = options[(index + 1) % options.length];
      setRepositoryFilter(currentConsoleId, next.id);
      playSwitch();
      showToast(`Repositório: ${next.label}`);
      break;
    }
    case "toggleDownloaded": {
      if (modalOpen || sidebarOpen) break;
      const hideDownloaded = getSettings().catalogVisibility !== "available";
      updateSetting("catalogVisibility", hideDownloaded ? "available" : "all");
      playSwitch();
      showToast(hideDownloaded ? "Jogos baixados ocultos" : "Exibindo todos os jogos");
      break;
    }
    case "up":
    case "down":
    case "left":
    case "right": {
      const cur = document.activeElement;
      if (
        (action === "left" || action === "right") &&
        cur &&
        cur.tagName === "INPUT" &&
        cur.type === "range"
      ) {
        const step = Number(cur.step) || 0.05;
        const min = cur.min !== "" ? Number(cur.min) : 0;
        const max = cur.max !== "" ? Number(cur.max) : 1;
        const val = Number(cur.value) || 0;
        const next = Math.min(max, Math.max(min, Number((val + (action === "right" ? step : -step)).toFixed(4))));
        if (next !== val) {
          cur.value = String(next);
          cur.dispatchEvent(new Event("input", { bubbles: true }));
          cur.dispatchEvent(new Event("change", { bubbles: true }));
          playMove();
        }
        break;
      }
      const moved = focusMove(action);
      if (moved) playMove();
      break;
    }
    case "confirm": {
      const cur = getCurrentFocused();
      if (cur) {
        triggerRumble(45, 0.2, 0.3);
        cur.click();
      }
      break;
    }
    case "back": {
      if (modalOpen || sidebarOpen) lastLayerDismissedAt = Date.now();
      if (isConfirmModalOpen()) {
        playBack();
        closeConfirmModal();
      } else if (isGameModalOpen()) {
        playBack();
        closeGameModal();
      } else if (isUtilityModalOpen()) {
        playBack();
        closeUtilityModal();
      } else if (isSearchModalOpen()) {
        playBack();
        closeSearchModal();
      } else if (sidebarOpen) {
        playBack();
        closeSidebar();
      } else if (Date.now() - lastLayerDismissedAt > 300 && typeof window.__lemuroidExit === "function") {
        playBack();
        window.__lemuroidExit();
      }
      break;
    }
    case "search": {
      if (isUtilityModalOpen()) {
        if (activeUtilityTab === "library") {
          const input = document.getElementById("utility-library-search");
          if (input) { focusElement(input, { silent: true }); input.click(); }
        }
        break;
      }
      if (!sidebarOpen && !isGameModalOpen() && !isConfirmModalOpen()) {
        playSwitch();
        if (isSearchModalOpen()) closeSearchModal();
        else openSearchModal();
      }
      break;
    }
    case "menu": {
      if (!modalOpen && !isConfirmModalOpen()) {
        playSwitch();
        if (sidebarOpen) closeSidebar();
        else if (currentEffectiveMode === "tv") openUtilityModal("menu");
        else openSidebar();
      }
      break;
    }
    case "prevTab": {
      if (sidebarOpen) cycleSidebarTab(-1);
      else if (!modalOpen && currentEffectiveMode === "tv") cycleTvConsole(-1);
      break;
    }
    case "nextTab": {
      if (sidebarOpen) cycleSidebarTab(1);
      else if (!modalOpen && currentEffectiveMode === "tv") cycleTvConsole(1);
      break;
    }
    case "library": {
      if (!sidebarOpen && !isGameModalOpen() && !isConfirmModalOpen()) {
        playSwitch();
        if (isUtilityModalOpen() && activeUtilityTab === "library") closeUtilityModal();
        else openUtilityModal("library");
      }
      break;
    }
    case "downloads": {
      if (!sidebarOpen && !isGameModalOpen() && !isConfirmModalOpen()) {
        playSwitch();
        if (isUtilityModalOpen() && activeUtilityTab === "downloads") closeUtilityModal();
        else openUtilityModal("downloads");
      }
      break;
    }
    default:
      break;
  }
}

/* ==========================================================================
   BOOTSTRAP
   ========================================================================== */

async function prepareDashboard() {
  window.__lemuroidDispatchAction = (action) => handleInputAction(action);
  window.__lemuroidSetRightStickY = (value) => setRightStickY(value);
  window.__lemuroidTrimImageMemory = () => {
    trimTvThumbnails();
    trimMobileThumbnails();
  };
  window.__lemuroidReloadSettings = () => reloadSettingsFromStorage();
  window.__lemuroidSyncLibrary = () => syncLocalLibrary().catch(() => {});
  window.addEventListener("blur", stopRightStickScroll);
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) stopRightStickScroll();
  });
  // Android Back must dismiss the active layer before leaving the dashboard.
  window.__lemuroidHandleBack = () => {
    if (!isAnyModalOpen() && !isSidebarOpen()) {
      // Android and Gamepad API may report the same physical B press.
      return Date.now() - lastLayerDismissedAt < 250;
    }
    handleInputAction("back");
    return true;
  };
  syncAppMode(getSettings());
  initStorageStatus();

  window.addEventListener("resize", () => {
    if (getSettings().mode === "auto") {
      syncAppMode(getSettings());
    }
  });

  subscribeSettings((nextSettings) => {
    refreshStorageStatus();
    syncAppMode(nextSettings);
    renderTvPrompts();
    refreshMobileCatalog();
    if (currentEffectiveMode === "tv" && !isSidebarOpen() && !isAnyModalOpen()) {
      renderTvGameGrid();
    }
  });

  initSidebar({
    onToast: showToast,
    onClose: () => {
      if (currentEffectiveMode === "tv") refreshFocus({ silent: true });
    },
    onSourcesChanged: async () => {
      invalidateCatalogCache();
      consoles = await loadConsoles();
      const nextConsole =
        consoles.find((c) => c.id === currentConsoleId)?.id || consoles[0]?.id || "snes";
      await selectConsole(nextConsole);
    },
  });

  initMobileView({
    onSelectConsole: selectConsole,
    onOpenSidebar: () => openSidebar(),
    onOpenGameModal: openGameModal,
    onDownloadGame: downloadGame,
    onDeleteGame: confirmDeleteGame,
    onFindVersions: async (cid, query) => {
      if (cid && cid !== "local" && cid !== currentConsoleId) {
        await selectConsole(cid);
      }
      openSearchModal(query || "");
    },
    onToast: showToast,
  });

  initTvView({
    onSelectConsole: selectConsole,
    onOpenSidebar: () => openUtilityModal("menu"),
    onOpenSearchModal: openSearchModal,
    onOpenGameModal: openGameModal,
    onToast: showToast,
  });

  bindModalEvents();

  updateTvGamepadIndicator(getConnectedGamepads());
  onGamepadConnectionChange((pads) => {
    updateTvGamepadIndicator(pads);
    if (pads.length > 0) {
      showToast(`Controle conectado: ${pads[0].id.slice(0, 28)}`);
    }
  });
  startInputLoop(handleInputAction);

  let observedLibraryRevision = -1;
  subscribeLibrarySync((snapshot) => {
    if (snapshot?.revision === observedLibraryRevision) return;
    observedLibraryRevision = snapshot?.revision;
    invalidateMobileLibrary();
    refreshMobileCatalog();
    if (currentEffectiveMode === "tv" && !isSidebarOpen() && !isAnyModalOpen()) {
      renderTvGameGrid();
    }
  });
  initDownloadQueueBridge();
  subscribeDownloadQueue(() => {
    refreshStorageStatus();
    const active = getActiveDownloadCount();
    const tvBadge = document.getElementById("tv-dl-badge");
    if (tvBadge) {
      tvBadge.textContent = String(active);
      tvBadge.classList.toggle("hidden", active === 0);
    }
    if (isUtilityModalOpen() && activeUtilityTab === "downloads") {
      renderUtilityDownloads();
      refreshFocus({ silent: true });
    }
  });
  syncLocalLibrary().catch(() => {});
  // Room can finish indexing after the first WebView snapshot. Refresh the local
  // view without rescanning storage or waiting for remote catalogue requests.
  setInterval(() => {
    if (!document.hidden) syncLocalLibrary().catch(() => {});
  }, 15000);
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) syncLocalLibrary().catch(() => {});
  });

  try {
    consoles = await loadConsoles();
    const defaultConsole =
      consoles.find((c) => c.id === "snes")?.id || consoles[0]?.id || "snes";
    await selectConsole(defaultConsole);
  } catch (err) {
    playError();
    showToast(`Erro ao carregar lista de consoles: ${err?.message || "verifique data/consoles.json"}`);
  }

}

/** Android injects the complete SAF/config bridge asynchronously after page load. */
function waitForNativeBridge() {
  const isReady = () => Boolean(window.Capacitor?.Plugins?.LocadouraNative);
  if (typeof window === "undefined" || !window.LemuroidLocadoraNative || isReady()) {
    return Promise.resolve();
  }
  return new Promise((resolve, reject) => {
    let watchdog = null;
    const cleanup = () => {
      window.removeEventListener("lemuroid-native-ready", onReady);
      if (watchdog !== null) clearTimeout(watchdog);
    };
    const onReady = () => {
      if (!isReady()) return;
      cleanup();
      resolve();
    };
    window.addEventListener("lemuroid-native-ready", onReady);
    watchdog = setTimeout(() => {
      cleanup();
      reject(new Error("A ponte Android não ficou pronta. Feche e abra novamente a Locadora."));
    }, 30000);
    // Also handle a bridge completed immediately before the listener was installed.
    onReady();
  });
}

async function bootstrap() {
  try {
    await waitForNativeBridge();
    reloadSettingsFromStorage();
    await prepareDashboard();
  } catch (err) {
    console.error("Locadora initialization failed", err);
    try {
      showToast(`Erro ao preparar a Locadora: ${err?.message || "tente abrir novamente"}`);
    } catch (_) {
      // Android Back remains available even if an incomplete DOM cannot show a toast.
    }
  } finally {
    const splashEl = document.getElementById("app-splash");
    if (splashEl) {
      requestAnimationFrame(() => {
        splashEl.classList.add("is-hidden");
        splashEl.setAttribute("aria-hidden", "true");
        const hideSplash = () => {
          if (splashEl.classList.contains("is-hidden")) {
            splashEl.style.display = "none";
          }
        };
        splashEl.addEventListener("transitionend", hideSplash, { once: true });
        setTimeout(hideSplash, 350);
      });
    }
  }
}

if (typeof document !== "undefined") {
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", bootstrap);
  } else {
    bootstrap();
  }
}

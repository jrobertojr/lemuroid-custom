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
} from "./views-mobile.js";
import {
  initTvView,
  setTvData,
  renderTvPrompts,
  renderTvGameGrid,
  updateTvGamepadIndicator,
  cycleTvConsole,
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

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

export async function downloadGame(consoleId, game) {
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
  setStorageConsole(consoleId);
  setMobileData({ consoles, consoleId, loading: true });
  setTvData({ consoles, consoleId, loading: true });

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

function isAnyModalOpen() {
  return isSearchModalOpen() || isGameModalOpen() || isUtilityModalOpen() || isConfirmModalOpen();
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
    if (visibility === "available" && matchLocalRom(currentConsoleId, g)) continue;
    if (visibility === "downloaded" && !matchLocalRom(currentConsoleId, g)) continue;
    if (searchModalRegion !== "all" && g.region !== searchModalRegion) continue;
    if (searchModalSource !== "all" && (g._sourceId || "bundled") !== searchModalSource) continue;
    if (q) {
      const hay = `${g.title || ""} ${g.rom || ""} ${g.file || ""} ${g.maker || ""}`.toLowerCase();
      if (!hay.includes(q)) continue;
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

export function openGameModal(consoleId, game) {
  setStorageConsole(consoleId);
  const modal = document.getElementById("game-modal");
  const titleEl = document.getElementById("game-modal-title");
  const bodyEl = document.getElementById("game-modal-body");
  if (!modal || !bodyEl || !game) return;

  activeGameModal = { consoleId, game };
  modal.setAttribute("data-focus-scope", "modal");
  modal.classList.remove("hidden");

  const key = getGameKey(consoleId, game);
  const fav = isFavorite(consoleId, key);
  const art = getArtUrls(consoleId, game);
  const dlUrl = getDownloadUrl(consoleId, game);
  const consoleMeta = consoles.find((c) => c.id === consoleId);
  const clones = (consoleMeta?.isMame || consoleId === "mame") ? findMameClones(game) : [];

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
    ? `<p class="sb-desc" style="color:var(--accent);font-weight:700;margin-bottom:8px;">✓ ${
        localMatch.kind === "mod" || localMatch.kind === "variant"
          ? "Já baixado (Mod / Tradução)"
          : "Já baixado no aparelho"
      }: <code>${escapeHtml(localMatch.localName)}</code></p>`
    : "";

  const boxFallback = art.boxFallbackUrl ? `data-fallback-src="${escapeHtml(art.boxFallbackUrl)}"` : "";
  const snapFallback = art.snapFallbackUrl ? `data-fallback-src="${escapeHtml(art.snapFallbackUrl)}"` : "";

  bodyEl.innerHTML = `
    <div class="game-modal-hero">
      ${
        art.boxUrl || art.snapUrl
          ? `<div class="game-modal-art-pair">
              ${art.boxUrl ? `<img style="object-fit:contain;" src="${escapeHtml(art.boxUrl)}" ${boxFallback} alt="Capa" onerror="if(this.dataset.fallbackSrc){var f=this.dataset.fallbackSrc;this.removeAttribute('data-fallback-src');this.src=f;}else{this.style.display='none';}" />` : ""}
              ${art.snapUrl ? `<img style="object-fit:contain;" src="${escapeHtml(art.snapUrl)}" ${snapFallback} alt="Print" onerror="if(this.dataset.fallbackSrc){var f=this.dataset.fallbackSrc;this.removeAttribute('data-fallback-src');this.src=f;}else{this.style.display='none';}" />` : ""}
            </div>`
          : ""
      }
      <div style="flex:1;min-width:220px;">
        ${localBanner}
        <div class="mobile-game-meta" style="margin-bottom:10px;">
          ${metaBadges.join("")}
        </div>
        <p class="sb-desc" style="word-break:break-all;">Destino: <code>${escapeHtml(getSettings().consoleFolders?.[consoleId] || `${getSettings().folders.games}/${consoleId}`)}</code></p>
        <div id="game-modal-metadata" class="game-modal-metadata">
          <span class="sb-desc">Carregando sinopse e metadados...</span>
        </div>
      </div>
    </div>

    <div class="game-modal-actions">
      <button
        type="button"
        class="tv-primary-btn"
        data-modal-action="download"
        data-focus-default="${!localMatch}"
        data-focusable="true"
        data-focus-group="modal-game"
      >⬇ Baixar Agora</button>
      <button
        type="button"
        class="tv-secondary-btn"
        data-modal-action="copy"
        data-focusable="true"
        data-focus-group="modal-game"
      >🔗 Copiar Link</button>
      <button
        type="button"
        class="tv-secondary-btn"
        data-modal-action="fav"
        data-focusable="true"
        data-focus-group="modal-game"
      >${fav ? "★ Remover Favorito" : "☆ Favoritar"}</button>
      ${
        localMatch
          ? `<button
              type="button"
              class="tv-secondary-btn"
              data-modal-action="hash"
              data-focusable="true"
              data-focus-group="modal-game"
            >🔍 Verificar Hash</button>
            <button
              type="button"
              class="tv-secondary-btn"
              data-modal-action="delete"
              data-focusable="true"
              data-focus-group="modal-game"
              style="color:#f87171;border-color:rgba(248,113,113,0.4);"
            >🗑️ Excluir do Aparelho</button>`
          : ""
      }
    </div>

    <div id="game-modal-hash-result" class="game-modal-hash-result hidden"></div>

    ${
      clones.length > 0
        ? `
      <div>
        <h3 class="sb-group-title" style="margin-bottom:8px;">Versões & Clones (${clones.length})</h3>
        <div class="game-modal-clones-list">
          ${clones
            .slice(0, 25)
            .map(
              (c) => `
            <button
              type="button"
              class="clone-row"
              data-clone-rom="${escapeHtml(c.rom)}"
              data-focusable="true"
              data-focus-group="modal-game"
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
  `;

  // Fetch enriched metadata asynchronously
  fetchEnrichedMetadata(consoleId, game, localMatch)
    .then((meta) => {
      if (activeGameModal?.game !== game || activeGameModal?.consoleId !== consoleId) return;
      const metaContainer = document.getElementById("game-modal-metadata");
      if (!metaContainer) return;

      if (!meta || !meta.ok) {
        metaContainer.innerHTML = `<span class="sb-desc">Sinopse indisponível no momento.</span>`;
        return;
      }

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
      if (activeGameModal?.game !== game || activeGameModal?.consoleId !== consoleId) return;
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
  setStorageConsole(currentConsoleId);
  const modal = document.getElementById("game-modal");
  if (!modal || modal.classList.contains("hidden")) return;
  modal.classList.add("hidden");
  modal.removeAttribute("data-focus-scope");
  activeGameModal = null;
  if (currentEffectiveMode === "tv") {
    renderTvGameGrid();
    refreshFocus({ silent: true });
  }
}

let activeUtilityTab = null; // "menu" | "library" | "downloads" | null
let utilityModalSeq = 0;
let tvLibraryCache = [];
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

  const reqSeq = ++utilityModalSeq;
  if (titleEl) titleEl.textContent = "Minha Biblioteca (Todos os Consoles)";
  if (!keepPage || !tvLibraryCache.length) bodyEl.innerHTML = `<p class="sb-desc">Sincronizando biblioteca local...</p>`;
  const res = await getUnifiedLibrary(consoles, loadConsoleGames, loadConsoleArt);
  if (reqSeq !== utilityModalSeq || activeUtilityTab !== "library" || modal.classList.contains("hidden")) {
    return;
  }
  tvLibraryCache = res.items || [];
  libraryPage = Math.min(libraryPage, Math.max(0, Math.ceil(tvLibraryCache.length / LIBRARY_PAGE_SIZE) - 1));

  if (tvLibraryCache.length === 0) {
    bodyEl.innerHTML = `
      <p class="sb-desc">${res.error ? escapeHtml(res.error) : "Nenhum jogo indexado. Configure a pasta de jogos na Tela Inicial e sincronize a biblioteca."}</p>
      <button type="button" class="sb-btn-secondary" data-util-action="sync-lib" data-focusable="true" data-focus-group="modal-utility" style="margin-top:10px;">🔄 Sincronizar Agora</button>
    `;
    focusContent();
    return;
  }

  bodyEl.innerHTML = `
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
  focusContent();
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
    gameBody.addEventListener("click", async (e) => {
      if (!activeGameModal) return;
      const { consoleId, game } = activeGameModal;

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
      const act = actionBtn.dataset.modalAction;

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
        const nowFav = toggleFavorite(consoleId, key);
        showToast(nowFav ? "Adicionado aos favoritos!" : "Removido dos favoritos.");
        openGameModal(consoleId, game);
        renderMobileGames();
      } else if (act === "hash") {
        playConfirm();
        const localMatch = matchLocalRom(consoleId, game);
        const hashResultEl = document.getElementById("game-modal-hash-result");
        if (hashResultEl) {
          hashResultEl.classList.remove("hidden");
          hashResultEl.innerHTML = `<span class="sb-desc">Calculando hashes (CRC32, MD5, SHA-1)...</span>`;
        }
        try {
          const res = await verifyLocalRomHash(consoleId, localMatch);
          if (activeGameModal?.game !== game || activeGameModal?.consoleId !== consoleId) return;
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
      if (act === "open-library" || act === "open-downloads") {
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
        openUtilityModal("library");
      }
    });
  }
}

/* ==========================================================================
   GAMEPAD & D-PAD INPUT ROUTING
   ========================================================================== */

function handleInputAction(action) {
  const modalOpen = isAnyModalOpen();
  const sidebarOpen = isSidebarOpen();

  // In Mobile mode, only handle back/menu shortcuts when modals or sidebar are open
  if (currentEffectiveMode === "mobile" && !modalOpen && !sidebarOpen && action !== "toggleDownloaded") {
    return;
  }

  switch (action) {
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
  window.__lemuroidReloadSettings = () => reloadSettingsFromStorage();
  window.__lemuroidSyncLibrary = () => syncLocalLibrary().catch(() => {});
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

async function bootstrap() {
  try {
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

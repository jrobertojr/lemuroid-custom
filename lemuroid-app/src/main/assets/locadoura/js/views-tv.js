/**
 * 10-Foot Console Dashboard view for Locadoura (#tv-view).
 * Features dynamic Hero Backdrop on D-Pad focus, horizontal Console Rail,
 * windowed Game Grid (only cards focusable), and live Controller Button Prompts.
 */

import { getSettings, updateSetting } from "./state.js";
import {
  getGameKey,
  getArtUrls,
  formatBytes,
} from "./catalog.js";
import { getButtonLabels } from "./gamepad.js";
import { playConfirm, playSwitch } from "./sound.js";
import { focusFirst, focusElement, refreshFocus, getCurrentFocused } from "./focus-engine.js";
import { matchLocalRom } from "./library-sync.js";
import { getRepositoryFilter, setRepositoryFilter, getRepositoryOptions, matchesRepository, subscribeRepositoryFilter } from "./repository-filter.js";

const TV_BATCH_SIZE = 24;
// Bound spatial-navigation scans and artwork nodes even for very large consoles.
const TV_WINDOW_SIZE = 240;
const VISIBILITY_LABELS = { all: "Todos", available: "Não baixados", downloaded: "Baixados" };

let consolesList = [];
let activeConsoleId = "snes";
let gamesList = [];
let filteredGames = [];
let windowStart = 0;
let renderedCount = 0;
let pagingObserver = null;
let thumbObserver = null;
let appendPending = false;
let renderedVisibility = "all";
let renderedRepository = "all";
let repositorySubscribed = false;
let isLoading = false;
let selectedHeroGame = null;
let cachedGridColumns = 0;

function getGridColumns(gameGrid) {
  if (cachedGridColumns > 0) return cachedGridColumns;
  const cols = typeof getComputedStyle === "function"
    ? getComputedStyle(gameGrid).gridTemplateColumns.split(" ").filter(Boolean).length
    : 5;
  cachedGridColumns = Math.max(1, cols);
  return cachedGridColumns;
}

let callbacks = {
  onSelectConsole: null,
  onOpenSidebar: null,
  onOpenSearchModal: null,
  onOpenGameModal: null,
  onToast: null,
};

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function getEls() {
  return {
    activeConsolePill: document.getElementById("tv-active-console"),
    gamepadIndicator: document.getElementById("tv-gamepad-indicator"),
    searchBtn: document.getElementById("tv-search-btn"),
    menuBtn: document.getElementById("tv-menu-btn"),
    heroBackdrop: document.getElementById("tv-hero-backdrop"),
    heroBadges: document.getElementById("tv-hero-badges"),
    heroTitle: document.getElementById("tv-hero-title"),
    heroSubtitle: document.getElementById("tv-hero-subtitle"),
    heroPrimaryBtn: document.getElementById("tv-hero-primary-btn"),
    heroSecondaryBtn: document.getElementById("tv-hero-secondary-btn"),
    heroCover: document.getElementById("tv-hero-cover"),
    heroPrint: document.getElementById("tv-hero-print"),
    consoleRail: document.getElementById("tv-console-rail"),
    shelfTitle: document.getElementById("tv-shelf-title"),
    shelfCount: document.getElementById("tv-shelf-count"),
    gameGrid: document.getElementById("tv-game-grid"),
    promptsList: document.getElementById("tv-prompts-list"),
  };
}

function ensureMobileSwitchButton() {
  // Auto-detection handles TV/Mobile mode seamlessly; no manual switch button needed.
  const existing = document.getElementById("tv-mode-mobile-btn");
  if (existing) existing.remove();
}

export function updateTvGamepadIndicator(connectedPads = []) {
  const { gamepadIndicator } = getEls();
  if (!gamepadIndicator) return;
  const isConnected = connectedPads.length > 0;
  gamepadIndicator.dataset.connected = isConnected ? "true" : "false";
  const label = gamepadIndicator.querySelector(".gp-label");
  if (label) {
    label.textContent = isConnected
      ? `Controle: ${connectedPads[0].id.slice(0, 24)}`
      : "Controle: Teclado";
  }
}

export function renderTvPrompts() {
  const labels = getButtonLabels(getSettings().gamepadStyle);
  for (const [id, glyph, text] of [
    ["tv-dashboard-back", labels.back, "Central"],
    ["tv-search-btn", labels.search, "Buscar"],
    ["tv-hero-primary-btn", labels.confirm, "Ver detalhes"],
  ]) {
    const button = document.getElementById(id);
    if (button) button.innerHTML = `${glyph.svg}<span>${text}</span>`;
  }
  const menu = document.getElementById("tv-menu-btn");
  if (menu) {
    const badge = document.getElementById("tv-dl-badge");
    const count = badge?.textContent || "0";
    const hidden = !badge || badge.classList.contains("hidden");
    menu.innerHTML = `${labels.menu.svg}<span>Menu</span><span id="tv-dl-badge" class="badge badge-accent${hidden ? " hidden" : ""}">${escapeHtml(count)}</span>`;
  }
}

export function updateTvHero(game) {
  const { heroTitle, heroSubtitle, heroPrimaryBtn } = getEls();
  selectedHeroGame = game || null;
  if (heroPrimaryBtn) heroPrimaryBtn.disabled = !game;
  if (!game) {
    if (heroTitle) heroTitle.textContent = "Selecione um jogo";
    if (heroSubtitle) heroSubtitle.textContent = "Use o direcional para navegar pelo catálogo.";
    return;
  }
  const key = getGameKey(activeConsoleId, game);
  if (heroTitle) heroTitle.textContent = game.title || key;
  const consoleMeta = consolesList.find((c) => c.id === activeConsoleId);
  const local = matchLocalRom(activeConsoleId, game);
  if (heroSubtitle) {
    heroSubtitle.textContent = [
      consoleMeta?.shortName || consoleMeta?.name || activeConsoleId,
      game.region,
      game.size ? formatBytes(game.size) : "Tamanho não informado",
      local ? (local.kind === "mod" || local.kind === "variant" ? "Baixado · Mod / PT-BR" : "Já baixado") : game._downloadBlockedReason ? "Download restrito no servidor" : "Disponível para baixar",
    ].filter(Boolean).join(" · ");
  }
}

export function updateTvHeroForElement(el) {
  if (!el || !el.dataset || el.dataset.tvGameIdx === undefined) return;
  const idx = Number(el.dataset.tvGameIdx);
  const game = gamesList[idx];
  if (game) {
    updateTvHero(game);
  }
}

export function renderTvConsoleRail({ resetScroll = true } = {}) {
  const { consoleRail, activeConsolePill, shelfTitle } = getEls();
  const activeMeta = consolesList.find((c) => c.id === activeConsoleId);

  if (activeConsolePill) {
    activeConsolePill.textContent = activeMeta ? activeMeta.name : activeConsoleId;
  }
  if (shelfTitle) {
    shelfTitle.textContent = activeMeta ? `Estante — ${activeMeta.shortName || activeMeta.name}` : "Catálogo";
  }

  if (!consoleRail) return;
  const labels = getButtonLabels(getSettings().gamepadStyle);
  const existingCards = [...consoleRail.querySelectorAll("[data-tv-console-id]")];
  if (!resetScroll && existingCards.length) {
    // Source chunks update counts without replacing a rail being navigated.
    const previousFocus = consoleRail.contains(document.activeElement) ? document.activeElement : null;
    const previousScroll = consoleRail.scrollLeft;
    const byId = new Map(existingCards.map((card) => [card.dataset.tvConsoleId, card]));
    const ids = new Set(consolesList.map((console) => console.id));
    for (const card of existingCards) {
      if (!ids.has(card.dataset.tvConsoleId)) card.remove();
    }
    const trailingHint = consoleRail.querySelector(".tv-rail-hint:last-child");
    for (let index = 0; index < consolesList.length; index++) {
      const console = consolesList[index];
      let card = byId.get(console.id);
      if (!card) {
        card = document.createElement("button");
        card.type = "button";
        card.tabIndex = -1;
        card.className = "tv-console-card";
        card.dataset.tvConsoleId = console.id;
        const name = document.createElement("span");
        const count = document.createElement("span");
        count.className = "badge";
        card.append(name, count);
      }
      card.classList.toggle("is-active", console.id === activeConsoleId);
      const spans = card.querySelectorAll("span");
      spans[0].textContent = console.shortName || console.name;
      spans[1].textContent = Number(console.count || 0) === 0 && console.isRemoteOnly && !console._loaded
        ? "Online" : Number(console.count || 0).toLocaleString("pt-BR");
      const current = consoleRail.querySelectorAll("[data-tv-console-id]")[index];
      if (current !== card) consoleRail.insertBefore(card, current || trailingHint);
    }
    // Reordering existing nodes can blur native focus; restore only that rail's focus.
    if (previousFocus && consoleRail.contains(previousFocus) && document.activeElement !== previousFocus) {
      previousFocus.focus({ preventScroll: true });
    }
    consoleRail.scrollLeft = previousScroll;
    return;
  }
  consoleRail.innerHTML =
    `<span class="tv-rail-hint" aria-hidden="true">${labels.prevTab.svg}</span>` +
    consolesList
      .map((c) => {
        const active = c.id === activeConsoleId;
        return `
          <button
            type="button"
            tabindex="-1"
            class="tv-console-card ${active ? "is-active" : ""}"
            data-tv-console-id="${escapeHtml(c.id)}"
          >
            <span>${escapeHtml(c.shortName || c.name)}</span>
            <span class="badge">${Number(c.count || 0) === 0 && c.isRemoteOnly && !c._loaded ? "Online" : Number(c.count || 0).toLocaleString("pt-BR")}</span>
          </button>
        `;
      })
      .join("") +
    `<span class="tv-rail-hint" aria-hidden="true">${labels.nextTab.svg}</span>`;

  // Auto-scroll the horizontal console rail so the active console is always centered and visible on TV.
  const activeCard = consoleRail.querySelector(".tv-console-card.is-active");
  if (activeCard && resetScroll) {
    requestAnimationFrame(() => {
      const targetLeft = Math.max(
        0,
        activeCard.offsetLeft - (consoleRail.clientWidth - activeCard.offsetWidth) / 2
      );
      consoleRail.scrollLeft = targetLeft;
      if (typeof activeCard.scrollIntoView === "function") {
        activeCard.scrollIntoView({ behavior: "auto", inline: "center", block: "nearest" });
      }
    });
  }
  const tvStage = document.getElementById("tv-stage");
  if (resetScroll && tvStage) tvStage.scrollTop = 0;
  const tvGrid = document.getElementById("tv-game-grid");
  if (resetScroll && tvGrid) tvGrid.scrollTop = 0;
}

function visibilityMode() {
  const value = getSettings().catalogVisibility;
  return Object.prototype.hasOwnProperty.call(VISIBILITY_LABELS, value) ? value : "all";
}

function ensureVisibilityButton(gameGrid) {
  let button = document.getElementById("tv-catalog-visibility");
  if (!button) {
    button = document.createElement("button");
    button.id = "tv-catalog-visibility";
    button.type = "button";
    button.tabIndex = -1;
    button.className = "tv-top-btn tv-catalog-visibility";
    button.dataset.focusable = "true";
    button.dataset.focusGroup = "tv-filters";
    button.addEventListener("click", () => {
      const modes = Object.keys(VISIBILITY_LABELS);
      windowStart = 0;
      renderedCount = 0;
      gameGrid.scrollTop = 0;
      updateSetting("catalogVisibility", modes[(modes.indexOf(visibilityMode()) + 1) % modes.length]);
      renderTvGameGrid();
    });
    const slot = document.getElementById("tv-catalog-filter-slot");
    if (slot) slot.appendChild(button);
    else gameGrid.before(button);
  }
  const filterGlyph = getButtonLabels(getSettings().gamepadStyle).filter || { svg: "SELECT" };
  button.innerHTML = `${filterGlyph.svg}<span>${VISIBILITY_LABELS[visibilityMode()]}</span>`;
  button.title = "SELECT / View / Share / − ou H: ocultar baixados ou mostrar todos";
  button.setAttribute("aria-label", `Exibir: ${VISIBILITY_LABELS[visibilityMode()]}. Alterar filtro de jogos baixados`);
}

function ensureRepositoryButton(gameGrid) {
  const options = getRepositoryOptions(activeConsoleId, gamesList);
  const selected = getRepositoryFilter(activeConsoleId);
  const label = options.find((option) => option.id === selected)?.label || selected;
  let button = document.getElementById("tv-repository-filter");
  if (!button) {
    button = document.createElement("button");
    button.id = "tv-repository-filter";
    button.type = "button";
    button.tabIndex = -1;
    button.className = "tv-top-btn tv-repository-filter";
    button.dataset.focusable = "true";
    button.dataset.focusGroup = "tv-filters";
    button.addEventListener("click", () => {
      const currentOptions = getRepositoryOptions(activeConsoleId, gamesList);
      if (currentOptions.length < 2) return;
      const index = currentOptions.findIndex((option) => option.id === getRepositoryFilter(activeConsoleId));
      playSwitch();
      setRepositoryFilter(activeConsoleId, currentOptions[(Math.max(0, index) + 1) % currentOptions.length].id);
    });
    const slot = document.getElementById("tv-catalog-filter-slot");
    if (slot) slot.appendChild(button);
    else gameGrid.before(button);
  }
  button.innerHTML = `<span class="tv-repository-shortcut" aria-hidden="true">R3</span><span>Repositório: ${escapeHtml(label)}</span>`;
  button.title = `R3 / R: alternar repositório. Atual: ${label}`;
  button.setAttribute("aria-label", `Repositório: ${label}. R3 para alternar entre as fontes deste console`);
}

function cardMarkup(entries, startFilteredPos = 0) {
  // CRITICAL: Only the .tv-game-card button itself has data-focusable="true".
  // Inner badges, titles, and images MUST NOT have data-focusable="true".
  const consoleMeta = consolesList.find((c) => c.id === activeConsoleId);
  return entries
    .map(({ game, index: globalIdx }, offset) => {
      const key = getGameKey(activeConsoleId, game);
      const art = getArtUrls(activeConsoleId, game);
      const thumbUrl = art.boxUrl || art.snapUrl;
      const thumbFallback = art.boxFallbackUrl || art.snapFallbackUrl;
      const localMatch = matchLocalRom(activeConsoleId, game);
      const localPill = localMatch ? `<span class="tv-downloaded-mark" aria-hidden="true">✓</span>` : game._downloadBlockedReason ? `<span class="tv-downloaded-mark" aria-hidden="true">🔒</span>` : "";
      const accessibleMeta = [game.title || key, game.region, game.size ? formatBytes(game.size) : "", localMatch ? "Já baixado" : game._downloadBlockedReason ? "Download restrito no servidor" : "Disponível para baixar", consoleMeta?.archNote].filter(Boolean).join(", ");

      return `
        <button
          type="button"
          class="tv-game-card"
          aria-label="${escapeHtml(accessibleMeta)}"
          data-tv-game-idx="${globalIdx}"
          data-tv-game-key="${escapeHtml(key)}"
          data-tv-filtered-pos="${startFilteredPos + offset}"
          data-focusable="true"
          data-focus-group="tv-games"
        >
          <div class="tv-game-thumb-wrap">
            ${localPill}
            ${
              thumbUrl
                ? `<img class="tv-game-thumb" style="object-fit:contain;" data-src="${escapeHtml(thumbUrl)}" ${thumbFallback ? `data-fallback-src="${escapeHtml(thumbFallback)}"` : ""} alt="" loading="lazy" decoding="async" onerror="if(this.dataset.fallbackSrc){var f=this.dataset.fallbackSrc;this.removeAttribute('data-fallback-src');this.dataset.src=f;this.src=f;}else if(this.getAttribute('src')){this.dataset.failed='1';this.style.display='none';}" />`
                : `<div class="tv-game-thumb-placeholder" aria-hidden="true">🎮</div>`
            }
          </div>
          <div class="tv-game-body">
            <h3 class="tv-game-title">${escapeHtml(game.title || key)}</h3>

          </div>
        </button>
      `;
    })
    .join("");

}

const BLANK_IMG_URI = "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7";

function unloadThumbImage(img) {
  if (!img || !img.getAttribute("src")) return;
  img.src = BLANK_IMG_URI;
  img.removeAttribute("src");
}

function observeTvThumbnails(gameGrid) {
  if (typeof IntersectionObserver !== "function" || typeof gameGrid.querySelectorAll !== "function") return;
  const imgs = gameGrid.querySelectorAll("img.tv-game-thumb[data-src]");
  if (!imgs || imgs.length === 0) return;
  if (!thumbObserver) {
    const root = getComputedStyle(gameGrid).overflowY.match(/auto|scroll/)
      ? gameGrid : document.getElementById("tv-stage");
    thumbObserver = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        const img = entry.target;
        if (!img || !img.dataset) continue;
        if (entry.isIntersecting) {
          if (img.dataset.failed === "1") continue;
          const desired = img.dataset.src;
          if (desired && img.getAttribute("src") !== desired) {
            img.src = desired;
          }
        } else if (img.getAttribute("src")) {
          // Release decoded GPU/Skia bitmap memory for off-screen cards; cash/ disk cache reloads instantly.
          unloadThumbImage(img);
        }
      }
    }, { root, rootMargin: "80px 0px 80px 0px" });
  }
  for (const img of imgs) {
    if (!img.dataset.thumbObserved) {
      img.dataset.thumbObserved = "1";
      thumbObserver.observe(img);
    }
  }
}

export function trimTvThumbnails() {
  const gameGrid = document.getElementById("tv-game-grid");
  if (!gameGrid || typeof gameGrid.querySelectorAll !== "function") return;
  const bounds = typeof gameGrid.getBoundingClientRect === "function" ? gameGrid.getBoundingClientRect() : null;
  const imgs = gameGrid.querySelectorAll("img.tv-game-thumb[src]");
  for (const img of imgs) {
    if (!bounds || typeof img.getBoundingClientRect !== "function") continue;
    const rect = img.getBoundingClientRect();
    if (rect.bottom < bounds.top - 40 || rect.top > bounds.bottom + 40) {
      unloadThumbImage(img);
    }
  }
}

function updatePagingControls(gameGrid) {
  observeTvThumbnails(gameGrid);
  let controls = gameGrid.querySelector(".tv-catalog-paging");
  if (!controls) {
    controls = document.createElement("div");
    controls.className = "tv-catalog-paging";
    gameGrid.append(controls);
  }
  const end = windowStart + renderedCount;
  const total = filteredGames.length;
  const nextAction = renderedCount < TV_WINDOW_SIZE ? "more" : "next";
  const nextLabel = nextAction === "more" ? "Carregar mais" : "Próximos títulos ▶";
  // Keep the load button node while appending: a focused fallback never disappears.
  let previous = controls.querySelector('[data-tv-page="prev"]');
  if (windowStart > 0 && !previous) {
    previous = document.createElement("button");
    previous.type = "button";
    previous.className = "tv-top-btn";
    previous.dataset.tvPage = "prev";
    previous.dataset.focusable = "true";
    previous.dataset.focusGroup = "tv-games";
    previous.textContent = "◀ Títulos anteriores";
    controls.prepend(previous);
  } else if (windowStart === 0) previous?.remove();
  let next = controls.querySelector('[data-tv-page="more"], [data-tv-page="next"], [data-tv-complete]');
  if (end < total) {
    if (!next) {
      next = document.createElement("button");
      next.type = "button";
      next.className = "tv-top-btn";
      next.dataset.focusable = "true";
      next.dataset.focusGroup = "tv-games";
      controls.append(next);
    }
    delete next.dataset.tvComplete;
    next.dataset.tvPage = nextAction;
    next.textContent = nextLabel;
    next.disabled = false;
  } else if (next) {
    // Keep keyboard focus valid when the last manual batch is appended.
    next.textContent = "Todos os títulos desta lista carregados";
    next.removeAttribute("data-tv-page");
    next.dataset.tvComplete = "true";
  }
  const { shelfCount } = getEls();
  if (shelfCount) shelfCount.textContent = total
    ? `${windowStart + 1}–${end} de ${total.toLocaleString("pt-BR")} títulos`
    : "0 títulos";
  pagingObserver?.disconnect();
  if (next?.dataset.tvPage === "more" && typeof IntersectionObserver === "function") {
    const root = getComputedStyle(gameGrid).overflowY.match(/auto|scroll/)
      ? gameGrid : document.getElementById("tv-stage");
    pagingObserver = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) scheduleAppend();
    }, { root, rootMargin: "0px 0px 200px 0px" });
    pagingObserver.observe(next);
  }
}

function appendBatch() {
  const { gameGrid } = getEls();
  if (!gameGrid || isLoading || renderedCount >= TV_WINDOW_SIZE) return;
  const end = Math.min(filteredGames.length - windowStart, TV_WINDOW_SIZE, renderedCount + TV_BATCH_SIZE);
  if (end <= renderedCount) return;
  const controls = gameGrid.querySelector(".tv-catalog-paging");
  const html = cardMarkup(filteredGames.slice(windowStart + renderedCount, windowStart + end), windowStart + renderedCount);
  if (controls) controls.insertAdjacentHTML("beforebegin", html);
  else gameGrid.insertAdjacentHTML("beforeend", html);
  renderedCount = end;
  updatePagingControls(gameGrid);
  // Appended cards are discovered by the focus engine without replacing existing nodes.
  // Refresh only a focus already in this grid; never steal it from a modal or header.
  if (gameGrid.contains(document.activeElement)) refreshFocus({ silent: true, scroll: false });
}

function scheduleAppend() {
  if (appendPending) return;
  appendPending = true;
  requestAnimationFrame(() => {
    appendPending = false;
    appendBatch();
  });
}

export function renderTvGameGrid() {
  const { shelfCount, gameGrid } = getEls();
  if (!gameGrid) return;
  pagingObserver?.disconnect();
  thumbObserver?.disconnect();
  thumbObserver = null;
  ensureVisibilityButton(gameGrid);
  ensureRepositoryButton(gameGrid);
  if (isLoading) {
    if (shelfCount) shelfCount.textContent = "Carregando...";
    gameGrid.innerHTML = `<div class="tv-game-card" style="padding:20px;"><strong>Carregando títulos...</strong></div>`;
    return;
  }
  const focused = gameGrid.contains(document.activeElement) ? document.activeElement : null;
  const oldIndex = Number(focused?.dataset.tvGameIdx);
  const focusedKey = focused?.dataset.tvGameKey ?? null;
  const oldPosition = filteredGames.findIndex((entry) => entry.index === oldIndex);
  const oldScroll = gameGrid.scrollTop;
  const mode = visibilityMode();
  renderedVisibility = mode;
  renderedRepository = getRepositoryFilter(activeConsoleId);
  filteredGames = [];
  for (let index = 0; index < gamesList.length; index++) {
    const game = gamesList[index];
    if (matchesRepository(activeConsoleId, game) && (mode === "all" || Boolean(matchLocalRom(activeConsoleId, game)) === (mode === "downloaded"))) {
      filteredGames.push({ game, index });
    }
  }
  let targetPosition = focusedKey === null ? -1 : filteredGames.findIndex(({ game }) => getGameKey(activeConsoleId, game) === focusedKey);
  if (targetPosition < 0 && focused) targetPosition = Math.max(0, Math.min(oldPosition, filteredGames.length - 1));
  if (targetPosition >= 0 && (targetPosition < windowStart || targetPosition >= windowStart + TV_WINDOW_SIZE)) {
    windowStart = Math.floor(targetPosition / TV_WINDOW_SIZE) * TV_WINDOW_SIZE;
  }
  if (windowStart >= filteredGames.length) windowStart = 0;
  renderedCount = Math.min(TV_WINDOW_SIZE, filteredGames.length - windowStart,
    Math.max(TV_BATCH_SIZE, renderedCount, targetPosition >= 0 ? targetPosition - windowStart + 1 : 0));
  const pageItems = filteredGames.slice(windowStart, windowStart + renderedCount);
  gameGrid.innerHTML = pageItems.length ? cardMarkup(pageItems, windowStart)
    : `<div class="tv-catalog-empty"><strong>Nenhum título neste filtro</strong><p>Altere os filtros de jogos baixados ou de repositório para consultar os outros jogos.</p></div>`;
  updatePagingControls(gameGrid);
  gameGrid.scrollTop = oldScroll;
  const targetIndex = filteredGames[targetPosition]?.index;
  const retained = focused && targetIndex !== undefined
    ? gameGrid.querySelector(`[data-tv-game-idx="${targetIndex}"]`) : null;
  if (retained) focusElement(retained, { scroll: false, silent: true });
  else if (focused) focusElement(document.getElementById("tv-catalog-visibility"), { scroll: false, silent: true });
  const hero = retained ? gamesList[targetIndex]
    : pageItems.some(({ game }) => game === selectedHeroGame) ? selectedHeroGame : pageItems[0]?.game;
  updateTvHero(hero || null);
}

export function setTvData({ consoles, consoleId, games, loading, reset = false }) {
  const changedConsole = typeof consoleId === "string" && consoleId !== activeConsoleId;
  if (changedConsole || reset) {
    windowStart = 0;
    renderedCount = 0;
    filteredGames = [];
    const { gameGrid } = getEls();
    if (gameGrid) gameGrid.scrollTop = 0;
  }
  const extending = !changedConsole && !reset && !isLoading && loading !== true
    && Array.isArray(games) && games.length >= gamesList.length && renderedCount > 0
    && renderedVisibility === visibilityMode()
    && renderedRepository === getRepositoryFilter(activeConsoleId)
    && gamesList.every((game, index) => game === games[index]);
  const oldLength = gamesList.length;
  if (Array.isArray(consoles)) consolesList = consoles;
  if (typeof consoleId === "string") activeConsoleId = consoleId;
  if (Array.isArray(games)) {
    gamesList = games;
  }
  if (typeof loading === "boolean") isLoading = loading;
  if (isLoading) updateTvHero(null);

  renderTvConsoleRail({ resetScroll: changedConsole || reset });
  if (extending) {
    const mode = visibilityMode();
    for (let index = oldLength; index < gamesList.length; index++) {
      const game = gamesList[index];
      if (matchesRepository(activeConsoleId, game) && (mode === "all" || Boolean(matchLocalRom(activeConsoleId, game)) === (mode === "downloaded"))) {
        filteredGames.push({ game, index });
      }
    }
    const { gameGrid } = getEls();
    if (gameGrid) {
      ensureRepositoryButton(gameGrid);
      // A newly arrived catalogue chunk must not replace cards being navigated.
      if (renderedCount < TV_BATCH_SIZE) appendBatch();
      else updatePagingControls(gameGrid);
    }
  } else renderTvGameGrid();
}

export function cycleTvConsole(delta) {
  if (consolesList.length === 0) return;
  const idx = consolesList.findIndex((c) => c.id === activeConsoleId);
  const nextIdx = (Math.max(0, idx) + delta + consolesList.length) % consolesList.length;
  const nextConsole = consolesList[nextIdx];
  if (nextConsole && nextConsole.id !== activeConsoleId) {
    playSwitch();
    callbacks.onSelectConsole?.(nextConsole.id);
  }
}

function bindEvents() {
  document.getElementById("tv-dashboard-back")?.addEventListener("click", () => {
    if (typeof window.__lemuroidExit === "function") window.__lemuroidExit();
    else window.history.back();
  });
  const {
    searchBtn,
    menuBtn,
    heroPrimaryBtn,
    heroSecondaryBtn,
    consoleRail,
    gameGrid,
  } = getEls();

  if (searchBtn) {
    searchBtn.addEventListener("click", () => {
      playSwitch();
      callbacks.onOpenSearchModal?.();
    });
  }

  if (menuBtn) {
    menuBtn.addEventListener("click", () => {
      playSwitch();
      callbacks.onOpenSidebar?.();
    });
  }

  if (heroPrimaryBtn) {
    heroPrimaryBtn.addEventListener("click", () => {
      if (!selectedHeroGame) return;
      playConfirm();
      callbacks.onOpenGameModal?.(activeConsoleId, selectedHeroGame);
    });
  }

  if (heroSecondaryBtn) {
    heroSecondaryBtn.addEventListener("click", () => {
      if (!selectedHeroGame) return;
      playConfirm();
      callbacks.onOpenGameModal?.(activeConsoleId, selectedHeroGame);
    });
  }

  if (consoleRail) {
    consoleRail.addEventListener("click", (e) => {
      const card = e.target.closest("[data-tv-console-id]");
      if (!card) return;
      const nextId = card.dataset.tvConsoleId;
      if (nextId && nextId !== activeConsoleId) {
        playSwitch();
        callbacks.onSelectConsole?.(nextId);
      }
    });
  }

  if (gameGrid) {
    gameGrid.addEventListener("click", (e) => {
      const pageBtn = e.target.closest("[data-tv-page]");
      if (pageBtn) {
        playSwitch();
        if (pageBtn.dataset.tvPage === "more") {
          appendBatch();
          return;
        }
        windowStart = pageBtn.dataset.tvPage === "next"
          ? windowStart + TV_WINDOW_SIZE : Math.max(0, windowStart - TV_WINDOW_SIZE);
        renderedCount = 0;
        // Page transitions deliberately reset focus, unlike incremental batches.
        pageBtn.blur();
        renderTvGameGrid();
        gameGrid.scrollTop = 0;
        const tvStage = document.getElementById("tv-stage");
        if (tvStage) tvStage.scrollTop = 0;
        focusFirst(gameGrid, { silent: true });
        return;
      }

      const card = e.target.closest("[data-tv-game-idx]");
      if (!card) return;
      const idx = Number(card.dataset.tvGameIdx);
      const game = gamesList[idx];
      if (!game) return;
      playConfirm();
      updateTvHero(game);
      callbacks.onOpenGameModal?.(activeConsoleId, game);
    });

    if (typeof window !== "undefined" && typeof window.addEventListener === "function") {
      window.addEventListener("resize", () => {
        cachedGridColumns = 0;
      });
    }

    gameGrid.addEventListener("focusin", (e) => {
      const card = e.target.closest("[data-tv-game-idx]");
      if (card) {
        // Native Tab/pointer focus and controller focus must agree before prefetching a row.
        if (typeof getCurrentFocused !== "function" || card !== getCurrentFocused()) {
          focusElement(card, { scroll: false, silent: true });
        }
        updateTvHeroForElement(card);
        const posAttr = card.dataset.tvFilteredPos;
        const position = posAttr !== undefined
          ? Number(posAttr)
          : filteredGames.findIndex((entry) => entry.index === Number(card.dataset.tvGameIdx));
        const columns = getGridColumns(gameGrid);
        if (position >= windowStart + renderedCount - columns * 2) scheduleAppend();
      }
    });
  }
}

export function initTvView(opts = {}) {
  callbacks = { ...callbacks, ...opts };
  if (!repositorySubscribed) {
    repositorySubscribed = true;
    subscribeRepositoryFilter((consoleId) => {
      if (consoleId && consoleId !== activeConsoleId) return;
      windowStart = 0;
      renderedCount = 0;
      const { gameGrid } = getEls();
      if (gameGrid) gameGrid.scrollTop = 0;
      renderTvGameGrid();
    });
  }
  ensureMobileSwitchButton();
  renderTvPrompts();
  bindEvents();
}

/**
 * Slide-over Options Sidebar for Locadoura.
 * Manages 6 sections: modo, som, temas, controle, pastas, embreve.
 * All interactive elements carry data-focusable="true" for full TV D-pad navigation.
 */

import {
  THEMES,
  SOUND_PROFILES,
  GAMEPAD_STYLES,
  SOON_TOOLS,
  getSettings,
  updateSetting,
  updateFolderSetting,
  updateConsoleFolderSetting,
  clearAllConsoleFolderSettings,
  resetSettings,
  resolveEffectiveMode,
} from "./state.js";
import { loadConsoles, formatBytes } from "./catalog.js";
import { ALL_SYSTEMS, getBuiltInSourceMeta, getRepoConfigSafe, probeAndIdentifyRepository } from "./sources.js";
import { syncLocalLibrary, getSyncStatus } from "./library-sync.js";
import { playConfirm, playBack, playSwitch, testSound } from "./sound.js";
import { getConnectedGamepads, triggerRumble, getButtonLabels } from "./gamepad.js";
import { focusFirst, refreshFocus } from "./focus-engine.js";

const TAB_ORDER = ["pastas", "fontes", "som", "controle"];

const THEME_SWATCHES = {
  clean: ["#f8fafc", "#2563eb", "#0f172a"],
  retro80s: ["#120726", "#ff2a85", "#00f0ff"],
  nextgen: ["#0a0e1a", "#38bdf8", "#818cf8"],
  cyber: ["#050806", "#22c55e", "#f59e0b"],
  handheld: ["#2b3325", "#8bac0f", "#0f380f"],
};

const FOLDER_META = [
  {
    key: "cache",
    label: "Pasta de Cache",
    hint: "Miniaturas, capas, prints e índices offline.",
  },
  {
    key: "games",
    label: "Pasta de Jogos / ROMs",
    hint: "Destino padrão dos downloads por console.",
  },
  {
    key: "temp",
    label: "Pasta de Conversão / Temp",
    hint: "Área temporária para futuras conversões CHD/CSO.",
  },
  {
    key: "saves",
    label: "Pasta de Saves / Backups",
    hint: "Diretório para backups de saves e configurações.",
  },
];

let activeTab = "pastas";
let isOpen = false;
let consoleFoldersSubmenuOpen = false;
let cachedConsoles = [];
let testerRafId = null;
let onToastCb = null;
let onCloseCb = null;
let onSourcesChangedCb = null;
let cachedRepoConfig = null;
let isAddingCustomSource = false;
let screenscraperFormOpen = false;
let steamgriddbFormOpen = false;

async function refreshRepoConfig() {
  try {
    const res = await getRepoConfigSafe();
    if (res) cachedRepoConfig = res;
  } catch {
    // Keep fallback
  }
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function getElements() {
  return {
    sidebar: document.getElementById("sidebar"),
    overlay: document.getElementById("sidebar-overlay"),
    closeBtn: document.getElementById("sidebar-close-btn"),
    tabsNav: document.getElementById("sidebar-tabs"),
    content: document.getElementById("sidebar-content"),
  };
}

function showNotice(msg) {
  if (typeof onToastCb === "function") {
    onToastCb(msg);
  }
}

function stopGamepadTesterLoop() {
  if (testerRafId !== null && typeof cancelAnimationFrame === "function") {
    cancelAnimationFrame(testerRafId);
    testerRafId = null;
  }
}

function startGamepadTesterLoop() {
  stopGamepadTesterLoop();
  if (!isOpen || activeTab !== "controle") return;

  const tick = () => {
    if (!isOpen || activeTab !== "controle") {
      testerRafId = null;
      return;
    }

    const statusEl = document.getElementById("sb-gamepad-status-text");
    const gridEl = document.getElementById("sb-gamepad-tester-grid");
    const pads = getConnectedGamepads();

    if (statusEl) {
      if (pads.length > 0) {
        statusEl.textContent = `Conectado: ${pads[0].id}`;
        statusEl.dataset.connected = "true";
      } else {
        statusEl.textContent = "Nenhum controle físico conectado (usando teclado)";
        statusEl.dataset.connected = "false";
      }
    }

    if (gridEl) {
      const pressedSet = new Set(pads.length > 0 ? pads[0].pressedButtons : []);
      const pills = gridEl.querySelectorAll("[data-gp-btn]");
      for (const pill of pills) {
        const idx = Number(pill.dataset.gpBtn);
        pill.classList.toggle("is-pressed", pressedSet.has(idx));
      }
    }

    testerRafId = requestAnimationFrame(tick);
  };

  testerRafId = requestAnimationFrame(tick);
}

function renderModoTab(settings) {
  const effective = resolveEffectiveMode(settings.mode);
  const modes = [
    { id: "auto", label: "Automático", desc: "Detecta tela larga / TV ou toque automaticamente." },
    { id: "mobile", label: "Modo Mobile", desc: "Interface compacta otimizada para toque vertical." },
    { id: "tv", label: "Modo TV (Console)", desc: "Dashboard 10-foot com Hero e navegação D-Pad." },
  ];

  return `
    <div class="sb-section">
      <div>
        <h3 class="sb-group-title">Modo de Exibição</h3>
        <p class="sb-desc">Modo ativo neste momento: <strong>${effective === "tv" ? "TV (Console)" : "Mobile"}</strong></p>
      </div>
      <div class="sb-theme-grid">
        ${modes
          .map(
            (m) => `
          <button
            type="button"
            class="sb-theme-card ${settings.mode === m.id ? "is-active" : ""}"
            data-action="set-mode"
            data-value="${m.id}"
            data-focusable="true"
            data-focus-group="sidebar"
          >
            <div>
              <strong>${m.label}</strong>
              <p class="sb-desc">${m.desc}</p>
            </div>
            <span class="badge ${settings.mode === m.id ? "badge-accent" : ""}">
              ${settings.mode === m.id ? "Ativo" : "Selecionar"}
            </span>
          </button>
        `
          )
          .join("")}
      </div>
    </div>
  `;
}

function renderSomTab(settings) {
  const volPct = Math.round((settings.soundVolume ?? 0.65) * 100);
  return `
    <div class="sb-section">
      <div class="sb-row">
        <div>
          <h3 class="sb-group-title">Sons de Navegação</h3>
          <p class="sb-desc">Efeitos sonoros ao mover o foco e confirmar ações.</p>
        </div>
        <input
          id="sb-sound-enabled"
          class="sb-toggle"
          type="checkbox"
          ${settings.soundEnabled ? "checked" : ""}
          data-action="toggle-sound"
          data-focusable="true"
          data-focus-group="sidebar"
        />
      </div>

      <div class="sb-slider-row">
        <div class="sb-slider-head">
          <label for="sb-sound-volume">Volume</label>
          <span id="sb-sound-volume-val">${volPct}%</span>
        </div>
        <input
          id="sb-sound-volume"
          class="sb-range"
          type="range"
          min="0"
          max="100"
          step="5"
          value="${volPct}"
          data-action="set-volume"
          data-focusable="true"
          data-focus-group="sidebar"
        />
      </div>

      <div>
        <h3 class="sb-group-title">Perfil Sonoro</h3>
        <div class="sb-theme-grid" style="margin-top:8px;">
          ${SOUND_PROFILES.map(
            (p) => `
            <button
              type="button"
              class="sb-theme-card ${settings.soundProfile === p.id ? "is-active" : ""}"
              data-action="set-sound-profile"
              data-value="${p.id}"
              data-focusable="true"
              data-focus-group="sidebar"
            >
              <div>
                <strong>${escapeHtml(p.name)}</strong>
                <p class="sb-desc">${escapeHtml(p.description)}</p>
              </div>
              <span class="badge ${settings.soundProfile === p.id ? "badge-accent" : ""}">
                ${settings.soundProfile === p.id ? "Ativo" : "Usar"}
              </span>
            </button>
          `
          ).join("")}
        </div>
      </div>

      <button
        type="button"
        class="sb-btn"
        data-action="test-sound"
        data-focusable="true"
        data-focus-group="sidebar"
      >🔊 Testar Som</button>
    </div>
  `;
}

function renderTemasTab(settings) {
  return `
    <div class="sb-section">
      <div>
        <h3 class="sb-group-title">Temas Visuais</h3>
        <p class="sb-desc">Cada tema transforma cores, tipografia, bordas e atmosfera.</p>
      </div>
      <div class="sb-theme-grid">
        ${THEMES.map((t) => {
          const swatches = THEME_SWATCHES[t.id] || ["#111", "#38bdf8", "#fff"];
          const active = settings.theme === t.id;
          return `
            <button
              type="button"
              class="sb-theme-card ${active ? "is-active" : ""}"
              data-action="set-theme"
              data-value="${t.id}"
              data-focusable="true"
              data-focus-group="sidebar"
            >
              <div>
                <strong>${escapeHtml(t.name)}</strong>
                <p class="sb-desc">${escapeHtml(t.description)}</p>
              </div>
              <div style="display:flex;align-items:center;gap:8px;">
                <div class="sb-theme-swatch">
                  ${swatches.map((c) => `<span style="background:${c}"></span>`).join("")}
                </div>
                <span class="badge ${active ? "badge-accent" : ""}">${active ? "Ativo" : escapeHtml(t.badge)}</span>
              </div>
            </button>
          `;
        }).join("")}
      </div>
    </div>
  `;
}

function renderControleTab(settings) {
  const dzPct = Math.round((settings.deadzone ?? 0.25) * 100);
  const testerButtons = [
    { idx: 0, label: "A / ✕" },
    { idx: 1, label: "B / ○" },
    { idx: 2, label: "X / □" },
    { idx: 3, label: "Y / △" },
    { idx: 12, label: "▲ Up" },
    { idx: 13, label: "▼ Down" },
    { idx: 14, label: "◀ Left" },
    { idx: 15, label: "▶ Right" },
    { idx: 4, label: "L1 / LB" },
    { idx: 5, label: "R1 / RB" },
    { idx: 8, label: "Select" },
    { idx: 9, label: "Start" },
  ];

  return `
    <div class="sb-section">
      <img
        src="assets/img/controller-hero.jpg"
        alt="Controle Gamepad"
        class="sb-controller-hero"
        style="width:100%;max-height:140px;object-fit:contain;border-radius:var(--radius-md);background:var(--bg-card);border:1px solid var(--border-color);"
        onerror="this.style.display='none'"
      />
      <div>
        <h3 class="sb-group-title">Estilo dos Ícones em Tela</h3>
        <div class="sb-pill-group" style="margin-top:8px;">
          ${GAMEPAD_STYLES.map(
            (g) => `
            <button
              type="button"
              class="sb-pill-btn ${settings.gamepadStyle === g.id ? "is-active" : ""}"
              data-action="set-gamepad-style"
              data-value="${g.id}"
              data-focusable="true"
              data-focus-group="sidebar"
            >${escapeHtml(g.name)}</button>
          `
          ).join("")}
        </div>
      </div>

      <div class="sb-row">
        <div>
          <strong>Analógico como D-Pad</strong>
          <p class="sb-desc">Permite navegar com o direcional analógico esquerdo.</p>
        </div>
        <input
          class="sb-toggle"
          type="checkbox"
          ${settings.analogAsDpad ? "checked" : ""}
          data-action="toggle-analog"
          data-focusable="true"
          data-focus-group="sidebar"
        />
      </div>

      <div class="sb-slider-row">
        <div class="sb-slider-head">
          <label for="sb-deadzone">Zona Morta (Deadzone)</label>
          <span id="sb-deadzone-val">${dzPct}%</span>
        </div>
        <input
          id="sb-deadzone"
          class="sb-range"
          type="range"
          min="15"
          max="60"
          step="5"
          value="${dzPct}"
          data-action="set-deadzone"
          data-focusable="true"
          data-focus-group="sidebar"
        />
      </div>

      <div class="sb-row">
        <div>
          <strong>Vibração Háptica</strong>
          <p class="sb-desc">Pulso leve ao confirmar ações no controle.</p>
        </div>
        <input
          class="sb-toggle"
          type="checkbox"
          ${settings.rumbleEnabled ? "checked" : ""}
          data-action="toggle-rumble"
          data-focusable="true"
          data-focus-group="sidebar"
        />
      </div>

      <button
        type="button"
        class="sb-btn-secondary"
        data-action="test-rumble"
        data-focusable="true"
        data-focus-group="sidebar"
      >🎮 Testar Vibração</button>

      <div>
        <h3 class="sb-group-title">Testador ao Vivo</h3>
        <div id="sb-gamepad-status-text" class="sb-gamepad-status" style="margin-top:8px;">
          Verificando controles...
        </div>
        <div id="sb-gamepad-tester-grid" class="sb-tester-grid" style="margin-top:8px;">
          ${testerButtons
            .map(
              (b) =>
                `<div class="sb-tester-pill" data-gp-btn="${b.idx}">${escapeHtml(b.label)}</div>`
            )
            .join("")}
        </div>
      </div>
    </div>
  `;
}

function resolveFolderPlanForConsole(consoleId, settings) {
  const rootPath = (window.__lemuroidGlobalRomPath || settings.folders?.games || "Pasta Global").replace(/\/+$/, "");
  const plan = window.__lemuroidFolderPlan?.[consoleId.toLowerCase()];
  if (plan) {
    return {
      folder: plan.folder || consoleId.toUpperCase(),
      fullPath: plan.fullPath || `${rootPath}/${plan.folder || consoleId.toUpperCase()}`,
      source: plan.source || "suggested",
    };
  }
  const custom = settings.consoleFolders?.[consoleId];
  if (custom) {
    return { folder: custom, fullPath: custom.includes("/") ? custom : `${rootPath}/${custom}`, source: "custom" };
  }
  const fallback = consoleId.toUpperCase();
  return { folder: fallback, fullPath: `${rootPath}/${fallback}`, source: "suggested" };
}

function renderFontesTab(settings) {
  const config = cachedRepoConfig || {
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
    apiConfig: {
      wikipediaEnabled: true,
      hasheousEnabled: true,
      screenscraperEnabled: false,
      screenscraperHasAuth: false,
      screenscraperUser: "",
      steamgriddbEnabled: false,
      steamgriddbHasKey: false,
    },
  };

  const builtIns = typeof getBuiltInSourceMeta === "function" ? getBuiltInSourceMeta() : [];
  const enabledBuiltIns = config.enabledBuiltIns || {};
  const customSources = Array.isArray(config.customSources) ? config.customSources : [];
  const apiConfig = config.apiConfig || {};
  const allSystems = Array.isArray(ALL_SYSTEMS) && ALL_SYSTEMS.length > 0 ? ALL_SYSTEMS : cachedConsoles;

  return `
    <div class="sb-section">
      <!-- Seção 1: Meus Repositórios (Cadastro, Auto-Identificação e Remoção) -->
      <div>
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <div>
            <h3 class="sb-group-title">Meus Repositórios (${customSources.length})</h3>
            <p class="sb-desc">Adicione URLs de diretórios HTTP (com ou sem subpastas), RomM, WebDAV ou manifestos JSON. Eles somam automaticamente na Locadora.</p>
          </div>
          <button
            type="button"
            class="sb-btn"
            data-action="toggle-add-custom-source"
            data-focusable="true"
            data-focus-group="sidebar"
          >${isAddingCustomSource ? "✕ Cancelar" : "+ Adicionar Repositório"}</button>
        </div>

        ${
          isAddingCustomSource
            ? `
          <div class="sb-form-card" style="margin-top:10px;">
            <strong>Cadastrar e Identificar Repositório</strong>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-url">URL do Repositório (http:// ou https://)</label>
              <input id="cs-url" class="sb-input" type="url" placeholder="http://192.168.1.100:8080/roms/" data-focusable="true" data-focus-group="sidebar" />
            </div>
            <div style="display:flex;gap:8px;flex-wrap:wrap;">
              <button
                type="button"
                class="sb-btn-secondary"
                data-action="probe-custom-source"
                data-focusable="true"
                data-focus-group="sidebar"
                style="width:100%;"
              >🔍 Ler e Identificar URL Automaticamente</button>
            </div>
            <div id="cs-probe-status" class="sb-desc" style="display:none;padding:8px 10px;border-radius:8px;background:rgba(255,255,255,0.06);border:1px solid var(--border-color);"></div>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-type">Tipo de Repositório</label>
              <select id="cs-type" class="sb-select" data-focusable="true" data-focus-group="sidebar">
                <option value="http_autoindex">HTTP Diretório / Pastas (Nginx, Caddy, Apache, HTML)</option>
                <option value="repo_json">Catálogo JSON (Manifesto Locadora / URL)</option>
                <option value="romm">RomM (Servidor Self-Hosted API REST)</option>
                <option value="webdav">WebDAV (Nextcloud / NAS / RetroNAS)</option>
              </select>
            </div>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-name">Nome do Repositório</label>
              <input id="cs-name" class="sb-input" type="text" placeholder="Ex: Meu NAS / Servidor LAN" data-focusable="true" data-focus-group="sidebar" />
            </div>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-console">Sistema / Console</label>
              <select id="cs-console" class="sb-select" data-focusable="true" data-focus-group="sidebar">
                <option value="">Detectar automaticamente (Multi-sistema / Pastas)</option>
                ${allSystems.map((c) => `<option value="${escapeHtml(c.id)}">${escapeHtml(c.name || c.shortName || c.id)}</option>`).join("")}
              </select>
            </div>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-user">Usuário (Opcional / HTTP Basic)</label>
              <input id="cs-user" class="sb-input" type="text" placeholder="Opcional" data-focusable="true" data-focus-group="sidebar" />
            </div>
            <div class="sb-form-group">
              <label class="sb-form-label" for="cs-secret">Senha ou Token (Salvo apenas no aparelho)</label>
              <input id="cs-secret" class="sb-input" type="password" placeholder="Opcional" data-focusable="true" data-focus-group="sidebar" />
            </div>
            <div style="display:flex;gap:8px;justify-content:flex-end;margin-top:6px;">
              <button
                type="button"
                class="sb-btn"
                data-action="save-custom-source"
                data-focusable="true"
                data-focus-group="sidebar"
              >✓ Salvar e Somar na Locadora</button>
            </div>
          </div>
        `
            : ""
        }

        <div style="display:flex;flex-direction:column;gap:8px;margin-top:8px;">
          ${
            customSources.length === 0
              ? `
            <p class="sb-desc" style="font-style:italic;">Nenhum repositório próprio cadastrado ainda. Toque em "+ Adicionar Repositório" para cadastrar.</p>
          `
              : customSources
                  .map(
                    (cs) => `
            <div class="sb-row" style="align-items:flex-start;">
              <div style="flex:1;min-width:0;">
                <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                  <strong>${escapeHtml(cs.name)}</strong>
                  <span class="badge badge-accent">${escapeHtml(cs.type)}</span>
                  <span class="badge">${cs.consoleId ? escapeHtml(cs.consoleId.toUpperCase()) : "MULTI-SISTEMA"}</span>
                  ${cs.hasAuth ? `<span class="badge">🔒 Auth (${escapeHtml(cs.username || "Ativa")})</span>` : ""}
                </div>
                <p class="sb-desc" style="margin-top:4px;word-break:break-all;font-family:monospace;font-size:0.78rem;">${escapeHtml(cs.baseUrl)}</p>
              </div>
              <button
                type="button"
                class="sb-btn-secondary"
                data-action="delete-custom-source"
                data-source-id="${escapeHtml(cs.id)}"
                data-focusable="true"
                data-focus-group="sidebar"
                style="color:#f87171;border-color:rgba(248,113,113,0.4);"
              >🗑️ Remover</button>
            </div>
          `
                  )
                  .join("")
          }
        </div>
      </div>

      <!-- Seção 2: Repositórios Integrados -->
      <div style="margin-top:10px;">
        <h3 class="sb-group-title">Repositórios Integrados</h3>
        <p class="sb-desc">Fontes de catálogos integradas ao app. Disponibilidade e licenças variam por coleção.</p>
      </div>
      <div style="display:flex;flex-direction:column;gap:8px;">
        ${builtIns
          .map((src) => {
            const isEnabled =
              enabledBuiltIns[src.id] !== false &&
              (enabledBuiltIns[src.id] === true || src.defaultEnabled !== false);
            const systemsStr = Array.isArray(src.systems)
              ? src.systems.join(", ").toUpperCase()
              : src.systems || "Vários";
            return `
            <div class="sb-row" style="align-items:flex-start;">
              <div style="flex:1;min-width:0;">
                <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                  <strong>${escapeHtml(src.name)}</strong>
                  ${src.license ? `<span class="badge">${escapeHtml(src.license)}</span>` : ""}
                  <span class="badge badge-accent">${escapeHtml(systemsStr)}</span>
                </div>
                <p class="sb-desc" style="margin-top:4px;">${escapeHtml(src.description)}</p>
              </div>
              <input
                type="checkbox"
                class="sb-toggle"
                data-action="toggle-builtin-source"
                data-source-id="${escapeHtml(src.id)}"
                aria-label="${escapeHtml(src.name)}"
                ${isEnabled ? "checked" : ""}
                data-focusable="true"
                data-focus-group="sidebar"
              />
            </div>
          `;
          })
          .join("")}
      </div>

      <!-- Seção 3: APIs de Capas, Sinopses & Hashes -->
      <div style="margin-top:10px;">
        <h3 class="sb-group-title">APIs de Capas, Sinopses &amp; Hashes</h3>
        <p class="sb-desc">Enriquecimento online de informações e verificação de integridade.</p>
      </div>

      <div style="display:flex;flex-direction:column;gap:8px;">
        <!-- Wikipedia -->
        <div class="sb-row">
          <div>
            <strong>Wikipedia (PT → EN Fallback)</strong>
            <p class="sb-desc">Sinopses em português com validação e fallback rigoroso para inglês.</p>
          </div>
          <input
            type="checkbox"
            class="sb-toggle"
            data-action="toggle-api"
            data-provider="wikipedia"
            ${apiConfig.wikipediaEnabled !== false ? "checked" : ""}
            data-focusable="true"
            data-focus-group="sidebar"
          />
        </div>

        <!-- Hasheous -->
        <div class="sb-row">
          <div>
            <strong>Hasheous Database (CRC32 / MD5 / SHA-1)</strong>
            <p class="sb-desc">Identificação de ROMs verificadas (No-Intro / Redump / TOSEC).</p>
          </div>
          <input
            type="checkbox"
            class="sb-toggle"
            data-action="toggle-api"
            data-provider="hasheous"
            ${apiConfig.hasheousEnabled !== false ? "checked" : ""}
            data-focusable="true"
            data-focus-group="sidebar"
          />
        </div>

        <!-- Libretro CDN -->
        <div class="sb-row" style="background:transparent;border:1px dashed var(--border-color);">
          <div>
            <strong>Libretro Thumbnails CDN</strong>
            <p class="sb-desc">Capas e screenshots oficiais (Cloudflare CDN com fallback GitHub raw).</p>
          </div>
          <span class="badge badge-accent">Automático</span>
        </div>

        <!-- ScreenScraper -->
        <div class="sb-form-card">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <div>
              <strong>ScreenScraper.fr</strong>
              <p class="sb-desc">${apiConfig.screenscraperHasAuth ? `Conectado como: ${escapeHtml(apiConfig.screenscraperUser || "Usuário")}` : "Metadados avançados de jogos e capas comunitárias."}</p>
            </div>
            <button
              type="button"
              class="sb-btn-secondary"
              data-action="toggle-screenscraper-form"
              data-focusable="true"
              data-focus-group="sidebar"
            >${screenscraperFormOpen ? "Fechar" : "Configurar"}</button>
          </div>

          ${
            screenscraperFormOpen
              ? `
            <div style="display:flex;flex-direction:column;gap:8px;margin-top:8px;">
              <div class="sb-form-group">
                <label class="sb-form-label" for="ss-user">Usuário ScreenScraper</label>
                <input id="ss-user" class="sb-input" type="text" value="${escapeHtml(apiConfig.screenscraperUser || "")}" placeholder="Seu login no screenscraper.fr" data-focusable="true" data-focus-group="sidebar" />
              </div>
              <div class="sb-form-group">
                <label class="sb-form-label" for="ss-pass">Senha (Persistida apenas no aparelho)</label>
                <input id="ss-pass" class="sb-input" type="password" placeholder="••••••••" data-focusable="true" data-focus-group="sidebar" />
              </div>
              <div class="sb-row" style="padding:6px 0;background:transparent;border:none;">
                <label for="ss-enable" class="sb-desc" style="font-weight:700;">Ativar ScreenScraper</label>
                <input id="ss-enable" type="checkbox" class="sb-toggle" ${apiConfig.screenscraperEnabled ? "checked" : ""} data-focusable="true" data-focus-group="sidebar" />
              </div>
              <button
                type="button"
                class="sb-btn"
                data-action="save-screenscraper"
                data-focusable="true"
                data-focus-group="sidebar"
              >Salvar Credenciais</button>
            </div>
          `
              : ""
          }
        </div>

        <!-- SteamGridDB -->
        <div class="sb-form-card">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <div>
              <strong>SteamGridDB</strong>
              <p class="sb-desc">${apiConfig.steamgriddbHasKey ? "API Key configurada" : "Grids, heróis e logos de alta resolução."}</p>
            </div>
            <button
              type="button"
              class="sb-btn-secondary"
              data-action="toggle-steamgriddb-form"
              data-focusable="true"
              data-focus-group="sidebar"
            >${steamgriddbFormOpen ? "Fechar" : "Configurar"}</button>
          </div>

          ${
            steamgriddbFormOpen
              ? `
            <div style="display:flex;flex-direction:column;gap:8px;margin-top:8px;">
              <div class="sb-form-group">
                <label class="sb-form-label" for="sg-key">API Key do SteamGridDB</label>
                <input id="sg-key" class="sb-input" type="password" placeholder="••••••••" data-focusable="true" data-focus-group="sidebar" />
              </div>
              <div class="sb-row" style="padding:6px 0;background:transparent;border:none;">
                <label for="sg-enable" class="sb-desc" style="font-weight:700;">Ativar SteamGridDB</label>
                <input id="sg-enable" type="checkbox" class="sb-toggle" ${apiConfig.steamgriddbEnabled ? "checked" : ""} data-focusable="true" data-focus-group="sidebar" />
              </div>
              <button
                type="button"
                class="sb-btn"
                data-action="save-steamgriddb"
                data-focusable="true"
                data-focus-group="sidebar"
              >Salvar API Key</button>
            </div>
          `
              : ""
          }
        </div>
      </div>

      <!-- Seção 4: Botões de Ação -->
      <div style="display:flex;flex-direction:column;gap:8px;margin-top:12px;">
        <button
          type="button"
          class="sb-btn"
          data-action="reload-catalogs"
          data-focusable="true"
          data-focus-group="sidebar"
        >🔄 Recarregar Catálogos</button>

        <button
          type="button"
          class="sb-btn-secondary"
          data-action="clear-http-cache"
          data-focusable="true"
          data-focus-group="sidebar"
        >🧹 Limpar Cache HTTP</button>
      </div>
    </div>
  `;
}

function renderPastasTab(settings) {
  const rootPath = (window.__lemuroidGlobalRomPath || settings.folders?.games || "Nenhuma pasta configurada").replace(/\/+$/, "");
  const planEntries = cachedConsoles.map((c) => ({
    console: c,
    info: resolveFolderPlanForConsole(c.id, settings),
  }));
  const detectedCount = planEntries.filter((e) => e.info.source === "detected").length;
  const suggestedCount = planEntries.filter((e) => e.info.source === "suggested").length;
  const customCount = planEntries.filter((e) => e.info.source === "custom").length;

  if (consoleFoldersSubmenuOpen) {
    return `
      <div class="sb-section">
        <button
          type="button"
          class="sb-btn-secondary"
          data-action="close-console-folders"
          data-focusable="true"
          data-focus-group="sidebar"
        >← Voltar para Pastas</button>
        <div>
          <h3 class="sb-group-title">Pastas por Sistema</h3>
          <p class="sb-desc">Prioridade automática: pastas que o Lemuroid já identificou (${detectedCount}) + sugestões (${suggestedCount}) criadas ao baixar. Pressione A para personalizar.</p>
        </div>
        ${
          customCount > 0
            ? `<button
                type="button"
                class="sb-btn-secondary"
                data-action="clear-all-console-folders"
                data-focusable="true"
                data-focus-group="sidebar"
              >↺ Restaurar Todas para Padrão do Lemuroid (${customCount})</button>`
            : ""
        }
        ${planEntries
          .map(({ console: c, info }) => {
            const badgeClass =
              info.source === "detected" || info.source === "custom" ? "badge-accent" : "";
            const badgeLabel =
              info.source === "detected"
                ? "✓ Detectada (Lemuroid)"
                : info.source === "custom"
                ? "⚙ Personalizada"
                : "★ Sugestão (criar ao baixar)";
            return `
              <button
                type="button"
                class="sb-console-row"
                data-action="pick-console-folder"
                data-console-id="${escapeHtml(c.id)}"
                data-focusable="true"
                data-focus-group="sidebar"
              >
                <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;width:100%;">
                  <strong>${escapeHtml(c.name || c.shortName || c.id)}</strong>
                  <span class="badge ${badgeClass}">${badgeLabel}</span>
                </div>
                <span class="sb-desc" style="font-family:monospace;font-size:11px;opacity:0.9;">${escapeHtml(info.fullPath)}</span>
              </button>
            `;
          })
          .join("")}
      </div>
    `;
  }

  const syncStatus = getSyncStatus();
  const syncLabel = syncStatus.isSyncing
    ? "Sincronizando..."
    : syncStatus.lastSyncAt
    ? `${syncStatus.lastTotalFiles} arquivo(s) reconhecido(s) na biblioteca`
    : "Integrada à biblioteca do VideoGame";

  return `
    <div class="sb-section">
      <div class="sb-folder-card">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
          <strong>Pasta Raiz Unificada</strong>
          <span class="badge badge-accent">VideoGame</span>
        </div>
        <p class="sb-desc" style="font-family:monospace;font-size:11.5px;margin-top:4px;">${escapeHtml(rootPath)}</p>
        <p class="sb-desc">${escapeHtml(syncLabel)}</p>
      </div>

      <button
        type="button"
        class="sb-btn"
        data-action="open-console-folders"
        data-focusable="true"
        data-focus-group="sidebar"
      >📂 Pastas por Sistema (${detectedCount} detectadas • ${suggestedCount} sugestões) →</button>

      <button
        type="button"
        class="sb-btn-secondary"
        data-action="sync-library"
        data-focusable="true"
        data-focus-group="sidebar"
      >🔄 Sincronizar Biblioteca Local Agora</button>

      <button
        type="button"
        class="sb-btn-secondary"
        data-action="clear-all-console-folders"
        data-focusable="true"
        data-focus-group="sidebar"
      >↺ Usar Sempre Padrão Detectado pelo Lemuroid</button>
    </div>
  `;
}

function renderEmBreveTab() {
  return `
    <div class="sb-section">
      <div>
        <h3 class="sb-group-title">Ferramentas Nativas (Em Breve)</h3>
        <p class="sb-desc">Recursos planejados para a Fase 2 no Android APK e Desktop.</p>
      </div>
      ${SOON_TOOLS.map(
        (tool) => `
        <button
          type="button"
          class="sb-coming-card"
          data-action="soon-tool"
          data-tool-name="${escapeHtml(tool.name)}"
          data-focusable="true"
          data-focus-group="sidebar"
          style="text-align:left;"
        >
          <div class="sb-coming-head">
            <strong>${escapeHtml(tool.name)}</strong>
            <span class="sb-badge-soon">EM BREVE</span>
          </div>
          <p class="sb-desc">${escapeHtml(tool.description)}</p>
        </button>
      `
      ).join("")}
    </div>
  `;
}

export function renderSidebarContent() {
  const { tabsNav, content } = getElements();
  if (!content) return;

  const labels = getButtonLabels();
  const l1El = document.getElementById("sb-tab-l1");
  const r1El = document.getElementById("sb-tab-r1");
  if (l1El) l1El.innerHTML = labels.prevTab.svg;
  if (r1El) r1El.innerHTML = labels.nextTab.svg;

  const footerHints = document.getElementById("sidebar-footer-hints");
  if (footerHints) {
    footerHints.innerHTML = `
      <span>${labels.prevTab.svg} ${labels.nextTab.svg} Abas</span>
      <span>${labels.confirm.svg} Selecionar</span>
      <span>${labels.back.svg} ${consoleFoldersSubmenuOpen ? "Voltar" : "Fechar"}</span>
    `;
  }

  if (tabsNav) {
    const btns = tabsNav.querySelectorAll("[data-sidebar-tab]");
    for (const btn of btns) {
      btn.classList.toggle("is-active", btn.dataset.sidebarTab === activeTab);
    }
  }

  const settings = getSettings();
  let html = "";
  switch (activeTab) {
    case "pastas":
      html = renderPastasTab(settings);
      break;
    case "fontes":
      html = renderFontesTab(settings);
      break;
    case "som":
      html = renderSomTab(settings);
      break;
    case "controle":
      html = renderControleTab(settings);
      break;
    default:
      html = renderPastasTab(settings);
  }

  content.innerHTML = html;

  if (activeTab === "controle" && isOpen) {
    startGamepadTesterLoop();
  } else {
    stopGamepadTesterLoop();
  }
}

export function setSidebarTab(tabId) {
  if (!TAB_ORDER.includes(tabId)) return;
  activeTab = tabId;
  if (tabId !== "pastas") {
    consoleFoldersSubmenuOpen = false;
  }
  if (tabId === "fontes") {
    refreshRepoConfig().then(() => {
      if (activeTab === "fontes" && isOpen) {
        renderSidebarContent();
        refreshFocus({ silent: true });
      }
    });
  }
  renderSidebarContent();
  if (isOpen) {
    refreshFocus({ silent: true });
  }
}

export function cycleSidebarTab(delta) {
  const idx = TAB_ORDER.indexOf(activeTab);
  const nextIdx = (idx + delta + TAB_ORDER.length) % TAB_ORDER.length;
  playSwitch();
  setSidebarTab(TAB_ORDER[nextIdx]);
}

export function openSidebar(initialTab) {
  const { sidebar, overlay } = getElements();
  if (!sidebar) return;

  if (initialTab && TAB_ORDER.includes(initialTab)) {
    activeTab = initialTab;
  }

  refreshRepoConfig().then(() => {
    if (activeTab === "fontes" && isOpen) {
      renderSidebarContent();
      refreshFocus({ silent: true });
    }
  });

  isOpen = true;
  sidebar.setAttribute("data-focus-scope", "sidebar");
  sidebar.setAttribute("aria-hidden", "false");
  sidebar.classList.add("is-open");
  if (overlay) {
    overlay.classList.remove("hidden");
    overlay.setAttribute("aria-hidden", "false");
  }

  renderSidebarContent();
  focusFirst(sidebar, { silent: true });
}

export function closeSidebar() {
  const { sidebar, overlay } = getElements();
  if (!sidebar || !isOpen) return;

  if (consoleFoldersSubmenuOpen) {
    consoleFoldersSubmenuOpen = false;
    renderSidebarContent();
    focusFirst(sidebar, { silent: true });
    return;
  }

  isOpen = false;
  stopGamepadTesterLoop();
  sidebar.classList.remove("is-open");
  sidebar.setAttribute("aria-hidden", "true");
  sidebar.removeAttribute("data-focus-scope");
  if (overlay) {
    overlay.classList.add("hidden");
    overlay.setAttribute("aria-hidden", "true");
  }

  if (typeof onCloseCb === "function") {
    onCloseCb();
  }
}

export function isSidebarOpen() {
  return isOpen;
}

async function handlePickFolder(folderKey, consoleId = null) {
  const applySelection = async (displayPath, uri) => {
    if (consoleId) {
      updateConsoleFolderSetting(consoleId, displayPath, uri);
      const native = window.Capacitor?.Plugins?.LocadouraNative;
      if (native && typeof native.setConsoleFolderOverride === "function") {
        try {
          const res = await native.setConsoleFolderOverride(consoleId, uri);
          if (res?.folderPlan) window.__lemuroidFolderPlan = res.folderPlan;
        } catch {}
      }
      syncLocalLibrary().catch(() => {});
    } else {
      updateFolderSetting(folderKey, displayPath, uri);
      if (folderKey === "games") syncLocalLibrary().catch(() => {});
    }
    renderSidebarContent();
    if (isOpen) refreshFocus({ silent: true });
  };

  try {
    const native = window.Capacitor?.Plugins?.LocadouraNative;
    if (native && typeof native.pickFolder === "function") {
      const result = await native.pickFolder({ key: consoleId || folderKey });
      if (result?.cancelled) return;
      if (result && (result.uri || result.displayPath || result.path)) {
        const displayPath = result.displayPath || result.path || result.uri;
        const uri = result.uri || "";
        applySelection(displayPath, uri);
        showNotice(`Pasta selecionada: ${displayPath}`);
        return;
      }
    }

    if (typeof window.showDirectoryPicker === "function") {
      const dirHandle = await window.showDirectoryPicker();
      if (dirHandle && dirHandle.name) {
        applySelection(dirHandle.name, "");
        showNotice(`Pasta selecionada: ${dirHandle.name}`);
        return;
      }
    }

    const current = consoleId
      ? getSettings().consoleFolders?.[consoleId] || `${getSettings().folders?.games || "Locadoura/ROMs"}/${consoleId}`
      : getSettings().folders?.[folderKey] || "Locadoura";
    const manual = typeof window.prompt === "function"
      ? window.prompt("Informe o caminho da pasta:", current)
      : null;
    if (manual && manual.trim()) {
      applySelection(manual.trim(), "");
      showNotice(`Pasta atualizada: ${manual.trim()}`);
    } else {
      showNotice("No navegador, edite o caminho manualmente. O seletor nativo SAF será usado no APK Android.");
    }
  } catch (err) {
    if (err && err.name === "AbortError") return;
    showNotice("Não foi possível abrir o seletor de pastas. Edite o caminho manualmente.");
  }
}

function bindEvents() {
  const { sidebar, overlay, closeBtn, tabsNav, content } = getElements();
  if (!sidebar) return;

  if (closeBtn) {
    closeBtn.addEventListener("click", () => {
      playBack();
      closeSidebar();
    });
  }

  if (overlay) {
    overlay.addEventListener("click", () => {
      playBack();
      closeSidebar();
    });
  }

  if (tabsNav) {
    tabsNav.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-sidebar-tab]");
      if (!btn) return;
      playSwitch();
      setSidebarTab(btn.dataset.sidebarTab);
    });
  }

  if (content) {
    content.addEventListener("click", (e) => {
      const target = e.target.closest("[data-action]");
      if (!target) return;
      const action = target.dataset.action;

      switch (action) {
        case "set-mode":
          playConfirm();
          updateSetting("mode", target.dataset.value);
          renderSidebarContent();
          break;
        case "set-theme":
          playConfirm();
          updateSetting("theme", target.dataset.value);
          renderSidebarContent();
          showNotice(`Tema alterado para ${target.querySelector("strong")?.textContent || target.dataset.value}`);
          break;
        case "set-sound-profile":
          updateSetting("soundProfile", target.dataset.value);
          testSound(target.dataset.value);
          renderSidebarContent();
          break;
        case "test-sound":
          testSound();
          break;
        case "set-gamepad-style":
          playConfirm();
          updateSetting("gamepadStyle", target.dataset.value);
          renderSidebarContent();
          break;
        case "test-rumble":
          playConfirm();
          triggerRumble(160, 0.5, 0.7);
          showNotice("Pulso de vibração enviado ao controle.");
          break;
        case "pick-folder":
          playConfirm();
          handlePickFolder(target.dataset.folderKey);
          break;
        case "sync-library":
          playConfirm();
          showNotice("Iniciando rescan da biblioteca do VideoGame...");
          syncLocalLibrary({ triggerRescan: true }).then((st) => {
            renderSidebarContent();
            showNotice(`Rescan iniciado • ${st.lastTotalFiles} arquivo(s) reconhecido(s).`);
          });
          break;
        case "open-console-folders":
          playSwitch();
          consoleFoldersSubmenuOpen = true;
          renderSidebarContent();
          if (isOpen) refreshFocus({ silent: true });
          break;
        case "close-console-folders":
          playBack();
          consoleFoldersSubmenuOpen = false;
          renderSidebarContent();
          if (isOpen) refreshFocus({ silent: true });
          break;
        case "pick-console-folder":
          playConfirm();
          handlePickFolder("games", target.dataset.consoleId);
          break;
        case "clear-console-folder":
          playSwitch();
          updateConsoleFolderSetting(target.dataset.consoleId, "", "");
          window.Capacitor?.Plugins?.LocadouraNative?.setConsoleFolderOverride?.(target.dataset.consoleId, "")
            .then((res) => {
              if (res?.folderPlan) window.__lemuroidFolderPlan = res.folderPlan;
              renderSidebarContent();
              if (isOpen) refreshFocus({ silent: true });
            })
            .catch(() => renderSidebarContent());
          showNotice("Pasta do sistema restaurada para o padrão do Lemuroid.");
          break;
        case "clear-all-console-folders":
          playSwitch();
          clearAllConsoleFolderSettings();
          window.Capacitor?.Plugins?.LocadouraNative?.setConsoleFolderOverride?.("__ALL__", "")
            .then((res) => {
              if (res?.folderPlan) window.__lemuroidFolderPlan = res.folderPlan;
              renderSidebarContent();
              if (isOpen) refreshFocus({ silent: true });
            })
            .catch(() => renderSidebarContent());
          showNotice("Todas as pastas restauradas para o padrão detectado pelo Lemuroid.");
          break;
        case "soon-tool":
          playSwitch();
          showNotice(`${target.dataset.toolName}: disponível em breve na Fase 2 (APK Nativo).`);
          break;
        case "toggle-add-custom-source":
          playSwitch();
          isAddingCustomSource = !isAddingCustomSource;
          renderSidebarContent();
          if (isOpen) refreshFocus({ silent: true });
          break;
        case "probe-custom-source": {
          playConfirm();
          const urlEl = document.getElementById("cs-url");
          const typeEl = document.getElementById("cs-type");
          const nameEl = document.getElementById("cs-name");
          const consoleEl = document.getElementById("cs-console");
          const statusEl = document.getElementById("cs-probe-status");
          const url = urlEl?.value?.trim() || "";

          if (!url.startsWith("http://") && !url.startsWith("https://")) {
            showNotice("Informe uma URL começando com http:// ou https://");
            break;
          }
          if (statusEl) {
            statusEl.style.display = "block";
            statusEl.style.color = "var(--text-secondary)";
            statusEl.textContent = "Analisando URL, pastas e arquivos...";
          }
          probeAndIdentifyRepository(url, { hintType: typeEl?.value })
            .then((res) => {
              if (!res || !res.ok) {
                if (statusEl) {
                  statusEl.style.color = "#f87171";
                  statusEl.textContent = `✕ ${res?.error || "Não foi possível identificar o repositório."}`;
                }
                showNotice(res?.error || "Não foi possível identificar o repositório.");
                return;
              }
              if (typeEl && res.detectedType) typeEl.value = res.detectedType;
              if (nameEl && !nameEl.value.trim() && res.suggestedName) nameEl.value = res.suggestedName;
              if (consoleEl && res.suggestedConsoleId !== undefined) consoleEl.value = res.suggestedConsoleId;
              if (statusEl) {
                statusEl.style.color = "var(--accent)";
                statusEl.textContent = `✓ ${res.summary}`;
              }
              showNotice(`Repositório identificado: ${res.summary}`);
            })
            .catch(() => {
              if (statusEl) {
                statusEl.style.color = "#f87171";
                statusEl.textContent = "✕ Falha ao ler a URL.";
              }
            });
          break;
        }
        case "save-custom-source": {
          playConfirm();
          const typeEl = document.getElementById("cs-type");
          const nameEl = document.getElementById("cs-name");
          const urlEl = document.getElementById("cs-url");
          const consoleEl = document.getElementById("cs-console");
          const userEl = document.getElementById("cs-user");
          const secretEl = document.getElementById("cs-secret");

          const type = typeEl?.value || "romm";
          const name = nameEl?.value?.trim() || "";
          const baseUrl = urlEl?.value?.trim() || "";
          const consoleId = consoleEl?.value || "";
          const username = userEl?.value?.trim() || "";
          const secret = secretEl?.value || "";

          if (!name) {
            showNotice("Informe um nome para a fonte.");
            break;
          }
          if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            showNotice("URL deve começar com http:// ou https://");
            break;
          }

          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.saveCustomSource === "function") {
            native
              .saveCustomSource({
                type,
                name,
                baseUrl,
                consoleId: consoleId || undefined,
                authType: username ? "basic" : undefined,
                username: username || undefined,
                secret: secret || undefined,
              })
              .then(async (res) => {
                if (res && res.ok) {
                  showNotice(`Fonte "${name}" salva com sucesso!`);
                  isAddingCustomSource = false;
                  await refreshRepoConfig();
                  renderSidebarContent();
                  if (typeof onSourcesChangedCb === "function") onSourcesChangedCb();
                } else {
                  showNotice(`Erro: ${res?.error || "falha ao salvar"}`);
                }
              })
              .catch((err) => {
                showNotice(`Erro ao salvar fonte: ${err?.message || "falha nativa"}`);
              });
          } else {
            showNotice("Ponte nativa indisponível no navegador.");
          }
          break;
        }
        case "delete-custom-source": {
          playConfirm();
          const id = target.dataset.sourceId;
          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.deleteCustomSource === "function") {
            native
              .deleteCustomSource({ id })
              .then(async () => {
                showNotice("Fonte removida.");
                await refreshRepoConfig();
                renderSidebarContent();
                if (typeof onSourcesChangedCb === "function") onSourcesChangedCb();
              })
              .catch(() => {
                showNotice("Erro ao excluir fonte.");
              });
          }
          break;
        }
        case "toggle-screenscraper-form":
          playSwitch();
          screenscraperFormOpen = !screenscraperFormOpen;
          renderSidebarContent();
          if (isOpen) refreshFocus({ silent: true });
          break;
        case "save-screenscraper": {
          playConfirm();
          const u = document.getElementById("ss-user")?.value?.trim() || "";
          const p = document.getElementById("ss-pass")?.value || "";
          const en = document.getElementById("ss-enable")?.checked ?? false;
          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.saveApiCredentials === "function") {
            native
              .saveApiCredentials({
                provider: "screenscraper",
                username: u,
                password: p,
                enabled: en,
              })
              .then(async () => {
                showNotice("Credenciais do ScreenScraper salvas!");
                screenscraperFormOpen = false;
                await refreshRepoConfig();
                renderSidebarContent();
              })
              .catch(() => {
                showNotice("Erro ao salvar ScreenScraper.");
              });
          }
          break;
        }
        case "toggle-steamgriddb-form":
          playSwitch();
          steamgriddbFormOpen = !steamgriddbFormOpen;
          renderSidebarContent();
          if (isOpen) refreshFocus({ silent: true });
          break;
        case "save-steamgriddb": {
          playConfirm();
          const k = document.getElementById("sg-key")?.value?.trim() || "";
          const en = document.getElementById("sg-enable")?.checked ?? false;
          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.saveApiCredentials === "function") {
            native
              .saveApiCredentials({
                provider: "steamgriddb",
                apiKey: k,
                enabled: en,
              })
              .then(async () => {
                showNotice("API Key do SteamGridDB salva!");
                steamgriddbFormOpen = false;
                await refreshRepoConfig();
                renderSidebarContent();
              })
              .catch(() => {
                showNotice("Erro ao salvar SteamGridDB.");
              });
          }
          break;
        }
        case "reload-catalogs":
          playConfirm();
          showNotice("Recarregando catálogos...");
          if (typeof onSourcesChangedCb === "function") onSourcesChangedCb();
          break;
        case "clear-http-cache":
          playConfirm();
          showNotice("Limpando cache HTTP...");
          window.Capacitor?.Plugins?.LocadouraNative?.clearHttpCache?.({})
            .then((res) => {
              showNotice(
                res?.clearedBytes
                  ? `Cache limpo (${formatBytes(res.clearedBytes)} liberados).`
                  : "Cache HTTP limpo com sucesso!"
              );
            })
            .catch(() => showNotice("Cache HTTP limpo."));
          break;
        case "reset-settings":
          playConfirm();
          resetSettings();
          renderSidebarContent();
          showNotice("Configurações restauradas para o padrão.");
          break;
        default:
          break;
      }
    });

    content.addEventListener("change", (e) => {
      const target = e.target;
      if (!target || !target.dataset) return;
      const action = target.dataset.action;

      switch (action) {
        case "toggle-builtin-source": {
          const sId = target.dataset.sourceId;
          const isEn = Boolean(target.checked);
          if (isEn) playConfirm();
          else playSwitch();
          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.toggleRepoSource === "function") {
            native
              .toggleRepoSource({ sourceId: sId, enabled: isEn })
              .then(async (newCfg) => {
                cachedRepoConfig = newCfg?.enabledBuiltIns
                  ? newCfg
                  : await getRepoConfigSafe();
                showNotice(`Fonte ${isEn ? "ativada" : "desativada"}. Recarregando...`);
                if (typeof onSourcesChangedCb === "function") onSourcesChangedCb();
                renderSidebarContent();
              })
              .catch(() => {});
          } else {
            if (!cachedRepoConfig) cachedRepoConfig = { enabledBuiltIns: {} };
            if (!cachedRepoConfig.enabledBuiltIns) cachedRepoConfig.enabledBuiltIns = {};
            cachedRepoConfig.enabledBuiltIns[sId] = isEn;
            try {
              window.localStorage.setItem("locadoura_repo_config", JSON.stringify(cachedRepoConfig));
            } catch {
              showNotice("Não foi possível salvar a seleção das fontes neste navegador.");
              break;
            }
            showNotice(`Fonte ${isEn ? "ativada" : "desativada"}.`);
            if (typeof onSourcesChangedCb === "function") onSourcesChangedCb();
          }
          break;
        }
        case "toggle-api": {
          const prov = target.dataset.provider;
          const isEn = Boolean(target.checked);
          if (isEn) playConfirm();
          else playSwitch();
          const native = window.Capacitor?.Plugins?.LocadouraNative;
          if (native && typeof native.saveApiCredentials === "function") {
            native
              .saveApiCredentials({ provider: prov, enabled: isEn })
              .then(async () => {
                await refreshRepoConfig();
                showNotice(`API ${prov} ${isEn ? "ativada" : "desativada"}.`);
              })
              .catch(() => {});
          }
          break;
        }
        case "toggle-sound":
          updateSetting("soundEnabled", Boolean(target.checked));
          if (target.checked) playConfirm();
          break;
        case "toggle-analog":
          updateSetting("analogAsDpad", Boolean(target.checked));
          playConfirm();
          break;
        case "toggle-rumble":
          updateSetting("rumbleEnabled", Boolean(target.checked));
          playConfirm();
          break;
        case "edit-folder":
          updateFolderSetting(target.dataset.folderKey, target.value.trim() || "Locadoura");
          showNotice("Caminho da pasta salvo.");
          break;
        case "edit-console-folder":
          updateConsoleFolderSetting(target.dataset.consoleId, target.value.trim());
          showNotice("Pasta do sistema salva.");
          break;
        default:
          break;
      }
    });

    content.addEventListener("input", (e) => {
      const target = e.target;
      if (!target || !target.dataset) return;
      const action = target.dataset.action;

      if (action === "set-volume") {
        const val = Number(target.value) / 100;
        const label = document.getElementById("sb-sound-volume-val");
        if (label) label.textContent = `${target.value}%`;
        updateSetting("soundVolume", val);
      } else if (action === "set-deadzone") {
        const val = Number(target.value) / 100;
        const label = document.getElementById("sb-deadzone-val");
        if (label) label.textContent = `${target.value}%`;
        updateSetting("deadzone", val);
      }
    });
  }
}

export function initSidebar({ onToast, onClose, onSourcesChanged } = {}) {
  onToastCb = onToast || null;
  onCloseCb = onClose || null;
  onSourcesChangedCb = onSourcesChanged || null;
  bindEvents();
  refreshRepoConfig().catch(() => {});
  renderSidebarContent();
  loadConsoles()
    .then((list) => {
      cachedConsoles = Array.isArray(list) ? list : [];
      if (activeTab === "pastas" || activeTab === "fontes") renderSidebarContent();
    })
    .catch(() => {});
}

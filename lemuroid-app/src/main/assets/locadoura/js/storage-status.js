import { getSettings } from "./state.js";
import { formatBytes } from "./catalog.js";

let consoleId = "snes";
let sequence = 0;
let pending = false;
let rerun = false;
let lastQuery = 0;
let lastRenderedKey = "";

function describe(label, volume) {
  if (!volume || volume.known === false || !Number.isFinite(volume.availableBytes) || !Number.isFinite(volume.totalBytes)) {
    return `${label}: espaço não informado`;
  }
  return `${label}: ${formatBytes(volume.usedBytes)} usados · ${formatBytes(volume.availableBytes)} livres / ${formatBytes(volume.totalBytes)}`;
}

export function setStorageConsole(id) {
  consoleId = id || "snes";
  sequence++;
  lastQuery = 0;
  refreshStorageStatus();
}

export async function refreshStorageStatus() {
  const element = document.getElementById("storage-status");
  if (!element || document.hidden) return;
  if (pending) { rerun = true; return; }
  if (Date.now() - lastQuery < 1000) return;
  const native = window.Capacitor?.Plugins?.LocadouraNative;
  if (!native?.getStorageInfo) {
    element.textContent = "Armazenamento: disponível no aplicativo Android";
    return;
  }
  pending = true;
  lastQuery = Date.now();
  const request = sequence;
  try {
    const settings = getSettings();
    const treeUri = settings.consoleFolderUris?.[consoleId] || settings.folderUris?.games || "";
    const result = await native.getStorageInfo({ consoleId, treeUri });
    if (request !== sequence) { rerun = true; return; }
    const device = result?.device;
    const destination = result?.destination;
    const same = device?.volumeKey && device.volumeKey === destination?.volumeKey;
    const firstText = describe(same ? `Dispositivo / ${consoleId.toUpperCase()}` : "Dispositivo", device);
    const secondText = !same
      ? (result?.configured === false
        ? "Destino: configure a pasta de jogos na Tela Inicial"
        : describe(`Destino ${consoleId.toUpperCase()}`, destination))
      : "";
    const secondTitle = !same ? (destination?.label || "Pasta de destino") : "";
    const knownStr = String(Boolean(destination?.known));
    const renderKey = `${firstText}\n${secondText}\n${secondTitle}\n${knownStr}`;
    if (renderKey !== lastRenderedKey) {
      lastRenderedKey = renderKey;
      element.replaceChildren();
      const first = document.createElement("span");
      first.textContent = firstText;
      element.appendChild(first);
      if (!same) {
        const second = document.createElement("span");
        second.title = secondTitle;
        second.textContent = secondText;
        element.appendChild(second);
      }
      element.dataset.known = knownStr;
    }
  } catch {
    if (request === sequence) {
      lastRenderedKey = "";
      element.textContent = "Armazenamento: não foi possível consultar o espaço";
    }
  } finally {
    pending = false;
    if (rerun) { rerun = false; lastQuery = 0; refreshStorageStatus(); }
  }
}

export function initStorageStatus() {
  refreshStorageStatus();
  // Also detects space consumed by other applications. No polling while backgrounded.
  setInterval(refreshStorageStatus, 30000);
  document.addEventListener("visibilitychange", refreshStorageStatus);
  window.addEventListener("focus", refreshStorageStatus);
}

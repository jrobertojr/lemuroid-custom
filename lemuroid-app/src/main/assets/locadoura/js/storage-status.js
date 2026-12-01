import { getSettings } from "./state.js";
import { formatBytes } from "./catalog.js";

let consoleId = "snes";
let sequence = 0;
let pending = false;
let rerun = false;
let lastQuery = 0;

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
    element.replaceChildren();
    const first = document.createElement("span");
    first.textContent = describe(same ? `Dispositivo / ${consoleId.toUpperCase()}` : "Dispositivo", device);
    element.appendChild(first);
    if (!same) {
      const second = document.createElement("span");
      second.title = destination?.label || "Pasta de destino";
      second.textContent = result?.configured === false
        ? "Destino: configure a pasta de jogos na Tela Inicial"
        : describe(`Destino ${consoleId.toUpperCase()}`, destination);
      element.appendChild(second);
    }
    element.dataset.known = String(Boolean(destination?.known));
  } catch {
    if (request === sequence) element.textContent = "Armazenamento: não foi possível consultar o espaço";
  } finally {
    pending = false;
    if (rerun) { rerun = false; lastQuery = 0; refreshStorageStatus(); }
  }
}

export function initStorageStatus() {
  refreshStorageStatus();
  // Also detects space consumed by other applications. No polling while backgrounded.
  setInterval(refreshStorageStatus, 5000);
  document.addEventListener("visibilitychange", refreshStorageStatus);
  window.addEventListener("focus", refreshStorageStatus);
}

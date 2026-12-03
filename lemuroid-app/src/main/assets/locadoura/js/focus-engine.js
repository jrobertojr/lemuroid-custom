/**
 * Deterministic spatial D-Pad focus engine for Locadoura TV mode.
 * Only elements with [data-focusable="true"] that are visible and enabled can receive focus.
 * Automatically traps focus within open [data-focus-scope="modal"] or [data-focus-scope="sidebar"].
 */

let currentFocused = null;
let currentSnapshot = null;
const focusHistory = [];
let onFocusChangeCb = null;

function hasHiddenAncestor(el) {
  for (let node = el; node; node = node.parentElement ?? node.parent) {
    if (
      node.hidden ||
      node.classList?.contains?.("hidden") ||
      node.getAttribute?.("aria-hidden") === "true" ||
      node.hasAttribute?.("inert") ||
      (!node.hasAttribute && node.getAttribute?.("inert") !== null) ||
      node.style?.display === "none" ||
      node.style?.visibility === "hidden"
    ) {
      return true;
    }
  }
  return false;
}

function isElementVisible(el, rects = null) {
  if (!el || !el.isConnected) return false;
  if (el.disabled || el.getAttribute?.("aria-disabled") === "true") return false;
  if (hasHiddenAncestor(el)) return false;

  if (typeof el.offsetWidth === "number" && typeof el.offsetHeight === "number" &&
      el.offsetWidth === 0 && el.offsetHeight === 0) {
    return false;
  }

  const rect = el.getBoundingClientRect();
  if (rects) rects.set(el, rect);
  return rect.width > 0 && rect.height > 0;
}

// Identity survives a catalogue refresh, unlike a DOM reference or a title.
function snapshot(el, scope, knownRect = null) {
  const identity = [];
  for (const name of ["id", "data-focus-key", "data-tv-game-key", "data-tv-console-id"]) {
    const value = el.getAttribute(name);
    if (value) { identity.push([name, value]); break; }
  }
  if (!identity.length) {
    for (const name of ["data-util-action", "data-dl-id", "data-util-lib-idx", "data-util-delete-idx"]) {
      const value = el.getAttribute(name);
      if (value !== null) identity.push([name, value]);
    }
  }
  return { element: el, scope, identity, rect: knownRect || el.getBoundingClientRect() };
}

function restoreSnapshot(saved, candidates, allowNearest = false) {
  if (!saved) return null;
  if (candidates.includes(saved.element)) return saved.element;
  if (saved.identity.length) {
    const replacement = candidates.find(el => saved.identity.every(([key, value]) => el.getAttribute(key) === value));
    if (replacement) return replacement;
  }
  // If a selected game was removed, continue at the nearest remaining card,
  // rather than unexpectedly jumping back to the dashboard header.
  if (allowNearest) {
    const group = saved.element.getAttribute("data-focus-group");
    const siblings = group ? candidates.filter(el => el.getAttribute("data-focus-group") === group) : [];
    if (siblings.length === 0) return null;
    const measured = siblings.map((el) => {
      const r = el.getBoundingClientRect();
      return { el, dist: Math.abs(r.left - saved.rect.left) + Math.abs(r.top - saved.rect.top) };
    });
    measured.sort((a, b) => a.dist - b.dist);
    return measured[0].el;
  }
  return null;
}

/**
 * Returns the highest-priority active focus scope element (modal > sidebar > document).
 */
export function getActiveScope() {
  if (typeof document === "undefined") return null;

  const modals = document.querySelectorAll('[data-focus-scope="modal"]');
  for (let i = modals.length - 1; i >= 0; i--) {
    if (isElementVisible(modals[i])) return modals[i];
  }

  const sidebars = document.querySelectorAll('[data-focus-scope="sidebar"]');
  for (let i = sidebars.length - 1; i >= 0; i--) {
    if (isElementVisible(sidebars[i])) return sidebars[i];
  }

  return document;
}

/**
 * Returns all valid, visible [data-focusable="true"] elements within the given scope.
 */
export function getFocusableElements(scopeRoot = getActiveScope(), rects = null) {
  if (!scopeRoot || typeof scopeRoot.querySelectorAll !== "function") return [];
  const nodes = scopeRoot.querySelectorAll('[data-focusable="true"]');
  const result = [];
  for (let i = 0; i < nodes.length; i++) {
    if (isElementVisible(nodes[i], rects)) {
      result.push(nodes[i]);
    }
  }
  return result;
}

export function getCurrentFocused() {
  const scope = getActiveScope();
  // Tab, touch and native WebView focus can move independently of the D-pad.
  // Reconcile before dispatching A so the visible target is the active target.
  const nativeFocused = typeof document !== "undefined" ? document.activeElement : null;
  if (nativeFocused && nativeFocused !== currentFocused &&
      nativeFocused.getAttribute?.("data-focusable") === "true" &&
      isElementVisible(nativeFocused) &&
      (scope === document || scope?.contains(nativeFocused))) {
    return focusElement(nativeFocused, { scroll: false });
  }
  if (currentFocused && isElementVisible(currentFocused) &&
      (scope === document || scope?.contains(currentFocused))) {
    return currentFocused;
  }
  return null;
}

export function setOnFocusChange(callback) {
  onFocusChangeCb = typeof callback === "function" ? callback : null;
}

export function clearFocus() {
  focusHistory.length = 0;
  if (currentFocused && currentFocused.classList) {
    currentFocused.classList.remove("is-focused");
  }
  const prev = currentFocused;
  currentFocused = null;
  currentSnapshot = null;
  if (prev && onFocusChangeCb) {
    onFocusChangeCb(null, prev);
  }
}

/**
 * Focuses a specific [data-focusable="true"] element, adds `.is-focused`, and scrolls into view.
 */
export function focusElement(el, options = {}) {
  const { scroll = true, silent = false, rect: passedRect = null } = options;
  if (!el || el.getAttribute?.("data-focusable") !== "true") {
    return null;
  }

  let measuredRect = passedRect;
  if (!measuredRect) {
    const tmpRects = new Map();
    if (!isElementVisible(el, tmpRects)) return null;
    measuredRect = tmpRects.get(el) || null;
  } else if (!el.isConnected || el.disabled) {
    return null;
  }

  const scope = getActiveScope();
  if (scope !== document && !scope?.contains(el)) return null;

  const prev = currentFocused;
  const prevSnapshot =
    prev && prev !== el && currentSnapshot?.scope !== scope
      ? (currentSnapshot || snapshot(prev, scope))
      : null;
  const nextSnapshot = snapshot(el, scope, measuredRect);

  if (prev && prev !== el && prev.classList) {
    prev.classList.remove("is-focused");
  }

  // Keep overlay origins independently of how many items are traversed inside it.
  if (prevSnapshot) {
    focusHistory.push(prevSnapshot);
    if (focusHistory.length > 32) focusHistory.shift();
  }
  currentFocused = el;
  currentSnapshot = nextSnapshot;
  el.classList.add("is-focused");

  if (typeof el.focus === "function") {
    try {
      el.focus({ preventScroll: true });
    } catch {
      el.focus();
    }
  }

  if (scroll && typeof el.scrollIntoView === "function") {
    try {
      el.scrollIntoView({ block: "nearest", inline: "nearest", behavior: "auto" });
    } catch {
      el.scrollIntoView();
    }
  }

  if (!silent && onFocusChangeCb && prev !== el) {
    onFocusChangeCb(el, prev);
  }
  return el;
}

/**
 * Focuses the first valid focusable element inside the given scope (or active scope).
 */
export function focusFirst(scopeOrSelector = null, options = {}) {
  let root = null;
  if (typeof scopeOrSelector === "string" && typeof document !== "undefined") {
    root = document.querySelector(scopeOrSelector);
  } else if (scopeOrSelector && typeof scopeOrSelector.querySelectorAll === "function") {
    root = scopeOrSelector;
  }
  if (!root) {
    root = getActiveScope();
  }

  const candidates = getFocusableElements(root);
  if (candidates.length === 0) return null;
  const preferred = candidates.find(el => el.getAttribute("data-focus-default") === "true");
  return focusElement(preferred || candidates[0], options);
}

/**
 * Ensures the currently focused element is still valid and inside the active scope.
 * If not, focuses the first element in the active scope.
 */
export function refreshFocus(options = {}) {
  const scope = getActiveScope();
  const cur = getCurrentFocused();
  if (cur && (scope === document || scope.contains(cur))) {
    cur.classList.add("is-focused");
    return cur;
  }
  const candidates = getFocusableElements(scope);
  if (currentSnapshot?.scope === scope) {
    const replacement = restoreSnapshot(currentSnapshot, candidates, true);
    if (replacement) return focusElement(replacement, options);
  }
  // Entering an overlay must keep its origin available for the eventual Back.
  // Returning through nested overlays restores the most recent valid origin.
  for (let index = focusHistory.length - 1; index >= 0; index--) {
    const saved = focusHistory[index];
    if (saved.scope !== scope) continue;
    const previous = restoreSnapshot(saved, candidates, true);
    if (previous) {
      focusHistory.splice(index);
      return focusElement(previous, options);
    }
  }
  return focusFirst(scope, options);
}

function axisOverlap(aStart, aEnd, bStart, bEnd) {
  return Math.min(aEnd, bEnd) - Math.max(aStart, bStart) > 2;
}

/**
 * Moves focus deterministically in one of: "up" | "down" | "left" | "right".
 * Returns the newly focused element, or null if no candidate exists in that direction.
 */
export function move(direction) {
  const scope = getActiveScope();
  const rects = new Map();
  const candidates = getFocusableElements(scope, rects);
  if (candidates.length === 0) return null;

  const cur = getCurrentFocused();
  if (!cur || (scope !== document && !scope.contains(cur))) {
    return focusElement(candidates[0]);
  }

  const curRect = rects.get(cur) || cur.getBoundingClientRect();
  const curCx = curRect.left + curRect.width / 2;
  const curCy = curRect.top + curRect.height / 2;

  let bestEl = null;
  let bestScore = Infinity;
  let bestHasOverlap = false;

  for (let i = 0; i < candidates.length; i++) {
    const cand = candidates[i];
    if (cand === cur) continue;

    const r = rects.get(cand);
    const cx = r.left + r.width / 2;
    const cy = r.top + r.height / 2;

    let isValidDir = false;
    let primaryDist = 0;
    let perpDist = 0;
    let hasOverlap = false;

    switch (direction) {
      case "left":
        isValidDir = cx < curCx - 2;
        primaryDist = curCx - cx;
        perpDist = Math.abs(cy - curCy);
        hasOverlap = axisOverlap(curRect.top, curRect.bottom, r.top, r.bottom);
        break;
      case "right":
        isValidDir = cx > curCx + 2;
        primaryDist = cx - curCx;
        perpDist = Math.abs(cy - curCy);
        hasOverlap = axisOverlap(curRect.top, curRect.bottom, r.top, r.bottom);
        break;
      case "up":
        isValidDir = cy < curCy - 2;
        primaryDist = curCy - cy;
        perpDist = Math.abs(cx - curCx);
        hasOverlap = axisOverlap(curRect.left, curRect.right, r.left, r.right);
        break;
      case "down":
        isValidDir = cy > curCy + 2;
        primaryDist = cy - curCy;
        perpDist = Math.abs(cx - curCx);
        hasOverlap = axisOverlap(curRect.left, curRect.right, r.left, r.right);
        break;
      default:
        return null;
    }

    if (!isValidDir) continue;

    // Strongly favor elements aligned along the orthogonal axis
    const score = primaryDist + perpDist * (hasOverlap ? 0.35 : 2.6);
    if ((hasOverlap && !bestHasOverlap) || (hasOverlap === bestHasOverlap && score < bestScore)) {
      bestScore = score;
      bestHasOverlap = hasOverlap;
      bestEl = cand;
    }
  }

  if (bestEl) {
    return focusElement(bestEl, { rect: rects.get(bestEl) });
  }
  return null;
}

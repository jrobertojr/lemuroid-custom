/** One repository selection per console, shared by touch, TV and search. */
const selections = new Map();
const listeners = new Set();

export function getRepositoryFilter(consoleId) {
  return selections.get(consoleId) || "all";
}

export function setRepositoryFilter(consoleId, sourceId) {
  const next = sourceId || "all";
  if (getRepositoryFilter(consoleId) === next) return;
  selections.set(consoleId, next);
  for (const callback of listeners) callback(consoleId, next);
}

export function getRepositoryOptions(consoleId, games) {
  const sources = new Map();
  for (const game of games || []) {
    const id = game._sourceId || "bundled";
    if (id !== "all") sources.set(id, game._sourceLabel || (id === "bundled" ? "Integrado" : id));
  }
  // A partial refresh must not silently change the selected repository.
  const selected = getRepositoryFilter(consoleId);
  if (selected !== "all" && !sources.has(selected)) sources.set(selected, selected);
  return [{ id: "all", label: "Todos" }, ...Array.from(sources, ([id, label]) => ({ id, label }))];
}

export function matchesRepository(consoleId, game) {
  const selected = getRepositoryFilter(consoleId);
  return selected === "all" || (game._sourceId || "bundled") === selected;
}

export function subscribeRepositoryFilter(callback) {
  listeners.add(callback);
  return () => listeners.delete(callback);
}

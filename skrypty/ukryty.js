/* Gdy okna MEK-a nie ma na ekranie, strona dalej działa, ale ma wiedzieć, że nikt nie patrzy.
 * Dzięki temu Facebook nie pokazuje Cię jako aktywnego i nie oznacza otwartego czatu jako przeczytanego. */
(() => {
  "use strict";
  if (window.__mekHidden) return;
  let away = false;
  const get = name => Object.getOwnPropertyDescriptor(Document.prototype, name)?.get;
  const hidden = get("hidden"), state = get("visibilityState"), focus = Document.prototype.hasFocus;
  if (!hidden || !state || !focus) return;
  Object.defineProperty(document, "hidden", { configurable: true, get: () => away || hidden.call(document) });
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => away ? "hidden" : state.call(document) });
  Object.defineProperty(document, "hasFocus", { configurable: true, writable: true, value: () => !away && focus.call(document) });
  Object.defineProperty(window, "__mekHidden", { value: value => {
    value = value === true;
    if (value !== away) {
      away = value;
      document.dispatchEvent(new Event("visibilitychange", { bubbles: true }));
      window.dispatchEvent(new Event(away ? "blur" : "focus"));
    }
    return true;
  } });
})();

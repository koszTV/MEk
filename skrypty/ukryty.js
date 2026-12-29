/* Gdy okna MEK-a nie ma na ekranie, strona dalej działa, ale ma wiedzieć, że nikt nie patrzy.
 * Dzięki temu Facebook nie pokazuje Cię jako aktywnego i nie oznacza otwartego czatu jako przeczytanego.
 * Wyjątek na kilka sekund: gdy w powiadomieniu wybierzesz „Przeczytane”, a menu czatu nie zadziała. */
(() => {
  "use strict";
  if (window.__mekHidden) return;
  let away = false, look = false;
  const gone = () => away && !look;
  const get = name => Object.getOwnPropertyDescriptor(Document.prototype, name)?.get;
  const hidden = get("hidden"), state = get("visibilityState"), focus = Document.prototype.hasFocus;
  if (!hidden || !state || !focus) return;
  Object.defineProperty(document, "hidden", { configurable: true, get: () => gone() || hidden.call(document) });
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => gone() ? "hidden" : state.call(document) });
  Object.defineProperty(document, "hasFocus", { configurable: true, writable: true, value: () => !gone() && focus.call(document) });
  const change = set => {
    const before = gone(); set();
    if (gone() === before) return true;
    document.dispatchEvent(new Event("visibilitychange", { bubbles: true }));
    window.dispatchEvent(new Event(gone() ? "blur" : "focus"));
    return true;
  };
  Object.defineProperty(window, "__mekHidden", { value: value => change(() => { away = value === true; }) });
  Object.defineProperty(window, "__mekLook", { value: value => change(() => { look = value === true; }) });
})();

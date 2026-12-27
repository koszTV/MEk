/* Układ na telefon. Działa tylko na /messages i nigdy, gdy na ekranie jest pole hasła lub PIN-u.
 * Szuka elementów po roli i miejscu na ekranie, nie po klasach. Zmienia wyłącznie wygląd.
 * Bezpiecznik: jeśli po zmianie widać mniej niż przed nią, wycofuje się i zostawia stronę w spokoju. */
(() => {
  "use strict";
  let token = "__MEK_TOKEN__";
  if (window.__mekLayout) { window.__mekLayout.check(token); return; }
  const root = document.documentElement;
  const say = word => console.debug("mek:" + token + ":" + word);
  const THREAD = 'a[href*="/messages/t/"],a[href*="/messages/e2ee/t/"]';
  const FIELD = '[role="textbox"][contenteditable="true"]';

  const style = document.createElement("style");
  style.textContent = `
    html[data-mek]{--header-height:0px !important}
    html[data-mek] [data-mek-bar]{display:none !important}
    html[data-mek] [data-mek-wide]{padding-left:0 !important;padding-right:0 !important;margin-left:0 !important;margin-right:0 !important;max-width:none !important}
    html[data-mek] [data-mek-card]{margin-left:0 !important;margin-right:0 !important;border-radius:0 !important;box-shadow:none !important}
    #mek-menu{all:unset;box-sizing:border-box;flex:none;width:36px;height:36px;margin-left:8px;border-radius:50%;display:inline-flex;align-items:center;justify-content:center;cursor:pointer;background:rgba(128,128,128,.22);color:#ffb454}
    #mek-menu:active{opacity:.6}`;

  let state = "", marked = [], blocked = "", said = "", undone = 0;

  const shown = el => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth; };
  const kind = () => {
    if (location.hostname !== "www.facebook.com" || !/^\/messages(\/|$)/.test(location.pathname)) return "";
    if (document.querySelector('input[type="password"]')) return "";
    return /^\/messages\/(e2ee\/)?t\/[^/]+/.test(location.pathname) ? "chat" : "list";
  };
  const tell = word => { if (word !== said) { said = word; say(word); } };

  /** Element, którego szukamy na danym ekranie: lista rozmów albo pole pisania. */
  const anchor = now => {
    if (now === "chat") return [...document.querySelectorAll(FIELD)].filter(shown).pop();
    const links = [...document.querySelectorAll(THREAD)].filter(shown);
    if (links.length < 2) return null;
    let box = links[0];
    while (box && !links.every(a => box.contains(a))) box = box.parentElement;
    return box;
  };

  /** Górny pasek: niski, przyklejony do góry, bez rozmów w środku. Musi w nim być link do strony głównej
   *  Facebooka, inaczej to nagłówek listy albo czatu i nie wolno go ruszać. */
  const HOME = 'a[href="/"],a[href="https://www.facebook.com/"],a[aria-label="Facebook"]';
  const bars = () => {
    const found = new Set();
    for (const x of [24, innerWidth / 2, innerWidth - 24]) for (const start of document.elementsFromPoint(x, 28)) {
      let best = null;
      for (let el = start; el && el !== document.body && el !== root; el = el.parentElement) {
        const r = el.getBoundingClientRect();
        if (r.height > 80 || r.top < -4 || r.bottom > 84 || el.querySelector(THREAD + "," + FIELD + ",h1")) break;
        if (r.height >= 32) best = el;
      }
      if (best && !best.closest('[role="dialog"]')) found.add(best);
    }
    const list = [...found].filter(el => ![...found].some(o => o !== el && o.contains(el)));
    return list.some(el => el.matches(HOME) || el.querySelector(HOME)) ? list : [];
  };

  const mark = (el, name) => { el.setAttribute(name, ""); marked.push([el, name]); };
  const clear = () => { for (const [el, name] of marked) el.removeAttribute(name); marked = []; root.removeAttribute("data-mek"); };

  const score = now => {
    const a = anchor(now);
    if (!a) return -1;
    if (now === "list") return [...document.querySelectorAll(THREAD)].filter(shown).length;
    const r = a.getBoundingClientRect();
    const top = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
    return r.bottom <= innerHeight + 1 && top && (a.contains(top) || top.contains(a)) ? 1 : 0;
  };

  function apply(now) {
    const target = anchor(now);
    if (!target) return false;                      // strona jeszcze się wczytuje
    const before = score(now), width = target.getBoundingClientRect().width;
    for (const el of bars()) mark(el, "data-mek-bar");
    // Karta z rozmowami: pierwszy zaokrąglony przodek prawie na całą szerokość. Marginesy zdejmujemy od niej w górę.
    let card = target;
    while (card && card !== document.body) {
      const r = card.getBoundingClientRect(), s = getComputedStyle(card);
      if (r.width >= innerWidth * 0.8 && r.width <= innerWidth && parseFloat(s.borderTopLeftRadius) > 0 && r.height > innerHeight * 0.4) break;
      card = card.parentElement;
    }
    if (card && card !== document.body) {
      mark(card, "data-mek-card");
      for (let el = card.parentElement; el && el !== root; el = el.parentElement) mark(el, "data-mek-wide");
    }
    root.setAttribute("data-mek", now);
    const after = score(now), wide = target.getBoundingClientRect().width;
    if (after < before || wide < width - 2 || root.scrollWidth > innerWidth + 2) {
      clear();
      undone++;
      blocked = now;                                // na tym ekranie nie próbujemy drugi raz
      tell("undone-" + now);
      return true;
    }
    return true;
  }

  /** Mały przycisk MEK-a w nagłówku listy, obok przycisków Messengera. */
  function button() {
    let b = document.getElementById("mek-menu");
    if (b && shown(b)) return true;
    b?.remove();
    const title = [...document.querySelectorAll('h1,[role="heading"]')].find(h => shown(h) && h.getBoundingClientRect().top < 200 && !h.closest('[role="dialog"]'));
    if (!title) return false;
    const line = title.getBoundingClientRect(), mid = line.top + line.height / 2;
    const near = [...document.querySelectorAll('[role="button"],a[aria-label],button')].filter(el => {
      const r = el.getBoundingClientRect();
      return shown(el) && r.width >= 28 && r.width <= 48 && Math.abs(r.top + r.height / 2 - mid) < 16 && r.left > line.left + 40;
    }).sort((x, y) => x.getBoundingClientRect().left - y.getBoundingClientRect().left);
    if (!near.length) return false;
    // Rząd przycisków: najbliższy przodek ułożony poziomo.
    let row = near[near.length - 1].parentElement;
    while (row && !(getComputedStyle(row).display.includes("flex") && getComputedStyle(row).flexDirection === "row" && row.contains(near[0]))) row = row.parentElement;
    if (!row || row.getBoundingClientRect().height > 80) return false;
    b = document.createElement("button");
    b.id = "mek-menu"; b.type = "button"; b.setAttribute("aria-label", "Menu MEK");
    b.innerHTML = '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M5 18V6l7 7 7-7v12"/></svg>';
    b.addEventListener("click", e => { e.preventDefault(); e.stopPropagation(); say("menu"); });
    row.append(b);
    const r = b.getBoundingClientRect();
    if (r.right > innerWidth + 1 || r.left < 0) { b.remove(); return false; }
    return true;
  }

  function check() {
    const now = kind();
    if (!now) { if (state) { clear(); state = ""; } tell("off"); return; }
    if (!style.isConnected) (document.head || root).append(style);
    if (now !== state) { clear(); state = now; blocked = ""; }
    if (blocked === now) return;
    if (!root.hasAttribute("data-mek") || marked.some(([el]) => !el.isConnected) || late()) { clear(); if (!apply(now)) return; }
    if (blocked === now) return;
    // Pasek aplikacji chowa się dopiero, gdy menu MEK-a jest dostępne na stronie.
    if (now === "list") tell(button() ? "ready" : "nomenu"); else tell(said === "nomenu" ? "nomenu" : "ready");
  }
  /** Pasek potrafi dojść po liście rozmów; wtedy trzeba go jeszcze schować. */
  const late = () => !marked.some(m => m[1] === "data-mek-bar") && bars().length > 0;

  // Pierwsza zmiana od razu, następne najwyżej co 150 ms, w spoczynku nic.
  let last = 0, timer = 0;
  const soon = () => {
    if (timer) return;
    const wait = Math.max(0, last + 150 - performance.now());
    timer = setTimeout(() => { timer = 0; last = performance.now(); try { check(); } catch (e) { clear(); blocked = state; tell("error"); } }, wait);
  };
  new MutationObserver(soon).observe(root, { childList: true, subtree: true });
  addEventListener("popstate", soon);
  addEventListener("resize", soon);
  window.__mekLayout = { check: next => { if (next !== token) { token = next; said = ""; } soon(); }, status: () => ({ state, blocked, said, undone, marks: marked.map(m => m[1]).sort() }) };
  soon();
})();

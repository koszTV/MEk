/* Układ na telefon. Działa tylko na /messages i nigdy, gdy na ekranie jest pole hasła lub PIN-u.
 * Szuka elementów po roli i miejscu na ekranie, nie po klasach. Zmienia wyłącznie wygląd.
 * Bezpiecznik: jeśli po zmianie widać mniej niż przed nią, wycofuje się i zostawia stronę w spokoju. */
(() => {
  "use strict";
  let token = "__MEK_TOKEN__";
  if (window.__mekLayout) { window.__mekLayout.check(token); return; }
  const root = document.documentElement;
  const say = word => console.log("mek:" + token + ":" + word);
  const THREAD = 'a[href*="/messages/t/"],a[href*="/messages/e2ee/t/"]';
  const threads = () => [...document.querySelectorAll(THREAD)].filter(a => /\/t\/[^/?#]+/.test(a.getAttribute("href")) && shown(a));
  const FIELD = '[role="textbox"][contenteditable="true"]';

  const style = document.createElement("style");
  style.textContent = `
    html[data-mek]{--header-height:0px !important}
    html[data-mek] [data-mek-bar]{display:none !important}
    html[data-mek] [data-mek-wide]{padding-left:0 !important;padding-right:0 !important;margin-left:0 !important;margin-right:0 !important;max-width:none !important}
    html[data-mek][data-mek-full] [data-mek-tall]{height:100vh !important;min-height:0 !important;max-height:none !important;padding-top:0 !important;padding-bottom:0 !important;margin-top:0 !important;margin-bottom:0 !important}
    html[data-mek][data-mek-full]{overflow:hidden !important}
    html[data-mek="new"][data-mek-full]{overflow:hidden auto !important}
    html[data-mek][data-mek-full] [data-mek-pull]{margin-bottom:-100vh !important}
    html[data-mek] [data-mek-card]{margin-left:0 !important;margin-right:0 !important;border-radius:0 !important;box-shadow:none !important}
    #mek-menu{all:unset;box-sizing:border-box;position:absolute;z-index:1;width:36px;height:36px;border-radius:50%;display:flex;align-items:center;justify-content:center;cursor:pointer;background:rgba(128,128,128,.22);color:#ffb454}
    #mek-menu:active{opacity:.6}`;

  let why = "", cardNow = null, state = "", marked = [], blocked = "", said = "", undone = 0;

  const shown = el => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth; };
  const side = () => [...document.querySelectorAll('[role="navigation"]')].find(n => n.querySelector(THREAD)) || null;
  /** Mierzy listę bez naszych zmian. Inaczej wymuszona wysokość udawałaby, że zwinięta lista jest otwarta. */
  const listOpen = () => {
    const list = side(); if (!list) return false;
    const mine = ["data-mek", "data-mek-full"].map(n => [n, root.getAttribute(n)]).filter(x => x[1] !== null);
    for (const [n] of mine) root.removeAttribute(n);
    const r = list.getBoundingClientRect();
    for (const [n, v] of mine) root.setAttribute(n, v);
    return r.width > innerWidth * 0.6 && r.height > innerHeight * 0.4;
  };
  const kind = () => {
    if (location.hostname !== "www.facebook.com" || !/^\/messages(\/|$)/.test(location.pathname)) return "";
    if (document.querySelector('input[type="password"]')) return "";
    if (/^\/messages\/new(\/|$)/.test(location.pathname)) return listOpen() ? "list" : "new";
    if (!/^\/messages\/(e2ee\/)?t\/[^/]+/.test(location.pathname)) return "list";
    // Strzałka wstecz na stronie pokazuje listę, ale adres zostaje w czacie. Liczy się to, co widać.
    return listOpen() ? "list" : "chat";
  };
  const tell = word => { if (word !== said) { said = word; say(word); } };

  /** Element, którego szukamy na danym ekranie: lista rozmów, pole pisania albo pole „Do:”. */
  const anchor = now => {
    if (now === "new") return [...document.querySelectorAll('[role="main"] input,[role="main"] ' + FIELD)].find(shown);
    if (now === "chat") return [...document.querySelectorAll(FIELD)].filter(shown).pop();
    const links = threads();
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
  const clear = () => { for (const [el, name] of marked) el.removeAttribute(name); marked = []; root.removeAttribute("data-mek"); root.removeAttribute("data-mek-full"); };

  /** Czy środek elementu naprawdę widać, a nie coś, co leży na nim. */
  const onTop = el => {
    const r = el.getBoundingClientRect(), top = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
    return !!top && (el.contains(top) || top.contains(el));
  };
  const score = now => {
    const a = anchor(now);
    if (!a) return -1;
    if (now === "list") return threads().length;
    return a.getBoundingClientRect().bottom <= innerHeight + 1 && onTop(a) ? 1 : 0;
  };

  function apply(now) {
    const target = anchor(now);
    if (!target) return false;                      // strona jeszcze się wczytuje
    const before = score(now), width = target.getBoundingClientRect().width;
    const bottom = el => el.getBoundingClientRect().bottom;
    for (const el of bars()) mark(el, "data-mek-bar");
    // Karta z rozmowami: pierwszy zaokrąglony przodek prawie na całą szerokość. Marginesy zdejmujemy od niej w górę.
    let card = target;
    while (card && card !== document.body) {
      const r = card.getBoundingClientRect(), s = getComputedStyle(card);
      if (r.width >= innerWidth * 0.8 && r.width <= innerWidth && parseFloat(s.borderTopLeftRadius) > 0 && r.height > innerHeight * 0.4) break;
      card = card.parentElement;
    }
    cardNow = card && card !== document.body ? card : null;
    // Treść listy jest dużo dłuższa niż ekran, więc mierzymy okno, w którym się przewija, a nie samą treść.
    let inside = target;
    if (now === "list") while (inside && inside !== card && getComputedStyle(inside).overflowY === "visible") inside = inside.parentElement;
    if (!inside) inside = target;
    const under = cardNow ? bottom(card) - bottom(inside) : 0;
    if (cardNow) {
      mark(card, "data-mek-card");
      for (let el = card.parentElement; el && el !== root; el = el.parentElement) mark(el, "data-mek-wide");
      // Facebook liczy wysokość jako „ekran minus pasek” na sztywno, więc po schowaniu paska zostaje pusty pas.
      for (let el = card; el && el !== root; el = el.parentElement) {
        if (el.getBoundingClientRect().height < innerHeight * 0.6) continue;
        mark(el, "data-mek-tall");
        if (parseFloat(getComputedStyle(el).marginBottom) < -innerHeight / 2) mark(el, "data-mek-pull");
      }
    }
    root.setAttribute("data-mek", now);
    if (cardNow) {
      root.setAttribute("data-mek-full", "");
      const r = card.getBoundingClientRect();
      // Pełna wysokość zostaje tylko wtedy, gdy karta wypełnia ekran, a jej środek urósł razem z nią.
      // Pole „Do:” jest u góry, a podpowiedzi mogą wystawać poza kartę, więc tam liczy się sama karta.
      const off = [["top", Math.abs(r.top) > 2], ["bottom", Math.abs(r.bottom - innerHeight) > 2], ["inside", now !== "new" && Math.abs(bottom(card) - bottom(inside) - under) > 6],
        ["scroll", now !== "new" && root.scrollHeight > innerHeight + 2], ["score", score(now) < before]].filter(x => x[1]).map(x => x[0]);
      why = off.join(" ");
      if (off.length) root.removeAttribute("data-mek-full");
    }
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

  /** Mały przycisk MEK-a w nagłówku listy, na lewo od przycisków Messengera. Nie bierze udziału w układzie strony,
   *  więc niczego nie przesuwa. Gdy nie ma na niego miejsca, zostaje pasek aplikacji. */
  function button() {
    let b = document.getElementById("mek-menu");
    if (b && shown(b)) return true;
    b?.remove();
    const title = [...document.querySelectorAll('h1,[role="heading"]')].find(h => { const r = h.getBoundingClientRect(); return shown(h) && r.width > 20 && r.height > 12 && r.top < 200 && !h.closest('[role="dialog"]'); });
    if (!title) return false;
    const range = document.createRange(); range.selectNodeContents(title);
    const line = title.getBoundingClientRect(), text = range.getBoundingClientRect(), mid = line.top + line.height / 2;
    const near = [...document.querySelectorAll('[role="button"],a[aria-label],button')].filter(el => {
      const r = el.getBoundingClientRect();
      return shown(el) && r.width >= 28 && r.width <= 48 && Math.abs(r.top + r.height / 2 - mid) < 16 && r.left > line.left + 40;
    }).sort((x, y) => x.getBoundingClientRect().left - y.getBoundingClientRect().left);
    if (!near.length) return false;
    let home = title.parentElement;
    while (home && !(home.contains(near[0]) && getComputedStyle(home).position !== "static")) home = home.parentElement;
    if (!home || home === document.body) return false;
    const first = near[0].getBoundingClientRect(), box = home.getBoundingClientRect(), size = 36;
    const gap = near[1] ? Math.min(16, Math.max(4, near[1].getBoundingClientRect().left - first.right)) : 8;
    const textEnd = [...title.querySelectorAll("a,span")].reduce((end, el) => el.children.length ? end : Math.max(end, el.getBoundingClientRect().right), 0) || text.right;
    if (first.left - gap - size < textEnd + 4) return false;
    b = document.createElement("button");
    b.id = "mek-menu"; b.type = "button"; b.setAttribute("aria-label", "Menu MEK");
    b.style.right = box.right - first.left + gap + "px";
    b.style.top = first.top + (first.height - size) / 2 - box.top + "px";
    b.innerHTML = '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M5 18V6l7 7 7-7v12"/></svg>';
    b.addEventListener("click", e => { e.preventDefault(); e.stopPropagation(); say("menu"); });
    home.append(b);
    const r = b.getBoundingClientRect(), hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
    if (r.right > innerWidth || r.left < 0 || !hit || !b.contains(hit)) { b.remove(); return false; }
    return true;
  }

  // ---- okna Facebooka ----
  const windows = () => [...document.querySelectorAll('[role="dialog"],[role="alertdialog"]')];
  const words = d => [...d.querySelectorAll('[role="button"],button')].map(b => (b.getAttribute("aria-label") || "") + " " + b.textContent).join(" ");
  const isCall = d => { const w = words(d); return /odbierz|akcept|przyjmij|accept|answer/i.test(w) && /odrzu|decline|ignor|reject/i.test(w); };
  const outside = d => { const r = d.getBoundingClientRect(), y = r.top + r.height / 2; return r.width > 60 && r.height > 60 && (y < 0 || y > innerHeight) && getComputedStyle(d).visibility !== "hidden"; };
  /** Okno połączenia musi być widać zawsze, a na telefonie nasz układ potrafił je wypchnąć poza ekran.
   *  Dlatego na czas połączenia układ schodzi z drogi. Tak samo, gdy inne okno wyląduje poza ekranem. */
  let rescued = null, looked = 0;
  function giveWay() {
    const open = windows();
    if (rescued && !(rescued.isConnected && rescued.getBoundingClientRect().height > 0)) rescued = null;
    rescued = open.find(isCall) || rescued || (root.hasAttribute("data-mek") && open.find(outside)) || null;
    if (open.length !== looked) { looked = open.length; if (looked) setTimeout(soon, 500); } // okna wjeżdżają z animacją
    return !!rescued;
  }

  // ---- panel informacji o czacie ----
  let extra = [];
  const drop = () => { for (const [el, name] of extra) el.removeAttribute(name); extra = []; };
  /** Facebook nie usuwa czatu pod panelem, tylko go zwija, więc pole pisania dalej jest na stronie, ale zasłonięte. */
  const covered = () => { const field = anchor("chat"); return !field || !onTop(field); };
  function panel(now) {
    if (now !== "chat" || !root.hasAttribute("data-mek") || windows().some(shown) || !covered()) return drop();
    if (extra.length && extra.every(([el]) => el.isConnected)) return;
    drop();
    let card = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
    while (card && card !== document.body) {
      const r = card.getBoundingClientRect();
      if (r.width >= innerWidth * 0.8 && r.height > innerHeight * 0.4 && parseFloat(getComputedStyle(card).borderTopLeftRadius) > 0) break;
      card = card.parentElement;
    }
    if (!card || card === document.body || card.hasAttribute("data-mek-card")) return;
    const add = (el, name) => { if (!el.hasAttribute(name)) { el.setAttribute(name, ""); extra.push([el, name]); } };
    const width = card.getBoundingClientRect().width, had = root.hasAttribute("data-mek-full");
    root.setAttribute("data-mek-full", "");
    add(card, "data-mek-card");
    for (let el = card; el && el !== root; el = el.parentElement) {
      if (el !== card) add(el, "data-mek-wide");
      if (el.getBoundingClientRect().height >= innerHeight * 0.6) add(el, "data-mek-tall");
    }
    const r = card.getBoundingClientRect();
    if (Math.abs(r.top) > 2 || Math.abs(r.bottom - innerHeight) > 2 || r.width < width - 2 || root.scrollWidth > innerWidth + 2) { drop(); if (!had) root.removeAttribute("data-mek-full"); }
  }

  // Lista zwija się i rozwija samą zmianą stylu, której obserwator treści nie widzi.
  let sized = null, sizedMain = null, away = false;
  const sizes = new ResizeObserver(() => soon());
  function check() {
    const list = side(), main = document.querySelector('[role="main"]');
    if (list !== sized || main !== sizedMain) { sizes.disconnect(); sized = list; sizedMain = main; for (const e of [list, main]) if (e) sizes.observe(e); }
    const now = kind();
    if (!now) { if (state) { drop(); clear(); state = ""; } tell("off"); return; }
    if (!style.isConnected) (document.head || root).append(style);
    if (giveWay()) { if (!away) { away = true; drop(); clear(); } return; }
    if (away) { away = false; state = ""; }          // okno zniknęło: układ wraca, nawet jeśli w trakcie się wycofał
    if (now !== state) { drop(); clear(); state = now; blocked = ""; }
    if (blocked === now) return;
    if (!root.hasAttribute("data-mek") || marked.some(([el]) => !el.isConnected) || late()) { clear(); if (!apply(now)) return; }
    if (blocked === now) return;
    const open = extra.length > 0;
    panel(now);
    if (open && !extra.length) { clear(); if (!apply(now) || blocked === now) return; } // panel zniknął: czat mierzymy od nowa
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
    timer = setTimeout(() => { timer = 0; last = performance.now(); try { check(); } catch (e) { drop(); clear(); blocked = state; tell("error"); } }, wait);
  };
  new MutationObserver(soon).observe(root, { childList: true, subtree: true });
  addEventListener("popstate", soon);
  addEventListener("resize", soon);
  window.__mekLayout = { check: next => { if (next !== token) { token = next; said = ""; } soon(); }, status: () => ({ okno: away, panel: extra.length, state, blocked, said, undone, full: root.hasAttribute("data-mek-full"), why, menu: !!document.getElementById("mek-menu"),
    card: cardNow?.isConnected ? ["left", "top", "width", "height"].map(k => Math.round(cardNow.getBoundingClientRect()[k])) : null, marks: [...new Set(marked.map(m => m[1]))].map(n => n.slice(9) + " " + marked.filter(m => m[1] === n).length) }) };
  soon();
})();

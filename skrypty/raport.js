/* Raport układu: role, wymiary i style, potrzebne do dopasowania strony. Uruchamiany tylko z menu.
 * Nazwiska i treści nigdy do niego nie trafiają: zostają wyłącznie słowa z listy poniżej, reszta to „…”. */
(() => {
  "use strict";
  if (document.querySelector('input[type="password"]')) return "Na tym ekranie raport jest wyłączony.";
  const WORDS = new Set(("facebook messenger czaty czat wątków wątki lista rozmowa rozmowy rozmów wiadomość wiadomości wiadomością napisz wyślij wysyłanie naciśnij enter aby aa " +
    "otwórz zamknij wstecz wróć nowa nowy menu ustawienia opcje więcej inne konta konto szukaj wyszukaj w na i z do o się nie połączenie połączenia głosowe wideo zadzwoń rozpocznij " +
    "informacje konwersacji konwersacja szczegóły naklejkę naklejka naklejki gif emoji polub kciuk plik pliki załącz dodaj zdjęcie zdjęcia nagraj klip głosowy audio odpowiedz reaguj reakcja " +
    "powiadomienia twój profil strona główna zawartość dolna górna nagłówek stopka wszystkie nieprzeczytane grupy społeczności archiwum prośby marketplace przewiń dół " +
    "ty min godz dzień dni tydz tyg teraz nieprzeczytana odpowiedzieć kontynuować oznacz jako przeczytane wyciszono aktywny aktywna wysłano dzwoni dzwonił dzwoniła dzwoniłał ciebie ci cię wysłał wysłała wysłałał odbierz odrzuć ignoruj odebrać zaakceptuj akceptuj przyjmij napisał napisała napisałał dołącz wideo nieodebrane nieodebrana przychodzące trwa użytkownik od chats chat message messages send open close back new more menu search voice video call info sticker file photo").split(" "));
  const clean = text => (text || "").trim().split(/\s+/).slice(0, 12).map(w => WORDS.has(w.toLowerCase().replace(/[^\p{L}]/gu, "")) ? w.replace(/[^\p{L}]/gu, "") : "…").join(" ").replace(/(… ?)+/g, "… ").trim();
  const path = href => { try { return new URL(href, location.href).pathname.split("/").map(p => ["", "messages", "t", "e2ee", "new", "requests", "archived", "groupcall"].includes(p) ? p : "#").join("/"); } catch (_) { return "?"; } };
  const n = Math.round;
  const describe = el => {
    const r = el.getBoundingClientRect(), s = getComputedStyle(el), out = [el.tagName.toLowerCase()];
    for (const a of ["role", "type", "contenteditable", "aria-expanded", "aria-selected", "aria-current"]) if (el.hasAttribute(a)) out.push(a + "=" + el.getAttribute(a).slice(0, 20));
    if (el.hasAttribute("aria-label")) out.push('label="' + clean(el.getAttribute("aria-label")) + '"');
    if (el.tagName === "A") out.push("href=" + path(el.getAttribute("href") || ""));
    out.push([n(r.left), n(r.top), n(r.width), n(r.height)].join(","));
    if (s.position !== "static") out.push(s.position + (s.zIndex !== "auto" ? " z" + s.zIndex : ""));
    if (s.display !== "block") out.push(s.display + (s.display.includes("flex") && s.flexDirection !== "row" ? " " + s.flexDirection : ""));
    if (s.overflowY !== "visible") out.push("oy-" + s.overflowY + (el.scrollHeight > el.clientHeight + 2 ? " sh" + el.scrollHeight : ""));
    for (const [k, v] of [["pad", s.padding], ["mar", s.margin], ["rad", s.borderRadius], ["minw", s.minWidth], ["maxw", s.maxWidth]]) if (v && !/^(0px|auto|none)( 0px)*$/.test(v)) out.push(k + " " + v);
    if (s.transform !== "none") out.push("transform");
    return out.join(" ");
  };
  // Mierzymy stronę bez układu MEK-a, żeby zobaczyć, co naprawdę daje Facebook. Oko tego nie zauważy.
  const root = document.documentElement, on = root.getAttribute("data-mek"), layout = window.__mekLayout?.status() || null;
  root.removeAttribute("data-mek");
  try {
  const lines = [], seen = new Set();
  lines.push("MEK raport 5", "ekran " + innerWidth + "x" + innerHeight + " dpr " + devicePixelRatio, "strona " + document.documentElement.scrollWidth + "x" + document.documentElement.scrollHeight,
    "adres " + path(location.href), "header-height " + (getComputedStyle(document.documentElement).getPropertyValue("--header-height").trim() || "brak"),
    "układ " + JSON.stringify(layout));
  const visible = el => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && r.bottom > -50 && r.top < innerHeight + 400; };
  const chain = (name, el) => {
    if (!el) { lines.push("## " + name + ": brak"); return; }
    lines.push("## " + name);
    const up = [];
    for (let e = el; e && e !== document.documentElement; e = e.parentElement) up.push(e);
    up.reverse().forEach((e, i) => { if (seen.has(e)) return; seen.add(e); lines.push(i + " " + describe(e)); });
  };
  const all = q => [...document.querySelectorAll(q)].filter(visible);
  const threads = all('a[href*="/messages/t/"],a[href*="/messages/e2ee/t/"]');
  chain("lista", threads[0]);
  chain("pole pisania", all('[role="textbox"][contenteditable="true"]').pop());
  chain("wiadomość", all('[role="main"] [role="row"],[role="main"] [role="gridcell"]').pop());
  chain("pasek", document.elementsFromPoint(24, 28)[0]);
  // Budowa wiersza rozmowy: po niej MEK poznaje nową wiadomość.
  lines.push("## powiadomienia " + JSON.stringify(window.__mekNews?.status() || null));
  const seenNow = window.__mekNews?.seen?.();
  for (const t of seenNow?.titles || []) lines.push('tytuł "' + clean(t) + '"');
  if (seenNow?.picture?.length) { lines.push("ekran podczas połączenia"); for (const e of seenNow.picture) lines.push("  " + e.tag + " " + e.role + ' label="' + clean(e.label) + '" "' + clean(e.text) + '" ' + e.at); }
  if (seenNow?.dialog) { lines.push("okno połączenia"); for (const e of seenNow.dialog) lines.push("  " + e.tag + " " + e.role + ' label="' + clean(e.label) + '" "' + clean(e.text) + '"'); }
  for (const row of threads.filter(a => /\/t\/\d/.test(a.getAttribute("href"))).slice(0, 4)) {
    lines.push("wiersz " + describe(row));
    for (const e of [...row.querySelectorAll("*")].slice(0, 90)) {
      const own = [...e.childNodes].filter(n => n.nodeType === 3 && n.data.trim()).map(n => clean(n.data)).join("|"), s = getComputedStyle(e);
      const r = e.getBoundingClientRect(), dot = r.width >= 6 && r.width <= 16 && Math.abs(r.width - r.height) < 2 && !e.children.length;
      if (!own && !dot && !e.hasAttribute("aria-label") && !/^(img|image|title|abbr|time)$/i.test(e.tagName)) continue;
      lines.push("  " + describe(e) + (own ? ' "' + own + '" w' + s.fontWeight : "") + (dot ? " tło " + s.backgroundColor : ""));
    }
  }
  lines.push("## elementy, rozmów na liście " + threads.length);
  const roles = all('[role]:not([role="presentation"]):not([role="none"]):not([role="row"]):not([role="gridcell"]):not([role="img"]),h1,h2,input,textarea,button,video,audio').filter(e => !seen.has(e) && !threads.slice(2).some(t => t === e || t.contains(e))).slice(0, 110);
  for (const e of roles) lines.push("- " + describe(e));
  return lines.join("\n").slice(0, 24000);
  } finally { if (on !== null) root.setAttribute("data-mek", on); }
})()

/* Rozpoznaje nowe wiadomości na liście rozmów i mówi o nich aplikacji. Niczego nie wysyła i nie klika sam.
 * Czat rozpoznaje po identyfikatorze z linku, nigdy po nazwie. Działa też, gdy otwarty jest czat, bo lista zostaje na stronie. */
(() => {
  "use strict";
  let token = "__MEK_TOKEN__";
  if (window.__mekNews) { window.__mekNews.token(token); return; }
  const SINCE = Number("__MEK_SINCE__") || 0; // kiedy ostatnio słuchaliśmy; 0 = okno było otwarte
  const say = (word, data) => console.log("mek:" + token + ":" + word + " " + JSON.stringify(data));
  const PATH = /^\/messages\/(?:e2ee\/)?t\/(\d{1,25})\/?$/;
  const OWN = /^(ty|you)\s*:/i, TYPING = /^(\S+\s+)?(pisze|typing)\s*(…|\.\.\.)?$/i;
  const SENDING = /^(wysyłanie|sending|nie wysłano|nie udało się wysłać|not sent|couldn.t send)/i; // stan Twojej wiadomości, a nie nowa
  const SEALED = /^(wiadomości i rozmowy są chron|messages and calls are (secured|end))/i;
  const HINT = /^(odpowiedzieć|kontynuować|reply|continue)\s*\?$/i;
  const UNREAD = /nieprzeczytan|unread/i, MUTED = /wycisz|muted/i;

  /** „5 min” → 5, „2 godz.” → 120. Null, gdy to nie jest czas. */
  const age = text => {
    const t = text.trim().toLowerCase().replace(/ /g, " ");
    if (/^(teraz|przed chwilą|właśnie teraz|now|just now)$/.test(t)) return 0;
    const m = /^(\d{1,3})\s*(s|sek\.?|sekund\S*|min\.?|m|godz\.?|h|g\.?|dzień|dni|d\.?|tydz\.?|tyg\.?|tygodni\S*|w|mies\.?|r\.?|rok|lat\S?|y)$/.exec(t);
    if (!m) return null;
    const u = m[2], n = +m[1];
    if (/^s/.test(u)) return 0;
    if (/^mies/.test(u)) return n * 43200;
    if (/^m/.test(u)) return n;
    if (/^[gh]/.test(u)) return n * 60;
    if (/^d/.test(u)) return n * 1440;
    if (/^(t|w)/.test(u)) return n * 10080;
    return n * 525600;
  };

  function read(link) {
    let path; try { path = new URL(link.getAttribute("href"), location.href).pathname; } catch (_) { return null; }
    const id = PATH.exec(path)?.[1];
    if (!id) return null;
    const pieces = []; let hint = "";
    const walk = document.createTreeWalker(link, NodeFilter.SHOW_TEXT);
    for (let n = walk.nextNode(); n; n = walk.nextNode()) {
      const text = n.data.replace(/\s+/g, " ");
      if (!text.trim() || !n.parentElement) continue;
      const range = document.createRange(); range.selectNodeContents(n);
      const r = range.getBoundingClientRect(), box = n.parentElement.getBoundingClientRect();
      if (box.width <= 2 || box.height <= 2 || r.width === 0) { hint += " " + text; continue; } // napis tylko dla czytników ekranu
      pieces.push({ text, top: r.top + r.height / 2, bold: parseInt(getComputedStyle(n.parentElement).fontWeight) >= 600 });
    }
    if (!pieces.length) return null;
    const first = pieces[0].top, name = pieces.filter(p => Math.abs(p.top - first) < 9), rest = pieces.filter(p => p.top - first >= 9);
    let when = null; const kept = [];
    for (const p of rest) for (const part of p.text.split("·")) {
      const t = part.trim();
      if (!t || HINT.test(t)) continue;
      const a = age(t);
      if (a !== null) { when = a; continue; }
      kept.push({ text: t, bold: p.bold });
    }
    // Emoji bywają obrazkami; wtedy ich opis jest w alt.
    let text = kept.map(k => k.text).join(" ").trim();
    if (!text) text = [...link.querySelectorAll("img[alt]")].map(i => i.alt).filter(a => a && a.length < 9).join("");
    const face = [...link.querySelectorAll("image,img")].map(i => i.getAttribute("xlink:href") || i.getAttribute("href") || i.getAttribute("src") || "").find(u => /^https:\/\/[a-z0-9.-]+\.fbcdn\.net\//.test(u)) || "";
    const labels = [...link.querySelectorAll("[aria-label],title")].map(e => e.getAttribute("aria-label") || e.textContent).join(" ");
    return {
      id, path, name: name.map(p => p.text.trim()).join(" ").slice(0, 100), text: text.slice(0, 500), age: when, face,
      unread: UNREAD.test(hint) || UNREAD.test(labels) || (kept.length > 0 && kept.some(k => k.bold)), own: OWN.test(text), muted: MUTED.test(labels) || MUTED.test(hint)
    };
  }

  const chats = new Map(), waiting = new Map(), called = new Map(), missedAt = new Map();
  // Nieodebrane połączenie na liście nie musi wyglądać jak nieprzeczytana wiadomość.
  const MISSED = /nieodebran|dzwonił|missed (video |voice |audio )?call|called you/i;
  const CALL = /dzwoni|połączeni|\bcall(s|ed|ing)?\b/i, SENT = /wiadomo|message/i;
  let started = false, last = 0, beat = 0, sent = 0, newsAt = 0, rowsNow = new Map();

  // ---- tytuł karty i okno połączenia ----
  // Gdy ktoś dzwoni albo pisze, a nikt nie patrzy, Facebook mruga tytułem strony. To najszybszy sygnał o połączeniu.
  const usual = new Set(), flashed = new Map(), titles = [];
  const plain = text => (text || "").replace(/^\s*\(\d+\+?\)\s*/, "").replace(/\s+/g, " ").trim();
  const isUsual = t => !t || usual.has(t) || /^(messenger|facebook|czaty|chats)(\s*[|·–-]\s*(messenger|facebook))?$/i.test(t);
  let pending = null, dialog = null, dialogSeen = false;

  /** Jedno połączenie to jedno powiadomienie, choć widać je w tytule, w oknie i na liście. */
  function call(row, text, rings) {
    // Dzwonek i wpis „nieodebrane” to jedno połączenie. Kolejny dzwonek po przerwie to już nowe.
    if (!rings) missedAt.set(row.id, Date.now()); else if (Date.now() - (missedAt.get(row.id) || 0) < 5000) return; // lista mówi już, że nieodebrane
    if (rings ? ringing === row.id : Date.now() - (called.get(row.id) || 0) < 120000) return;
    called.set(row.id, Date.now()); sent++; newsAt = Date.now();
    say("news", { id: row.id, path: row.path, name: row.name, text: rings ? "Dzwoni do Ciebie" : "📞 " + text.slice(0, 200), face: row.face, again: true, call: !!rings });
    if (rings) { ringing = row.id; ringAt = Date.now(); ringDialog = dialogSeen; setTimeout(ringCheck, 2000); [200, 2500].forEach(ms => setTimeout(photograph, ms)); }
  }

  /** Dzwonek milknie, gdy strona przestaje mówić o połączeniu. */
  let ringDialog = false, ringing = null, ringAt = 0, ringTitle = 0, picture = [];
  function ringCheck() {
    if (!ringing) return;
    watchDialog(); if (dialogSeen) ringDialog = true;
    if (ringDialog && !dialogSeen || !dialogSeen && Date.now() - Math.max(ringTitle, ringAt) > 7000 || Date.now() - ringAt > 60000) { say("hush", { id: ringing }); ringing = null; return; }
    setTimeout(ringCheck, 2000);
  }

  /** Co strona pokazuje podczas połączenia: do raportu, żeby dopasować przyciski Odbierz i Odrzuć. */
  function photograph() {
    const seen = [...document.querySelectorAll('[role="button"],button,[role="dialog"],[role="alertdialog"],[role="alert"],iframe,audio')].filter(e =>
      /odbierz|akcept|przyjmij|odrzu|ignoruj|dołącz|accept|answer|decline|join/i.test(e.getAttribute("aria-label") || "") || /^(IFRAME|AUDIO)$/.test(e.tagName) || !e.closest('[role="navigation"],[role="main"],[role="banner"]')).slice(0, 30);
    picture = seen.map(e => { const r = e.getBoundingClientRect(); return { tag: e.tagName.toLowerCase(), role: e.getAttribute("role") || "", label: e.getAttribute("aria-label") || "", text: e.tagName === "DIV" && e.querySelector("div div div") ? "" : e.textContent.slice(0, 80), at: [r.left, r.top, r.width, r.height].map(Math.round).join(",") }; });
  }

  /** Kogo dotyczy tekst: pełna nazwa z listy, a samo imię tylko wtedy, gdy pasuje dokładnie jedna rozmowa. */
  const norm = s => " " + s.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim() + " ";
  function who(text) {
    const low = norm(text), all = [...rowsNow.values()].filter(r => norm(r.name).trim());
    let hits = all.filter(r => low.includes(norm(r.name)));
    if (!hits.length) hits = all.filter(r => low.includes(norm(r.name.split(" ")[0])));
    if (hits.length > 1) { const now = hits.filter(r => r.age !== null && r.age <= 2); if (now.length) hits = now; }
    return hits.length === 1 ? hits[0] : null;
  }

  /** Tytuł mruga na zmianę „(1) Messenger” i „Ktoś wysłał wiadomość”. Powrót tej samej liczby to nie jest nowa wiadomość,
   *  więc mówimy aplikacji (pustym „news”), że już o niej wie. Inaczej brałaby każde mrugnięcie za nowość i wibrowała bez końca. */
  let count = 0, zero = 0, calmed = -9999, lastTitle = "";
  function watchCount() {
    if (document.title === lastTitle) return;
    lastTitle = document.title;
    const n = +(/^\s*\((\d+)/.exec(lastTitle)?.[1] || 0);
    if (!n) { if (!zero && isUsual(plain(lastTitle))) zero = setTimeout(() => { zero = 0; count = 0; }, 8000); return; } // naprawdę wszystko przeczytane
    clearTimeout(zero); zero = 0;
    if (n <= count && document.hidden && performance.now() - calmed > 4000) { calmed = performance.now(); say("news", {}); }
    count = n;
  }

  function watchTitle() {
    watchCount();
    const t = plain(document.title);
    if (!document.hidden) { if (t && !CALL.test(t) && !SENT.test(t)) usual.add(t); return; }
    if (isUsual(t)) return;
    if (CALL.test(t)) ringTitle = Date.now();
    const seen = flashed.get(t) || 0; flashed.set(t, Date.now());
    if (Date.now() - seen < (CALL.test(t) ? 7000 : 90000)) return;               // to samo mruganie co przed chwilą
    titles.push(t); if (titles.length > 6) titles.shift();
    pending = { text: t, at: Date.now(), call: CALL.test(t) };
    soon();
  }

  /** Okno przychodzącego połączenia: ma przyciski odebrania i odrzucenia. Niczego nie klikamy. */
  function watchDialog() {
    const found = [...document.querySelectorAll('[role="dialog"],[role="alertdialog"]')].find(d => {
      const labels = [...d.querySelectorAll('[role="button"],button')].map(b => (b.getAttribute("aria-label") || "") + " " + b.textContent).join(" ");
      return /odbierz|akcept|przyjmij|accept|answer/i.test(labels) && /odrzu|decline|ignor|reject/i.test(labels);
    });
    if (found && !dialogSeen) {
      dialog = [...found.querySelectorAll('[role],button,h1,h2,h3,span')].filter(e => e.hasAttribute("aria-label") || ![...e.children].length && e.textContent.trim()).slice(0, 25)
        .map(e => ({ tag: e.tagName.toLowerCase(), role: e.getAttribute("role") || "", label: e.getAttribute("aria-label") || "", text: e.children.length ? "" : e.textContent }));
      if (document.hidden) pending = { text: (found.getAttribute("aria-label") || "") + " " + [...found.querySelectorAll("*")].filter(e => !e.children.length).map(e => e.textContent).join(" "), at: Date.now(), call: true };
    }
    dialogSeen = !!found;
  }

  function resolve() {
    watchDialog();
    if (!pending) return;
    const wait = Date.now() - pending.at, row = who(pending.text);
    if (pending.call) {
      if (row) { // dzwoni tylko to, co trwa, także w czacie z wyciszonymi wiadomościami
        const rings = !/nieodebran|missed|dzwonił/i.test(pending.text) && (dialogSeen || Date.now() - ringTitle < 3500);
        if (rings || !row.muted) call(row, pending.text, rings);
        pending = null;
      }
    } else if (newsAt >= pending.at - 5000) pending = null; // lista rozmów już o tym powiedziała
    else if (wait > 6000) {
      if (row && !row.muted) { sent++; newsAt = Date.now(); say("news", { id: row.id, path: row.path, name: row.name, text: pending.text, face: row.face, again: true }); }
      pending = null;
    }
    if (pending && wait > 20000) pending = null;
    if (pending) setTimeout(soon, 1500);
  }

  function scan() {
    beat = Date.now();
    if (!/^\/messages(\/|$)/.test(location.pathname) || document.querySelector('input[type="password"]')) return beat;
    const rows = new Map();
    for (const a of document.querySelectorAll('a[href*="/messages/"][href*="/t/"]')) {
      if (a.closest('[role="main"],[role="dialog"]')) continue;
      const row = read(a);
      if (row && !rows.has(row.id)) rows.set(row.id, row);
    }
    if (!rows.size) return beat;
    const quiet = Math.ceil((beat - (started ? last : SINCE || beat)) / 60000); // ile minut nas nie było
    const baseline = !started && !SINCE;
    let place = -1;
    for (const row of rows.values()) {
      place++;
      const old = chats.get(row.id);
      if (TYPING.test(row.text) || SENDING.test(row.text)) continue;
      if (row.unread && SEALED.test(row.text)) {
        // Treść jeszcze się odszyfrowuje. Chwilę poczekaj, żeby nie powiadamiać dwa razy.
        const since = waiting.get(row.id) || beat; waiting.set(row.id, since);
        if (beat - since < 5000) { setTimeout(soon, 1500); continue; }
        row.text = "Nowa wiadomość";
      } else waiting.delete(row.id);
      if (old?.unread && !row.unread) say("read", { id: row.id });
      const again = !!old && old.unread && old.text === row.text && old.age !== null && row.age !== null && row.age < old.age;
      const missed = !row.unread && !row.own && MISSED.test(row.text);
      const fresh = row.age === null ? place < 3 && started : row.age <= quiet + (started ? 3 : 0);
      if (!baseline && row.unread && !row.own && !row.muted && fresh && (!old || !old.unread || old.text !== row.text || again)) {
        sent++; newsAt = beat;
        say("news", { id: row.id, path: row.path, name: row.name, text: row.text, face: row.face, again });
      }
      else if (!baseline && missed && !row.muted && fresh && old && (old.text !== row.text || old.age !== null && row.age !== null && row.age < old.age)) call(row, row.text);
      chats.set(row.id, row);
    }
    rowsNow = rows;
    resolve();
    started = true; last = beat;
    return beat;
  }

  let timer = 0, ran = -1000;
  const soon = () => { if (!timer) timer = setTimeout(() => { timer = 0; ran = performance.now(); try { scan(); } catch (_) {} }, Math.max(60, ran + 700 - performance.now())); };
  new MutationObserver(() => { watchTitle(); soon(); }).observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ["href", "aria-label"] });
  window.__mekNews = {
    token: next => { token = next; }, scan,
    open: path => {
      const id = PATH.exec(path)?.[1]; if (!id) return false;
      if (PATH.exec(location.pathname)?.[1] === id) return true;
      const a = [...document.querySelectorAll('a[href*="/t/' + id + '"]')].find(x => PATH.exec(new URL(x.href).pathname)?.[1] === id);
      if (!a) return false;
      a.click(); return true;
    },
    status: () => ({ rozmowy: chats.size, nieprzeczytane: [...chats.values()].filter(c => c.unread).length, bezCzasu: [...chats.values()].filter(c => c.age === null).length, beznazwy: [...chats.values()].filter(c => !c.name).length, zgloszone: sent, tytuly: titles.length }),
    seen: () => ({ titles: [...titles], dialog, picture }),
    unread: id => { scan(); return chats.get(id)?.unread; },
    unique: id => { const c = chats.get(id); return !!c && [...chats.values()].filter(x => norm(x.name) === norm(c.name)).length === 1; }
  };
  watchTitle();
  soon();
})();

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

  const chats = new Map(), waiting = new Map();
  let started = false, last = 0, beat = 0, sent = 0;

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
      if (TYPING.test(row.text)) continue;
      if (row.unread && SEALED.test(row.text)) {
        // Treść jeszcze się odszyfrowuje. Chwilę poczekaj, żeby nie powiadamiać dwa razy.
        const since = waiting.get(row.id) || beat; waiting.set(row.id, since);
        if (beat - since < 5000) { setTimeout(soon, 1500); continue; }
        row.text = "Nowa wiadomość";
      } else waiting.delete(row.id);
      if (old?.unread && !row.unread) say("read", { id: row.id });
      const again = !!old && old.unread && old.text === row.text && old.age !== null && row.age !== null && row.age < old.age;
      const fresh = row.age === null ? place < 3 && started : row.age <= quiet + (started ? 3 : 0);
      if (!baseline && row.unread && !row.own && !row.muted && fresh && (!old || !old.unread || old.text !== row.text || again)) {
        sent++;
        say("news", { id: row.id, path: row.path, name: row.name, text: row.text, face: row.face, again });
      }
      chats.set(row.id, row);
    }
    started = true; last = beat;
    return beat;
  }

  let timer = 0, ran = -1000;
  const soon = () => { if (!timer) timer = setTimeout(() => { timer = 0; ran = performance.now(); try { scan(); } catch (_) {} }, Math.max(60, ran + 700 - performance.now())); };
  new MutationObserver(soon).observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ["href", "aria-label"] });
  window.__mekNews = {
    token: next => { token = next; }, scan,
    open: path => {
      const id = PATH.exec(path)?.[1]; if (!id) return false;
      if (PATH.exec(location.pathname)?.[1] === id) return true;
      const a = [...document.querySelectorAll('a[href*="/t/' + id + '"]')].find(x => PATH.exec(new URL(x.href).pathname)?.[1] === id);
      if (!a) return false;
      a.click(); return true;
    },
    status: () => ({ rozmowy: chats.size, nieprzeczytane: [...chats.values()].filter(c => c.unread).length, bezCzasu: [...chats.values()].filter(c => c.age === null).length, beznazwy: [...chats.values()].filter(c => !c.name).length, zgloszone: sent })
  };
  soon();
})();

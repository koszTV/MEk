/* Wykonuje to, co wybierzesz w powiadomieniu: Odpowiedz, Przeczytane, Odbierz, Odrzuć. Sam z siebie nic nie robi.
 * Odpowiedź idzie tylko do czatu o tym samym identyfikatorze. Przy najmniejszej wątpliwości nie wysyła i mówi dlaczego. */
(() => {
  "use strict";
  let token = "__MEK_TOKEN__";
  if (window.__mekAct) { window.__mekAct.token(token); return; }
  const done = (job, ok, why) => console.log("mek:" + token + ":done " + JSON.stringify({ job, ok, why: why || "" }));
  const PATH = /^\/messages\/(?:e2ee\/)?t\/(\d{1,25})\/?$/;
  const FIELD = '[role="textbox"][contenteditable="true"]';
  const here = () => PATH.exec(location.pathname)?.[1] || "";
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const until = async (check, ms) => { for (const end = Date.now() + ms; Date.now() < end; await sleep(120)) { const v = check(); if (v) return v; } return null; };
  const norm = s => (s || "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
  const label = e => e?.getAttribute("aria-label") || "";
  const locked = () => !!document.querySelector('input[type="password"]');
  const field = () => [...document.querySelectorAll(FIELD)].filter(f => f.closest('[role="main"]') && !f.closest('[role="dialog"]')).pop() || null;
  const typed = f => (f.innerText || "").replace(/[\u200b\ufeff]/g, "").replace(/\s+/g, " ").trim() || [...f.querySelectorAll("img")].map(i => i.alt || "?").join("");
  // Messenger zamienia „:)” na buźkę, a emoji na obrazek, więc porównujemy litery i cyfry. Pole było puste, zatem wszystko w nim jest nasze.
  const letters = s => s.replace(/[^\p{L}\p{N}]/gu, ""), plain = s => letters(s.replace(/(^|\s)[:;=]['-]?[a-z0-9](?=\s|$)/gi, " "));
  const matches = (now, message) => now === message || !!now && [letters(message), plain(message)].includes(letters(now));
  const caret = f => { f.focus({ preventScroll: true }); const r = document.createRange(), s = getSelection(); r.selectNodeContents(f); r.collapse(false); s.removeAllRanges(); s.addRange(r); };
  const WAYS = [
    (f, t) => document.execCommand("insertText", false, t),
    (f, t) => { const d = new DataTransfer(); d.setData("text/plain", t); f.dispatchEvent(new ClipboardEvent("paste", { clipboardData: d, bubbles: true, cancelable: true })); }
  ];

  /** Wpisuje tekst do pustego pola. Drugi sposób tylko wtedy, gdy po pierwszym pole nadal jest puste. Zwraca "" albo powód. */
  async function put(f, message, same) {
    for (const way of WAYS) {
      caret(f);
      await sleep(80); // edytor musi najpierw zobaczyć nowe miejsce kursora, inaczej gubi tekst
      if (!same()) return "pole:zmiana";
      if (typed(f)) break;
      try { way(f, message); } catch (_) {}
      await until(() => typed(f), 600);
      await sleep(150); // edytor potrafi wycofać albo podmienić tekst chwilę później
      if (!same()) return "pole:zmiana";
      if (typed(f)) break;
    }
    if (!typed(f)) return "pole:puste";
    if (matches(typed(f), message)) return "";
    caret(f); document.execCommand("selectAll"); await sleep(80); if (same()) document.execCommand("delete");
    return "pole:inny tekst";
  }

  async function reply(job, id, path, name, text) {
    const message = text.replace(/\s+/g, " ").trim();
    if (!message) return done(job, false, "pusta");
    if (locked()) return done(job, false, "zablokowane");
    let moved = false, step = "start", pressed = false;
    try {
      const old = field(), oldLabel = label(old);
      if (here() !== id) {
        moved = true;
        if (!window.__mekNews?.open(path)) return done(job, false, "czat");
      }
      // Adres zmienia się szybciej niż pole pisania. Stare pole należy jeszcze do poprzedniej rozmowy.
      const right = f => f && here() === id && (!moved || !old || f !== old || label(f) !== oldLabel && norm(label(f)).includes(norm(name)) && window.__mekNews.unique(id));
      let target = null, why = "czat";
      const same = () => here() === id && field() === target && target.isConnected;
      // Strona potrafi podmienić pole, gdy czat się dogrywa. Dlatego czekamy na spokojne pole, a po podmianie próbujemy jeszcze raz, o ile nowe jest puste.
      for (let turn = 0; turn < 2; turn++) {
        step = "czat";
        let calm = null, since = 0;
        target = await until(() => { const f = field(); if (!right(f)) { calm = null; return null; } if (f !== calm) { calm = f; since = Date.now(); } return Date.now() - since >= 600 ? f : null; }, 10000);
        if (!target) return done(job, false, "czat");
        if (typed(target)) return done(job, false, turn ? "pole:zmiana" : "szkic"); // nie mieszamy z tym, co sam zacząłeś pisać
        step = "pole"; why = await put(target, message, same);
        if (why !== "pole:zmiana") break;
      }
      if (why) return done(job, false, why);
      if (!same()) return done(job, false, "pole:zmiana");
      step = "wysyłanie";
      // Przycisk wysyłania, nigdy kciuk ani głosówka. Gdy go nie ma, zostaje Enter.
      const button = [...target.closest('[role="main"]').querySelectorAll('[role="button"],button')].filter(b => /wyślij|wysłać|send/i.test(label(b)) && !/polub|kciuk|like|thumb|głosow|voice|plik|file|naklejk|gif/i.test(label(b))).pop();
      pressed = true;
      if (button) button.click();
      else for (const type of ["keydown", "keypress", "keyup"]) target.dispatchEvent(new KeyboardEvent(type, { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true, cancelable: true }));
      const empty = await until(() => { const f = field(); return f && !typed(f); }, 8000);
      done(job, !!empty, empty ? "" : "niepewne");
    } catch (_) { done(job, false, pressed ? "niepewne" : "blad:" + step); }
    finally { if (moved && document.hidden && here() === id) { await sleep(400); if (here() === id) history.back(); } }
  }

  /** Link i przycisk „Więcej” tego jednego wiersza listy. */
  const line = id => {
    const link = [...document.querySelectorAll('a[href*="/t/' + id + '"]')].find(a => PATH.exec(new URL(a.href).pathname)?.[1] === id && !a.closest('[role="main"]'));
    for (let box = link?.parentElement, i = 0; box && i < 8; box = box.parentElement, i++) {
      if ([...box.querySelectorAll('a[href*="/t/"]')].some(a => { const x = PATH.exec(new URL(a.href).pathname)?.[1]; return x && x !== id; })) break;
      const button = [...box.querySelectorAll('[role="button"],button')].find(b => /^(więcej|more|menu)/i.test(label(b)));
      if (button) return { link, button };
    }
    return { link };
  };

  async function read(job, id) {
    if (locked()) return done(job, false, "zablokowane");
    const isRead = () => window.__mekNews?.unread(id) === false;
    let moved = false, looked = false, why = "menu";
    try {
      const { link, button } = line(id);
      if (!link) return done(job, false, "czat");
      if (isRead()) return done(job, true);
      if (button) {
        button.click();
        const item = await until(() => [...document.querySelectorAll('[role="menuitem"]')].find(m => /oznacz jako przeczytan|mark as read/i.test(m.textContent + " " + label(m))), 3000);
        if (item) { item.click(); why = "niepewne"; }
        else if (document.querySelector('[role="menu"]')) { document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", code: "Escape", keyCode: 27, bubbles: true })); button.click(); }
        if (item && await until(isRead, 5000)) return done(job, true);
      }
      // Bez menu: otwórz czat i pokaż stronie, że ktoś na niego patrzy, tak jak po dotknięciu powiadomienia.
      if (!document.hidden || !window.__mekLook) return done(job, false, why);
      if (here() !== id) { moved = true; if (!window.__mekNews.open(new URL(link.href).pathname)) return done(job, false, why); }
      if (!await until(() => here() === id && field(), 9000)) return done(job, false, "czat");
      looked = true; __mekLook(true);
      const ok = await until(isRead, 6000);
      done(job, !!ok, ok ? "" : "niepewne");
    } catch (_) { done(job, false, "blad:" + why); }
    finally {
      if (looked) __mekLook(false);
      if (moved && document.hidden && here() === id) { await sleep(400); if (here() === id) history.back(); }
    }
  }

  const YES = /odbierz|akceptuj|przyjmij|accept|answer/i, NO = /odrzu[ćc]|ignoruj|decline|reject|ignore/i;
  /** Przycisk połączenia. Szuka po opisie, a gdy go nie ma, po napisie. Nigdy w liście, w czacie ani na pasku. */
  function press(which) {
    const b = [...document.querySelectorAll('[role="button"],button,a[role="link"]')].filter(e => {
      const t = label(e) || e.textContent.trim();
      const r = e.getBoundingClientRect();
      return t.length < 60 && which.test(t) && r.width > 0 && r.height > 0 && !e.closest('[role="navigation"],[role="log"],[role="banner"]');
    });
    const best = b.find(e => !/wideo|video/i.test(label(e))) || b[0];
    if (!best) return false;
    best.click(); return true;
  }

  window.__mekAct = {
    token: next => { token = next; },
    reply: (job, id, path, name, text) => { reply(job, id, path, name, text); return true; },
    read: (job, id) => { read(job, id); return true; },
    answer: () => press(YES), decline: () => press(NO)
  };
})();

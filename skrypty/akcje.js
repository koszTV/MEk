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
  const typed = f => (f.innerText || "").replace(/[\u200b\ufeff]/g, "").replace(/\s+/g, " ").trim();

  async function reply(job, id, path, name, text) {
    const message = text.replace(/\s+/g, " ").trim();
    if (!message) return done(job, false, "pusta");
    if (locked()) return done(job, false, "zablokowane");
    let moved = false;
    try {
      const old = field(), oldLabel = label(old);
      if (here() !== id) {
        moved = true;
        if (!window.__mekNews?.open(path)) return done(job, false, "czat");
      }
      // Adres zmienia się szybciej niż pole pisania. Stare pole należy jeszcze do poprzedniej rozmowy.
      const right = f => f && (!moved || !old || f !== old || label(f) !== oldLabel && norm(label(f)).includes(norm(name)) && window.__mekNews.unique(id));
      const target = await until(() => { const f = field(); return here() === id && right(f) ? f : null; }, 9000);
      if (!target) return done(job, false, "czat");
      await sleep(600);
      const same = () => here() === id && field() === target && target.isConnected;
      if (!same()) return done(job, false, "czat");
      if (typed(target)) return done(job, false, "szkic"); // nie mieszamy z tym, co sam zacząłeś pisać
      target.focus();
      const range = document.createRange(); range.selectNodeContents(target); range.collapse(false);
      const selection = getSelection(); selection.removeAllRanges(); selection.addRange(range);
      document.execCommand("insertText", false, message);
      await sleep(350);
      if (typed(target) !== message || !same()) {
        if (target.isConnected && typed(target)) { target.focus(); document.execCommand("selectAll"); document.execCommand("delete"); }
        return done(job, false, "pole");
      }
      // Przycisk wysyłania, nigdy kciuk ani głosówka. Gdy go nie ma, zostaje Enter.
      const button = [...target.closest('[role="main"]').querySelectorAll('[role="button"],button')].filter(b => /wyślij|wysłać|send/i.test(label(b)) && !/polub|kciuk|like|thumb|głosow|voice|plik|file|naklejk|gif/i.test(label(b))).pop();
      if (button) button.click();
      else for (const type of ["keydown", "keypress", "keyup"]) target.dispatchEvent(new KeyboardEvent(type, { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true, cancelable: true }));
      const empty = await until(() => { const f = field(); return f && !typed(f); }, 8000);
      done(job, !!empty, empty ? "" : "niepewne");
    } catch (_) { done(job, false, "blad"); }
    finally { if (moved && document.hidden && here() === id) { await sleep(400); history.back(); } }
  }

  async function read(job, id) {
    if (locked()) return done(job, false, "zablokowane");
    try {
      const link = [...document.querySelectorAll('a[href*="/t/' + id + '"]')].find(a => PATH.exec(new URL(a.href).pathname)?.[1] === id && !a.closest('[role="main"]'));
      let button = null;
      for (let box = link?.parentElement, i = 0; box && i < 8 && !button; box = box.parentElement, i++) {
        const others = [...box.querySelectorAll('a[href*="/t/"]')].some(a => { const x = PATH.exec(new URL(a.href).pathname)?.[1]; return x && x !== id; });
        if (others) break;
        button = [...box.querySelectorAll('[role="button"],button')].find(b => /^(więcej|more|menu)/i.test(label(b)));
      }
      if (!button) return done(job, false, "menu");
      button.click();
      const item = await until(() => [...document.querySelectorAll('[role="menuitem"]')].find(m => /oznacz jako przeczytan|mark as read/i.test(m.textContent)), 4000);
      if (!item) { document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", code: "Escape", keyCode: 27, bubbles: true })); button.click(); return done(job, false, "menu"); }
      item.click();
      const ok = await until(() => window.__mekNews?.unread(id) === false, 6000);
      done(job, !!ok, ok ? "" : "niepewne");
    } catch (_) { done(job, false, "blad"); }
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

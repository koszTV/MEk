import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import * as strona from "./strona.mjs";
const { people } = strona;
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT || "playwright");
const layout = readFileSync(new URL("../skrypty/layout.js", import.meta.url), "utf8").replace("__MEK_TOKEN__", "T");
const report = readFileSync(new URL("../skrypty/raport.js", import.meta.url), "utf8");
const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined });
const LIST = "https://www.facebook.com/messages/", CHAT = "https://www.facebook.com/messages/e2ee/t/100000/";
let count = 0, list, chat, html, real;
async function open(url, body, width = 384) {
  const context = await browser.newContext({ viewport: { width, height: 707 }, hasTouch: true });
  const page = await context.newPage(), said = [];
  page.on("console", m => { if (m.text().startsWith("mek:T:")) said.push(m.text().slice(6)); });
  page.on("pageerror", e => { throw e; });
  await page.route("**/*", r => r.fulfill({ contentType: "text/html; charset=utf-8", body }));
  await page.goto(url);
  return { page, said, run: async () => { await page.evaluate(layout); await page.waitForTimeout(400); }, status: () => page.evaluate(() => __mekLayout.status()), done: () => context.close() };
}
const test = async (name, body) => { await body(); count++; console.log("OK", name); };
const box = (page, q) => page.locator(q).first().boundingBox();

for (const [name, l, c, h] of [["atrapa ogólna", strona.list, strona.chat, strona.page], ["atrapa z raportu", strona.list2, strona.chat2, strona.page2]]) {
console.log("==", name); list = l; chat = c; html = h; real = h === strona.page2;
await test("lista zajmuje cały ekran, pasek znika, przycisk MEK-a działa", async () => {
  const t = await open(LIST, html(list)); await t.run();
  const card = await box(t.page, ".card");
  assert.equal(card.x, 0); assert.equal(card.width, 384);
  if (real) { assert.equal(card.y, 0); assert.equal(card.height, 707); const g = await box(t.page, ".grid"); assert.equal(g.y + g.height, 707); }
  assert.equal(await t.page.locator(".bar >> visible=true").count(), 0);
  assert.deepEqual(t.said, ["ready"]);
  await t.page.locator("#mek-menu").tap(); assert.equal(t.said.at(-1), "menu");
  const m = await box(t.page, "#mek-menu"), plus = await box(t.page, "[aria-label='Nowa wiadomość']");
  const dots = await box(t.page, "[aria-label^='Ustawienia']"), title = await box(t.page, "h1:not(.sr)");
  assert.ok(m.x + m.width <= dots.x && Math.abs(m.y - dots.y) <= 1 && m.x > title.x + 70 && plus.x > dots.x);
  assert.equal(new URL(t.page.url()).pathname, "/messages/"); await t.done();
});
await test("czat: pole pisania zostaje na ekranie i działa, nagłówek zostaje", async () => {
  const t = await open(CHAT, html(chat)); await t.run();
  assert.equal((await box(t.page, "[role=main].card, [role=main] .card")).width, 384);
  assert.ok(await t.page.locator("[aria-label='Wstecz']").isVisible());
  assert.ok(await t.page.locator("[aria-label^='Rozpocznij']").first().isVisible());
  if (real) { const c = await box(t.page, ".main .card"), w = await box(t.page, ".write"); assert.deepEqual([c.y, c.height, w.y + w.height], [0, 707, 707]); }
  await t.page.locator("[role=textbox]").tap(); await t.page.keyboard.type("Zażółć gęślą");
  assert.equal(await t.page.locator("[role=textbox]").innerText(), "Zażółć gęślą");
  await t.page.setViewportSize({ width: 384, height: 450 }); await t.page.waitForTimeout(400);
  const f = await box(t.page, "[role=textbox]"); assert.ok(f.y + f.height <= 450 && f.y > 350);
  assert.equal(await t.page.evaluate(() => document.documentElement.scrollHeight <= innerHeight + 1), true);
  assert.equal(await t.page.evaluate(() => document.activeElement.getAttribute("role")), "textbox"); await t.done();
});
await test("przejścia lista → czat → lista bez przeładowania", async () => {
  const t = await open(LIST, html(list)); await t.run();
  for (let i = 0; i < 3; i++) for (const [url, body, state] of [[CHAT, chat, "chat"], [LIST, list, "list"]]) {
    await t.page.evaluate(([u, b]) => { history.pushState(0, "", u); app.innerHTML = b; }, [url, body]); await t.page.waitForTimeout(400);
    const s = await t.status(); assert.equal(s.state, state); assert.equal(s.undone, 0);
    assert.equal((await box(t.page, state === "chat" ? "[role=main].card, [role=main] .card" : ".card")).width, 384);
    if (real) assert.equal(s.full, true);
    assert.equal(await t.page.locator("#mek-menu").count(), state === "list" ? 1 : 0);
  }
  await t.done();
});
await test("logowanie, hasło, PIN i inne strony: nic się nie zmienia", async () => {
  for (const [url, body] of [["https://www.facebook.com/login/", list], [LIST, list + "<input type=password style='position:fixed;top:300px'>"], ["https://www.facebook.com/messagesx", list], ["https://m.facebook.com/messages/", list]]) {
    const t = await open(url, html(body)); await t.run();
    assert.equal((await box(t.page, ".card")).x, 16); assert.equal(await t.page.locator("style").count(), 1);
    assert.equal(await t.page.locator("#mek-menu").count(), 0); await t.done();
  }
});
await test("okno PIN-u w trakcie wyłącza układ, po zamknięciu wraca", async () => {
  const t = await open(LIST, html(list)); await t.run();
  await t.page.evaluate(() => { const i = document.createElement("input"); i.type = "password"; i.id = "pin"; document.body.append(i); }); await t.page.waitForTimeout(400);
  assert.equal(await t.page.evaluate(() => document.documentElement.hasAttribute("data-mek")), false); assert.equal(t.said.at(-1), "off");
  await t.page.evaluate(() => pin.remove()); await t.page.waitForTimeout(400);
  assert.equal(t.said.at(-1), "ready"); await t.done();
});
await test("bezpiecznik: gdy zmiana psuje stronę, układ się wycofuje", async () => {
  const bad = "html[data-mek] .write{position:fixed;top:2000px}";
  const t = await open(CHAT, html(chat, bad)); await t.run();
  assert.equal((await t.status()).undone, 1); assert.equal((await box(t.page, "[role=main].card, [role=main] .card")).x, 16);
  await t.page.evaluate(() => { for (let i = 0; i < 5; i++) app.append(document.createElement("i")); }); await t.page.waitForTimeout(500);
  assert.equal((await t.status()).undone, 1); assert.deepEqual(t.said, ["undone-chat"]); await t.done();
});
await test("nieznana budowa strony: bez błędu i bez zmian", async () => {
  const t = await open(LIST, html("<p>coś innego</p>")); await t.run();
  assert.equal(await t.page.evaluate(() => document.documentElement.hasAttribute("data-mek")), false); assert.deepEqual(t.said, []); await t.done();
});
await test("bez paska Facebooka nagłówek czatu i listy jest nietykalny", async () => {
  const t = await open(CHAT, html(chat, "[role=banner],.bar{display:none!important}")); await t.run();
  assert.ok(await t.page.locator("[aria-label='Wstecz']").isVisible()); assert.ok(await t.page.locator("[aria-label^='Rozpocznij']").first().isVisible()); await t.done();
});
await test("w spoczynku skrypt nic nie robi", async () => {
  const t = await open(LIST, html(list)); await t.run();
  const n = await t.page.evaluate(async () => { let n = 0; const o = document.elementsFromPoint; document.elementsFromPoint = function () { n++; return o.apply(this, arguments); }; await new Promise(r => setTimeout(r, 1500)); return n; });
  assert.equal(n, 0); await t.done();
});
await test("raport nie zawiera nazwisk, treści ani numerów rozmów", async () => {
  for (const [url, body] of [[LIST, list], [CHAT, chat]]) {
    const t = await open(url, html(body)); await t.run();
    const text = await t.page.evaluate(report);
    for (const secret of [...people.flatMap(p => p.split(" ")), "tajna", "treść", "10000"]) assert.ok(!text.includes(secret), secret);
    assert.ok(text.includes("role=navigation") || text.includes("role=main")); assert.ok(text.length > 500 && text.length < 24001);
    if (process.env.SHOW) console.log(text); await t.done();
  }
  const t = await open(LIST, html(list + "<input type=password>")); assert.equal(await t.page.evaluate(report), "Na tym ekranie raport jest wyłączony."); await t.done();
});
}
await test("gdy pełna wysokość by coś ucięła, zostaje samo schowanie paska", async () => {
  html = strona.page2; const t = await open(LIST, html(strona.list2, ".gridbox{flex:none;height:458px}")); await t.run();
  const s = await t.status(); assert.equal(s.full, false); assert.equal(s.why, "inside"); assert.equal(s.undone, 0); assert.equal((await box(t.page, ".card")).x, 0); await t.done();
});
await test("strzałka wstecz na stronie: adres zostaje w czacie, a widać listę", async () => {
  const t = await open(CHAT, html(strona.chat2)); await t.run(); assert.equal((await t.status()).state, "chat");
  // Facebook zmienia tu tylko style, bez dokładania elementów.
  await t.page.evaluate(() => { const n = document.querySelector("[role=navigation].card"); n.style.cssText = ""; const m = document.querySelector("[role=main]"); m.style.cssText = "width:12px;flex:none;overflow:hidden"; }); await t.page.waitForTimeout(700);
  const s = await t.status(); assert.equal(s.state, "list"); assert.equal(s.full, true); const c = await box(t.page, "[role=navigation].card"); assert.deepEqual([c.x, c.y, c.height], [0, 0, 707]);
  await t.page.evaluate(() => { document.querySelector("[role=navigation].card").style.cssText = "position:absolute;height:0;width:300px"; document.querySelector("[role=main]").style.cssText = ""; }); await t.page.waitForTimeout(700);
  assert.equal((await t.status()).state, "chat"); await t.done();
});
// Tak jak na nagraniu z 29.12: Facebook dokłada okno pod stroną i przesuwa je ujemnym marginesem, już po ułożeniu ekranu.
const ringing = (t, buttons) => t.page.evaluate(b => { const page = document.body.firstElementChild; page.style.marginBottom = "-100vh"; page.insertAdjacentHTML("afterend", '<div id="over" style="position:relative;height:100vh;display:flex;align-items:center;justify-content:center;background:#0009"><div role="dialog" aria-label="Okno" style="width:300px;height:320px;background:#333">' + b.map(x => '<div role="button" aria-label="' + x + '">x</div>').join("") + "</div></div>"); }, buttons);
const inView = t => t.page.evaluate(() => { const r = document.querySelector("[role=dialog]").getBoundingClientRect(); return r.top >= 0 && r.bottom <= innerHeight; });
await test("okno połączenia i inne okna są zawsze widoczne, potem wraca pełny ekran", async () => {
  for (const [url, body, card] of [[CHAT, strona.chat2, ".main .card"], [LIST, strona.list2, "[role=navigation].card"]]) for (const b of [["Odrzuć", "Zaakceptuj"], ["Anuluj", "Zapisz"]]) {
    const t = await open(url, html(body)); await t.run(); assert.equal((await t.status()).full, true);
    await ringing(t, b); await t.page.waitForTimeout(900); assert.equal(await inView(t), true, b[0]);
    await t.page.evaluate(() => { for (let i = 0; i < 3; i++) app.append(document.createElement("i")); }); await t.page.waitForTimeout(700); assert.equal(await inView(t), true, "nie miga");
    await t.page.evaluate(() => { over.remove(); document.body.firstElementChild.style.marginBottom = ""; }); await t.page.waitForTimeout(700);
    const s = await t.status(); assert.deepEqual([s.full, s.undone, s.blocked], [true, 0, ""]); const c = await box(t.page, card); assert.deepEqual([c.x, c.y, c.height], [0, 0, 707]); await t.done();
  }
});
await test("po połączeniu odebranym na liście układ wraca także w niższym oknie", async () => {
  const t = await open(CHAT, html(strona.chat2)); await t.run(); await ringing(t, ["Odrzuć", "Zaakceptuj"]); await t.page.waitForTimeout(400);
  await t.page.evaluate(b => { history.pushState(0, "", "/messages/"); app.innerHTML = b; }, strona.list2); await t.page.waitForTimeout(400); assert.equal(await inView(t), true);
  await t.page.evaluate(() => { over.remove(); document.body.firstElementChild.style.marginBottom = ""; }); await t.page.setViewportSize({ width: 384, height: 670 }); await t.page.waitForTimeout(700);
  const c = await box(t.page, "[role=navigation].card"); assert.deepEqual([c.x, c.y, c.height], [0, 0, 670]); assert.ok(await t.page.locator("#mek-menu").isVisible()); await t.done();
});
await test("informacje o czacie na cały ekran, po powrocie czat bez zmian", async () => {
  const t = await open(CHAT, html(strona.chat2)); await t.run();
  await t.page.evaluate(() => { const m = document.querySelector("[role=main]"); m.style.display = "none"; m.insertAdjacentHTML("afterend", '<div id="info" class="z col" style="height:calc(100vh - 88px)"><div class="card col" style="flex:1;margin-left:16px;border-radius:12px;width:368px"><h2>Informacje</h2></div></div>'); }); await t.page.waitForTimeout(700);
  const c = await box(t.page, "#info .card"); assert.deepEqual([c.x, c.y, c.height], [0, 0, 707]);
  await t.page.evaluate(() => { info.remove(); document.querySelector("[role=main]").style.display = ""; }); await t.page.waitForTimeout(700);
  const s = await t.status(); assert.deepEqual([s.full, s.panel, s.undone], [true, 0, 0]); const w = await box(t.page, ".write"); assert.equal(w.y + w.height, 707); await t.done();
});
const NEW = "https://www.facebook.com/messages/new/";
await test("nowa wiadomość na cały ekran, podpowiedzi widać i da się je przewinąć, także z klawiaturą", async () => {
  for (const height of [707, 440]) {
    const t = await open(NEW, html(strona.new2)); await t.page.setViewportSize({ width: 384, height }); await t.run();
    const s = await t.status(), c = await box(t.page, ".to"); assert.deepEqual([s.state, s.full, s.undone, c.x, c.y, c.width, c.height], ["new", true, 0, 0, 0, 384, height]);
    assert.ok(await t.page.locator("[role=main] [aria-label='Wstecz']").isVisible()); assert.equal(t.said.at(-1), "ready");
    const top = await t.page.evaluate(() => { const r = document.querySelector("[role=option]").getBoundingClientRect(), e = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2); return e.getAttribute("role"); }); assert.equal(top, "option");
    await t.page.locator("[role=option]").last().scrollIntoViewIfNeeded(); const last = await box(t.page, "[role=option] >> nth=-1"); assert.ok(last.y + last.height <= height + 1, "ostatnia podpowiedź");
    await t.page.locator("[role=combobox][aria-label^='Wyślij']").tap(); await t.page.keyboard.type("Zo"); assert.equal(await t.page.locator("[role=combobox][aria-label^='Wyślij']").inputValue(), "Zo"); await t.done();
  }
});
await test("lista → nowa wiadomość → czat → lista: każdy ekran pełny", async () => {
  const t = await open(LIST, html(strona.list2)); await t.run();
  for (const [url, body, state, card] of [[NEW, strona.new2, "new", ".to"], [CHAT, strona.chat2, "chat", ".main .card"], [LIST, strona.list2, "list", "[role=navigation].card"], [NEW, strona.new2, "new", ".to"], [LIST, strona.list2, "list", "[role=navigation].card"]]) {
    await t.page.evaluate(([u, b]) => { history.pushState(0, "", u); app.innerHTML = b; }, [url, body]); await t.page.waitForTimeout(450);
    const s = await t.status(), c = await box(t.page, card); assert.deepEqual([s.state, s.full, s.undone, c.x, c.y, c.height], [state, true, 0, 0, 0, 707]);
  }
  await t.done();
});
await test("prawdziwe informacje o czacie: zwinięty czat pod panelem nie przeszkadza, po zamknięciu czat znów pełny", async () => {
  // Raz panel otwarty w trakcie czatu, raz od razu po wczytaniu strony.
  for (const first of [strona.chat2, strona.info2]) {
    const t = await open(CHAT, html(first)); await t.run();
    await t.page.evaluate(b => { app.innerHTML = b; }, strona.info2); await t.page.waitForTimeout(700);
    const c = await box(t.page, ".info"); assert.deepEqual([c.x, c.y, c.width, c.height], [0, 0, 384, 707]);
    assert.ok(await t.page.locator(".info [aria-label='Wstecz']").isVisible()); assert.equal(await t.page.evaluate(() => document.documentElement.scrollWidth), 384);
    await t.page.evaluate(b => { app.innerHTML = b; }, strona.chat2); await t.page.waitForTimeout(700);
    const s = await t.status(), w = await box(t.page, ".write"); assert.deepEqual([s.full, s.panel, s.undone, w.y + w.height], [true, 0, 0, 707]); await t.done();
  }
});
await test("krótka lista też wypełnia ekran", async () => {
  const t = await open(LIST, html(strona.list2.replace(/(<a role="link" href="\/messages\/e2ee[\s\S]*?<\/a>){12}/, m => m.split("</a>").slice(0, 3).join("</a>") + "</a>"))); await t.run();
  assert.equal(await t.page.locator(".rows a").count(), 3); assert.equal((await t.status()).full, true); await t.done();
});
await test("długi tytuł listy: przycisk M nie wchodzi na tekst, zostaje pasek aplikacji", async () => {
  const t = await open(LIST, html(strona.list2.replace(">Czaty</a>", ">Prośby o wiadomość</a>"))); await t.run();
  assert.equal(await t.page.locator("#mek-menu").count(), 0); assert.deepEqual(t.said, ["nomenu"]); await t.done();
});
if (process.env.PICTURES) for (const [n, u, b] of [["lista", LIST, strona.list2], ["czat", CHAT, strona.chat2]]) { const t = await open(u, html(b)); await t.page.screenshot({ path: process.env.PICTURES + "/" + n + "-przed.png" }); await t.run(); await t.page.screenshot({ path: process.env.PICTURES + "/" + n + "-po.png" }); console.log(JSON.stringify(await t.status())); await t.done(); }
await browser.close();
console.log("Układ:", count, "prób przeszło");

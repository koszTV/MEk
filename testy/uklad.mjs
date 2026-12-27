import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { list, chat, page as html, people } from "./strona.mjs";
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT || "playwright");
const layout = readFileSync(new URL("../skrypty/layout.js", import.meta.url), "utf8").replace("__MEK_TOKEN__", "T");
const report = readFileSync(new URL("../skrypty/raport.js", import.meta.url), "utf8");
const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined });
const LIST = "https://www.facebook.com/messages/", CHAT = "https://www.facebook.com/messages/e2ee/t/100000/";
let count = 0;
async function open(url, body, width = 411) {
  const context = await browser.newContext({ viewport: { width, height: 800 }, hasTouch: true });
  const page = await context.newPage(), said = [];
  page.on("console", m => { if (m.text().startsWith("mek:T:")) said.push(m.text().slice(6)); });
  page.on("pageerror", e => { throw e; });
  await page.route("**/*", r => r.fulfill({ contentType: "text/html; charset=utf-8", body }));
  await page.goto(url);
  return { page, said, run: async () => { await page.evaluate(layout); await page.waitForTimeout(400); }, status: () => page.evaluate(() => __mekLayout.status()), done: () => context.close() };
}
const test = async (name, body) => { await body(); count++; console.log("OK", name); };
const box = (page, q) => page.locator(q).first().boundingBox();

await test("lista zajmuje cały ekran, pasek znika, przycisk MEK-a działa", async () => {
  const t = await open(LIST, html(list)); await t.run();
  const card = await box(t.page, ".card");
  assert.equal(card.x, 0); assert.equal(card.width, 411);
  assert.equal(await t.page.locator(".bar >> visible=true").count(), 0);
  assert.deepEqual(t.said, ["ready"]);
  await t.page.locator("#mek-menu").tap(); assert.equal(t.said.at(-1), "menu");
  const m = await box(t.page, "#mek-menu"), plus = await box(t.page, "[aria-label='Nowa wiadomość']");
  assert.ok(m.x >= plus.x + plus.width && m.x + m.width <= 411);
  assert.equal(new URL(t.page.url()).pathname, "/messages/"); await t.done();
});
await test("czat: pole pisania zostaje na ekranie i działa, nagłówek zostaje", async () => {
  const t = await open(CHAT, html(chat)); await t.run();
  assert.equal((await box(t.page, ".card")).width, 411);
  assert.ok(await t.page.locator("[aria-label='Wstecz']").isVisible());
  assert.ok(await t.page.locator("[aria-label^='Rozpocznij']").isVisible());
  await t.page.locator("[role=textbox]").tap(); await t.page.keyboard.type("Zażółć gęślą");
  assert.equal(await t.page.locator("[role=textbox]").innerText(), "Zażółć gęślą");
  await t.page.setViewportSize({ width: 411, height: 450 }); await t.page.waitForTimeout(400);
  const f = await box(t.page, "[role=textbox]"); assert.ok(f.y + f.height <= 450);
  assert.equal(await t.page.evaluate(() => document.activeElement.getAttribute("role")), "textbox"); await t.done();
});
await test("przejścia lista → czat → lista bez przeładowania", async () => {
  const t = await open(LIST, html(list)); await t.run();
  for (let i = 0; i < 3; i++) for (const [url, body, state] of [[CHAT, chat, "chat"], [LIST, list, "list"]]) {
    await t.page.evaluate(([u, b]) => { history.pushState(0, "", u); app.innerHTML = b; }, [url, body]); await t.page.waitForTimeout(400);
    const s = await t.status(); assert.equal(s.state, state); assert.equal(s.undone, 0);
    assert.equal((await box(t.page, ".card")).width, 411);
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
  assert.equal((await t.status()).undone, 1); assert.equal((await box(t.page, ".card")).x, 16);
  await t.page.evaluate(() => { for (let i = 0; i < 5; i++) app.append(document.createElement("i")); }); await t.page.waitForTimeout(500);
  assert.equal((await t.status()).undone, 1); assert.deepEqual(t.said, ["undone-chat"]); await t.done();
});
await test("nieznana budowa strony: bez błędu i bez zmian", async () => {
  const t = await open(LIST, html("<p>coś innego</p>")); await t.run();
  assert.equal(await t.page.evaluate(() => document.documentElement.hasAttribute("data-mek")), false); assert.deepEqual(t.said, []); await t.done();
});
await test("bez paska Facebooka nagłówek czatu i listy jest nietykalny", async () => {
  const t = await open(CHAT, html(chat).replace(/<div role="banner"[\s\S]*?<div id="app">/, '<div id="app">').replace("56px}", "0px}")); await t.run();
  assert.ok(await t.page.locator("[aria-label='Wstecz']").isVisible()); assert.ok(await t.page.locator("[aria-label^='Rozpocznij']").isVisible()); await t.done();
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
await browser.close();
console.log("Układ:", count, "prób przeszło");

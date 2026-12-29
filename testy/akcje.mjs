import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import * as strona from "./strona.mjs";
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT || "playwright");
const source = f => readFileSync(new URL("../skrypty/" + f, import.meta.url), "utf8").replaceAll("__MEK_TOKEN__", "T").replace("__MEK_SINCE__", "0");
const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined });
let count = 0;
const A = { id: 100000, name: "Zofia Testowa", text: "Cześć", age: "5 min", unread: true }, B = { id: 100001, name: "Klub Wędkarski", text: "Bartek: jadę", age: "2 godz.", plain: true }, C = { id: 100002, name: "Zofia Testowa", text: "ok", age: "1 dzień" };
const editor = process.env.EDYTOR ? readFileSync(process.env.EDYTOR, "utf8") : null;
if (!editor) throw new Error("Podaj EDYTOR: prawdziwe pole pisania, zobacz build.yml");
const at = c => `/messages/${c.plain ? "" : "e2ee/"}t/${c.id}/`;
async function open(list = [A, B, C], simple = false) {
  const context = await browser.newContext({ viewport: { width: 384, height: 707 } }), page = await context.newPage(), said = [];
  page.on("console", m => { const x = /^mek:T:(\w+) (.*)$/.exec(m.text()); if (x) said.push({ word: x[1], ...JSON.parse(x[2]) }); });
  page.on("pageerror", e => { throw e; });
  await page.route("**/*", r => r.fulfill({ contentType: "text/html; charset=utf-8", body: strona.page2(strona.list2) + (simple ? "" : `<script>${editor.replaceAll("</script", "<\\/script")}</script>`) + `<script>const row = ${strona.row};${strona.life}</script>` }));
  await page.goto("https://www.facebook.com/messages/"); await page.evaluate(l => setRows(l), list);
  for (const f of ["ukryty.js", "powiadomienia.js", "akcje.js"]) await page.evaluate(source(f));
  await page.evaluate(() => __mekHidden(true)); await page.waitForTimeout(400);
  const run = async (call, ...args) => { const job = "j" + Math.random(); await page.evaluate(([c, j, a]) => { __mekAct[c](j, ...a); }, [call, job, args]); for (let i = 0; i < 130; i++) { const d = said.find(s => s.word === "done" && s.job === job); if (d) return d; await page.waitForTimeout(100); } return null; };
  return { page, said, run, sent: () => page.evaluate(() => sent), reply: (c, text) => run("reply", String(c.id), at(c), c.name, text), done: () => context.close() };
}
const test = async (name, body) => { await body(); count++; console.log("OK", name); };

await test("odpowiedź trafia do właściwego czatu, bez kciuka, i wraca do listy", async () => {
  const t = await open(); const d = await t.reply(B, "Będę  o 18, zażółć"); assert.deepEqual([d.ok, d.why], [true, ""]);
  assert.deepEqual(await t.sent(), [["100001", "Będę o 18, zażółć"]]); await t.page.waitForTimeout(900);
  assert.equal(new URL(t.page.url()).pathname, "/messages/"); await t.done();
});
await test("dwie osoby o tej samej nazwie i wolna strona: odpowiedź nie idzie do poprzedniej rozmowy", async () => {
  const t = await open(); await t.page.evaluate(p => { history.pushState(0, "", p); mount(p); window.slow = 3000; }, at(A));
  const d = await t.reply(C, "do drugiej Zofii"); assert.equal(d.ok, true); assert.deepEqual(await t.sent(), [["100002", "do drugiej Zofii"]]); await t.done();
});
await test("gdy czat się nie otworzy, nic nie zostaje wysłane", async () => {
  const t = await open(); await t.page.evaluate(p => { history.pushState(0, "", p); mount(p); window.slow = 60000; }, at(A));
  const d = await t.reply(C, "hej"); assert.deepEqual([d.ok, d.why], [false, "czat"]); assert.deepEqual(await t.sent(), []);
  assert.equal(await t.page.evaluate(() => document.querySelector("[role=textbox]").innerText.trim()), "");
  const e = await t.reply({ id: 999, name: "Nikt" }, "hej"); assert.equal(e.why, "czat"); await t.done();
});
await test("zaczęty szkic zostaje nietknięty", async () => {
  const t = await open(); await t.page.evaluate(p => { history.pushState(0, "", p); mount(p); }, at(A));
  await t.page.locator("[role=textbox]").pressSequentially("mój szkic");
  const d = await t.reply(A, "hej"); assert.equal(d.why, "szkic"); assert.deepEqual(await t.sent(), []); assert.equal(await t.page.evaluate(() => document.querySelector("[role=textbox]").innerText.trim()), "mój szkic"); await t.done();
});
await test("okno PIN-u: niczego nie wysyła", async () => {
  const t = await open(); await t.page.evaluate(() => { const i = document.createElement("input"); i.type = "password"; document.body.append(i); }); assert.equal((await t.reply(A, "hej")).why, "zablokowane"); assert.deepEqual(await t.sent(), []); await t.done();
});
await test("Przeczytane oznacza tylko ten czat i niczego nie usuwa", async () => {
  const t = await open([A, { ...B, unread: true }, C]); const d = await t.run("read", "100001"); assert.equal(d.ok, true);
  assert.deepEqual(await t.page.evaluate(() => data.map(c => !!c.unread)), [true, false, false]); assert.deepEqual(await t.sent(), []); assert.ok(t.said.some(s => s.word === "read" && s.id === "100001")); await t.done();
});
await test("zwykłe pole zamiast edytora też działa", async () => {
  const t = await open(undefined, true); const d = await t.reply(A, "Będę o 18"); assert.deepEqual([d.ok, d.why], [true, ""]); assert.deepEqual(await t.sent(), [["100000", "Będę o 18"]]); await t.done();
});
await test("strona podmienia pole w trakcie: odpowiedź idzie dokładnie raz", async () => {
  for (const ms of [300, 650, 720, 800]) { const t = await open(); await t.page.evaluate(m => { window.remount = m; }, ms); const d = await t.reply(A, "jeden raz"); assert.deepEqual([ms, d.ok, d.why], [ms, true, ""]); assert.deepEqual(await t.sent(), [["100000", "jeden raz"]]); await t.done(); }
});
await test("buźka zamieniona na emoji i samo emoji", async () => {
  const t = await open(); assert.equal((await t.reply(A, "super :)")).ok, true); await t.page.waitForTimeout(900); assert.equal((await t.reply(B, "😂")).ok, true); assert.deepEqual(await t.sent(), [["100000", "super 🙂"], ["100001", "😂"]]); await t.done();
});
await test("dwie odpowiedzi pod rząd w otwartym czacie", async () => {
  const t = await open(); await t.page.evaluate(p => { history.pushState(0, "", p); mount(p); }, at(A));
  for (const x of ["raz", "dwa"]) assert.equal((await t.reply(A, x)).ok, true); assert.deepEqual((await t.sent()).map(s => s[1]), ["raz", "dwa"]); await t.done();
});
await test("Przeczytane bez menu: otwiera czat, wraca i znów jest w tle", async () => {
  const t = await open([A, { ...B, unread: true }, C]); await t.page.evaluate(() => { window.noMenu = true; }); const d = await t.run("read", "100001"); assert.deepEqual([d.ok, d.why], [true, ""]);
  assert.deepEqual(await t.page.evaluate(() => data.map(c => !!c.unread)), [true, false, false]); assert.deepEqual(await t.sent(), []); await t.page.waitForTimeout(900);
  assert.deepEqual(await t.page.evaluate(() => [location.pathname, document.hidden]), ["/messages/", true]); await t.done();
});
await test("połączenie: dzwoni, Odrzuć i Odbierz trafiają w dobre przyciski, dzwonek milknie", async () => {
  const M = { ...B, name: "Marek Próbny" };
  for (const [what, answer] of [["decline", "nie"], ["answer", "tak"]]) {
    const t = await open([A, M]); await t.page.evaluate(() => ring("Marek Próbny")); await t.page.waitForTimeout(3500);
    const news = t.said.filter(s => s.word === "news" && s.id); assert.deepEqual(news.map(s => [s.id, s.call, s.text]), [["100001", true, "Dzwoni do Ciebie"]]); assert.ok(!t.said.some(s => s.word === "hush"));
    assert.equal(await t.page.evaluate(w => __mekAct[w](), what), true); assert.deepEqual(await t.page.evaluate(() => calls), [answer]);
    await t.page.waitForTimeout(10500); assert.deepEqual(t.said.filter(s => s.word === "hush").map(s => s.id), ["100001"]);
    assert.equal(await t.page.evaluate(w => __mekAct[w](), what), false);
    const text = await t.page.evaluate(source("raport.js")); assert.match(text, /ekran podczas połączenia[\s\S]*Zaakceptuj/); assert.ok(!/Marek|Próbny/.test(text)); await t.done();
  }
});
await test("dwa połączenia w ciągu minuty to dwa dzwonki", async () => {
  const t = await open([A, { ...B, name: "Marek Próbny" }]);
  for (let i = 1; i <= 2; i++) { await t.page.evaluate(() => ring("Marek Próbny")); await t.page.waitForTimeout(4000); await t.page.evaluate(() => hang()); await t.page.waitForTimeout(8000);
    assert.equal(t.said.filter(s => s.word === "news" && s.call).length, i); assert.equal(t.said.filter(s => s.word === "hush").length, i); }
  await t.done();
});
await browser.close();
console.log("Akcje:", count, "prób przeszło");

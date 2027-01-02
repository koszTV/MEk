import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import * as strona from "./strona.mjs";
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT || "playwright");
const source = f => readFileSync(new URL("../skrypty/" + f, import.meta.url), "utf8").replaceAll("__MEK_TOKEN__", "T");
const browser = await chromium.launch({ executablePath: process.env.CHROME || undefined });
let count = 0;
const A = { id: 100000, name: "Zofia Testowa", text: "Cześć", age: "5 min" }, B = { id: 100001, name: "Klub Wędkarski", text: "Bartek: jadę", age: "2 godz.", plain: true, hint: "Odpowiedzieć?" }, C = { id: 100002, name: "Zofia Testowa", text: "Ty: ok", age: "1 dzień" };
async function open(chats, { since = 0, chat = false } = {}) {
  const context = await browser.newContext({ viewport: { width: 384, height: 707 } }), page = await context.newPage(), said = [];
  page.on("console", m => { const x = /^mek:T:(\w+) (.*)$/.exec(m.text()); if (x) said.push({ word: x[1], ...JSON.parse(x[2]) }); });
  page.on("pageerror", e => { throw e; });
  const put = body => strona.page2(body.replace(/(<div class="rows">)[\s\S]*?<\/a><\/div>/, `$1${strona.rows(chats)}</div>`));
  await page.route("**/*", r => r.fulfill({ contentType: "text/html; charset=utf-8", body: put(chat ? strona.chat2 : strona.list2) }));
  await page.goto(chat ? "https://www.facebook.com/messages/e2ee/t/100009/" : "https://www.facebook.com/messages/");
  await page.evaluate(source("ukryty.js")); await page.evaluate(source("powiadomienia.js").replace("__MEK_SINCE__", String(since))); await page.waitForTimeout(500);
  return { page, said, set: async list => { await page.evaluate(h => { document.querySelector(".rows").innerHTML = h; }, strona.rows(list)); await page.waitForTimeout(1100); }, done: () => context.close() };
}
const test = async (name, body) => { await body(); count++; console.log("OK", name); };
const now = (c, text, age = "1 min") => ({ ...c, text, age, unread: true });

await test("stare nieprzeczytane przy otwarciu nie dzwonią, nowa wiadomość dzwoni raz", async () => {
  const t = await open([{ ...A, unread: true }, B, C]); assert.equal(t.said.length, 0);
  await t.set([now(B, "Bartek: już jestem", "teraz"), { ...A, unread: true }, C]);
  assert.equal(t.said.length, 1);
  assert.deepEqual([t.said[0].word, t.said[0].id, t.said[0].path, t.said[0].name, t.said[0].text, t.said[0].again], ["news", "100001", "/messages/t/100001/", "Klub Wędkarski", "Bartek: już jestem", false]);
  assert.match(t.said[0].face, /fbcdn\.net/);
  await t.set([now(B, "Bartek: już jestem", "1 min"), { ...A, unread: true }, C]); await t.set([now(B, "Bartek: już jestem", "2 min"), C, { ...A, unread: true }]);
  assert.equal(t.said.length, 1); await t.done();
});
await test("kolejne wiadomości, także ta sama treść drugi raz", async () => {
  const t = await open([A, B, C]);
  await t.set([now(A, "ok", "teraz"), B, C]); await t.set([now(A, "ok", "3 min"), B, C]); await t.set([now(A, "ok", "teraz"), B, C]); await t.set([now(A, "nara", "teraz"), B, C]);
  assert.deepEqual(t.said.map(s => [s.text, s.again]), [["ok", false], ["ok", true], ["nara", false]]); await t.done();
});
await test("dwie osoby o tej samej nazwie to dwa różne czaty", async () => {
  const t = await open([A, B, C]); await t.set([now(C, "hej", "teraz"), A, B]);
  assert.equal(t.said[0].id, "100002"); assert.equal(t.said.length, 1); await t.done();
});
await test("własna wiadomość, „pisze…” i wyciszony czat nie dzwonią", async () => {
  const t = await open([A, B, C]);
  await t.set([now(A, "Ty: idę", "teraz"), B, C]); await t.set([now(B, "Bartek pisze…", "teraz"), A, C]);
  await t.page.evaluate(h => { document.querySelector(".rows").innerHTML = h; document.querySelector(".rows a").insertAdjacentHTML("beforeend", '<svg aria-label="Wyciszono"></svg>'); }, strona.rows([now(C, "hej", "teraz")])); await t.page.waitForTimeout(1100);
  assert.deepEqual(t.said.filter(s => s.word === "news"), []); await t.done();
});
await test("przeczytane gdzie indziej usuwa powiadomienie", async () => {
  const t = await open([A, B, C]); await t.set([now(A, "hej", "teraz"), B, C]); await t.set([{ ...A, text: "hej", age: "1 min" }, B, C]);
  assert.deepEqual(t.said.map(s => s.word), ["news", "read"]); assert.equal(t.said[1].id, "100000"); await t.done();
});
await test("doczytanie starszych rozmów przy przewijaniu nie dzwoni", async () => {
  const t = await open([A, B]); await t.set([A, B, C, { id: 100050, name: "Stary Znajomy", text: "halo", age: "3 dni", unread: true }]);
  assert.deepEqual(t.said, []); await t.done();
});
await test("szyfrowana treść: czeka na odszyfrowanie i dzwoni raz", async () => {
  const t = await open([A, B, C]); await t.set([now(A, "Wiadomości i rozmowy są chronione pełnym szyfrowaniem", "teraz"), B, C]); assert.equal(t.said.length, 0);
  await t.set([now(A, "Będę o 8", "teraz"), B, C]); await t.page.waitForTimeout(1000); assert.deepEqual(t.said.map(s => s.text), ["Będę o 8"]); await t.done();
});
await test("po przerwie w nasłuchu dzwoni tylko to, co przyszło w jej trakcie", async () => {
  const t = await open([now(A, "nowa", "10 min"), { ...B, unread: true }, C], { since: Date.now() - 30 * 60000 });
  assert.deepEqual(t.said.map(s => s.text), ["nowa"]); await t.done();
});
await test("działa też, gdy otwarty jest inny czat", async () => {
  const t = await open([A, B, C], { chat: true }); await t.set([now(A, "hej", "teraz"), B, C]);
  assert.deepEqual(t.said.map(s => s.text), ["hej"]); await t.done();
});
await test("otwieranie czatu tylko po identyfikatorze", async () => {
  const t = await open([A, B, C]);
  await t.page.evaluate(() => document.addEventListener("click", e => { e.preventDefault(); window.clicked = e.target.closest("a")?.getAttribute("href"); }));
  assert.equal(await t.page.evaluate(() => __mekNews.open("/messages/e2ee/t/100002/")), true); assert.equal(await t.page.evaluate(() => clicked), "/messages/e2ee/t/100002/");
  assert.equal(await t.page.evaluate(() => __mekNews.open("/messages/e2ee/t/10000/")), false); assert.equal(await t.page.evaluate(() => __mekNews.open("https://x.pl")), false); await t.done();
});
await test("okno PIN-u: skrypt nic nie czyta", async () => {
  const t = await open([A, B, C]); await t.page.evaluate(() => { const i = document.createElement("input"); i.type = "password"; document.body.append(i); });
  await t.set([now(A, "tajne", "teraz")]); assert.deepEqual(t.said, []); await t.done();
});
await test("strona w tle wie, że nikt nie patrzy", async () => {
  const t = await open([A]);
  const see = () => t.page.evaluate(() => [document.visibilityState, document.hidden, document.hasFocus()]);
  await t.page.evaluate(() => { window.n = 0; document.addEventListener("visibilitychange", () => n++); __mekHidden(true); __mekHidden(true); });
  assert.deepEqual(await see(), ["hidden", true, false]); await t.page.evaluate(() => __mekHidden(false)); assert.deepEqual((await see()).slice(0, 2), ["visible", false]);
  assert.equal(await t.page.evaluate(() => n), 2); await t.done();
});
const hide = t => t.page.evaluate(() => __mekHidden(true));
/** Facebook mruga tytułem na zmianę ze zwykłym. */
const flash = async (t, text, times = 3) => { for (let i = 0; i < times; i++) for (const x of [text, "Messenger"]) { await t.page.evaluate(v => { document.title = v; }, x); await t.page.waitForTimeout(500); } };
const news = t => t.said.filter(s => s.word === "news" && s.id);
const M = { ...C, name: "Marek Próbny" };
await test("połączenie z tytułu dzwoni raz, z nazwą i właściwym czatem", async () => {
  const t = await open([A, B, M]); await hide(t);
  await flash(t, "Marek Próbny dzwoni do Ciebie", 6);
  assert.deepEqual(news(t).map(s => [s.id, s.name, s.text]), [["100002", "Marek Próbny", "Dzwoni do Ciebie"]]);
  await t.set([{ ...M, text: "Nieodebrane połączenie od: Marek", age: "teraz" }, A, B]);
  assert.equal(news(t).length, 1); await t.done();
});
await test("wyciszony czat: wiadomość milczy, a połączenie dzwoni", async () => {
  const t = await open([A, B, M]); await hide(t);
  const quiet = list => t.page.evaluate(h => { document.querySelector(".rows").innerHTML = h; document.querySelectorAll(".rows a").forEach(a => { if (a.textContent.includes("Marek")) a.insertAdjacentHTML("beforeend", '<svg aria-label="Wyciszono"></svg>'); }); }, strona.rows(list));
  await quiet([now(M, "hej", "teraz"), A, B]); await t.page.waitForTimeout(1100); assert.deepEqual(news(t), []);
  await flash(t, "Marek Próbny dzwoni do Ciebie", 4); assert.deepEqual(news(t).map(s => [s.id, s.text, s.call]), [["100002", "Dzwoni do Ciebie", true]]); await t.done();
});
await test("samo imię: działa przy jednej rozmowie, przy dwóch decyduje najświeższa", async () => {
  let t = await open([A, B, M]); await hide(t); await flash(t, "Marek dzwoni"); assert.deepEqual(news(t).map(s => s.id), ["100002"]); await t.done();
  t = await open([A, B, C]); await hide(t); await flash(t, "Zofia dzwoni"); assert.deepEqual(news(t), []);
  await t.set([{ ...C, text: "Zofia dzwoniła do Ciebie", age: "teraz" }, A, B]); assert.deepEqual(news(t).map(s => s.id), ["100002"]); await t.done();
});
await test("nieodebrane połączenie na liście, gdy tytuł nic nie powiedział", async () => {
  const t = await open([A, B, C]); await hide(t); await t.set([{ ...A, text: "Nieodebrane połączenie", age: "teraz" }, B, C]); await t.set([{ ...A, text: "Nieodebrane połączenie", age: "1 min" }, B, C]);
  assert.deepEqual(news(t).map(s => [s.id, s.text]), [["100000", "📞 Nieodebrane połączenie"]]); await t.done();
});
await test("okno połączenia: powiadamia, niczego nie klika, raport bez nazwiska", async () => {
  const t = await open([A, B, M]); await hide(t);
  await t.page.evaluate(() => { window.hits = 0; const d = document.createElement("div"); d.setAttribute("role", "dialog"); d.innerHTML = '<h2>Marek Próbny</h2><span>dzwoni do Ciebie</span><div role="button" aria-label="Odbierz połączenie"></div><div role="button" aria-label="Odrzuć połączenie"></div>'; d.onclick = () => hits++; document.body.append(d); });
  await t.page.waitForTimeout(1500); assert.deepEqual(news(t).map(s => [s.id, s.text]), [["100002", "Dzwoni do Ciebie"]]); assert.equal(await t.page.evaluate(() => hits), 0);
  const text = await t.page.evaluate(source("raport.js")); assert.match(text, /okno połączenia[\s\S]*Odbierz połączenie/); assert.ok(!/Marek|Próbny/.test(text)); await t.done();
});
await test("wiadomość z tytułu: lista ma pierwszeństwo, tytuł ratuje, gdy lista milczy", async () => {
  let t = await open([A, B, C]); await hide(t); const go = flash(t, "Klub Wędkarski: nowa wiadomość", 9); await t.page.waitForTimeout(700);
  await t.page.evaluate(h => { document.querySelector(".rows").innerHTML = h; }, strona.rows([now(B, "Bartek: hej", "teraz"), A, C])); await go;
  assert.deepEqual(news(t).map(s => s.text), ["Bartek: hej"]); await t.done();
  t = await open([A, B, C]); await hide(t); await flash(t, "Klub Wędkarski: nowa wiadomość", 9);
  assert.deepEqual(news(t).map(s => [s.id, s.text]), [["100001", "Klub Wędkarski: nowa wiadomość"]]); await t.done();
});
await test("tytuł otwartego czatu i mruganie przy otwartym oknie nie dzwonią", async () => {
  const t = await open([A, B, M]); await t.page.evaluate(() => { document.title = "Klub Wędkarski | Messenger"; }); await t.page.waitForTimeout(300);
  await flash(t, "Marek dzwoni"); await hide(t); await t.page.evaluate(() => { document.title = "Klub Wędkarski | Messenger"; }); await t.page.waitForTimeout(8000);
  assert.deepEqual(news(t), []); await t.done();
});
await test("nieprzeczytana wiadomość i mrugający tytuł: aplikacja nie bierze mrugnięć za nowość", async () => {
  const t = await open([A, B, C]); await hide(t); await t.set([now(B, "Bartek: hej", "teraz"), A, C]);
  // Tak liczy aplikacja: licznik większy niż przed chwilą i brak słowa „news” od 10 s przed do 7 s po to „coś przyszło”.
  const stamps = []; t.page.on("console", m => { if (/^mek:T:news /.test(m.text())) stamps.push(Date.now()); }); await t.page.waitForTimeout(500);
  const rises = []; let last = 0; const title = async x => { await t.page.evaluate(v => { document.title = v; }, x); const n = +(/^\((\d+)/.exec(x)?.[1] || 0); if (n > last) rises.push(Date.now()); last = n; await t.page.waitForTimeout(700); };
  for (let i = 0; i < 24; i++) { await title("(1) Messenger"); await title("Klub Wędkarski wysłał wiadomość"); }
  await t.page.waitForTimeout(7000); const alarms = rises.slice(1).filter(r => !stamps.some(s => s >= r - 10000 && s <= r + 7000));
  assert.equal(rises.length, 24); assert.deepEqual(alarms, []); assert.equal(news(t).length, 1); assert.ok(stamps.length < 14); await t.done();
});
await test("„Wysyłanie…” po mojej odpowiedzi to nie jest nowa wiadomość", async () => {
  const t = await open([A, B, C]); await hide(t); await t.set([now(A, "hej", "teraz"), B, C]); await t.set([now(A, "Wysyłanie…", "teraz"), B, C]); await t.set([{ ...A, text: "Ty: siema", age: "teraz" }, B, C]);
  assert.deepEqual(news(t).map(s => s.text), ["hej"]); assert.equal(t.said.filter(s => s.word === "read").length, 1);
  await t.set([now(A, "ok", "teraz"), B, C]); assert.deepEqual(news(t).map(s => s.text), ["hej", "ok"]); await t.done();
});
await test("raport z wierszem rozmowy dalej bez nazwisk i treści", async () => {
  const t = await open([now(A, "Tajemnica Bartka", "1 min"), B, C]); const text = await t.page.evaluate(source("raport.js"));
  for (const s of ["Zofia", "Testowa", "Klub", "Tajemnica", "Bartk", "jadę", "10000"]) assert.ok(!text.includes(s), s);
  assert.match(text, /wiersz /); assert.match(text, /"… min" w400|"min" w400/); if (process.env.SHOW) console.log(text); await t.done();
});
await browser.close();
console.log("Powiadomienia:", count, "prób przeszło");

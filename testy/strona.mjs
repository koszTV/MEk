// Udawana strona Messengera do testów. Zbudowana według nagrania z telefonu, nie jest kopią Facebooka.
export const people = ["Zofia Testowa", "Bartosz Próbny", "Klub Wędkarski", "Ola Zmyślona", "Jan Wymyślony", "Ekipa Remont", "Kasia Fikcyjna", "Tomek Udawany", "Pani Nikt", "Sąsiad Szósty", "Kuzyn Siódmy", "Ósma Osoba"];
const bar = `<div role="banner" class="bar"><a href="/" aria-label="Facebook">f</a><div role="button" aria-label="Szukaj">s</div></div>
  <div class="bar right" role="navigation"><div role="button" aria-label="Menu">m</div><div role="button" aria-label="Powiadomienia">16</div><div role="button" aria-label="Twój profil">p</div></div>`;
const css = `:root{--header-height:56px}*{box-sizing:border-box}body{margin:0;background:#1c1c1d;color:#eee;font:15px sans-serif}
  .bar{position:fixed;top:0;left:0;height:56px;display:flex;gap:8px;align-items:center;padding:0 12px;background:#252728;z-index:3}.bar>*{width:40px;height:40px;border-radius:50%;background:#444}
  .right{left:auto;right:0}.back{position:fixed;top:0;left:0;right:0;height:56px;background:#252728}
  .page{padding:calc(var(--header-height) + 16px) 16px 16px;height:100vh}
  .card{height:100%;background:#242526;border-radius:8px;box-shadow:0 1px 3px #000;display:flex;flex-direction:column;overflow:hidden}
  .head{position:relative;display:flex;flex-direction:row;align-items:center;padding:12px 16px}.head h1{margin:0;flex:1;font-size:24px}.head [role=button]{width:36px;height:36px;border-radius:50%;background:#3a3b3c;margin-left:8px;flex:none}
  .list{flex:1;overflow-y:auto;padding:0 8px}.list a{display:block;height:72px;padding:12px;color:inherit}
  .msgs{flex:1;overflow-y:auto}.write{display:flex;padding:8px}.write [role=textbox]{flex:1;min-height:36px;border-radius:18px;background:#3a3b3c;padding:8px}`;
export const list = `<div class="page"><div class="card" role="navigation" aria-label="Lista wątków"><div class="head"><h1>Czaty</h1><div role="button" aria-label="Ustawienia">…</div><div role="button" aria-label="Nowa wiadomość">+</div></div>
  <div class="list">${people.map((p, i) => `<a href="/messages/e2ee/t/10000${i}/" aria-label="${p}" role="link">${p}: tajna treść ${i}</a>`).join("")}</div></div></div>`;
export const chat = `<div class="page"><div class="card" role="main"><div class="head"><div role="button" aria-label="Wstecz">w</div><h2>${people[0]}</h2><div role="button" aria-label="Rozpocznij połączenie wideo z ${people[0]}">v</div></div>
  <div class="msgs">${people.map(p => `<div role="row"><div role="gridcell" aria-label="${p} tajna treść">tajna treść</div></div>`).join("")}</div>
  <div class="write"><div role="button" aria-label="Załącz plik">z</div><div role="textbox" contenteditable="true" aria-label="Wiadomość do ${people[0]}"></div><div role="button" aria-label="Wyślij">w</div></div></div></div>`;
export const page = (body, extra = "") => `<!doctype html><meta name=viewport content="width=device-width"><title>Messenger</title><style>${css}${extra}</style><body><div class="back"></div>${bar}<div id="app">${body}</div>`;

// Druga atrapa: zagnieżdżenia, wymiary i sztywne „100vh - 56px” przepisane z raportu układu z telefonu (27.12.2026).
const H = "calc(100vh - 56px)";
const css2 = `*{box-sizing:border-box}body{margin:0;background:#1c1c1d;color:#e4e6eb;font:15px/1.2 sans-serif;min-height:${H}}a{color:inherit;text-decoration:none}
  .z{position:relative;z-index:0}.col{display:flex;flex-direction:column}.ic{width:36px;height:36px;border-radius:999px;background:#3a3b3c;flex:none;display:flex;position:relative}
  .fix{position:fixed;top:0;z-index:3;height:56px;display:flex;align-items:center}.nav{display:flex;height:56px;background:#252728}
  .p8{height:${H};margin-bottom:calc(-1 * ${H})}.row{display:flex;height:${H};overflow:hidden;padding-right:16px;max-width:2560px}
  .card{height:calc(100vh - 88px);margin:16px 0 0 16px;border-radius:8px;background:#242526;overflow:hidden;max-width:100%}
  .lst{flex:1 1 300px;min-width:300px}.fill{position:relative;flex:1;min-height:0;overflow:hidden}.abs{position:absolute;inset:0;transform:translateX(0)}
  .head{display:flex;margin:20px 16px 12px;height:17px;align-items:center}.head .t{flex:1;margin:-7px 0}.head h1{margin:0;font-size:24px}.head .ic{margin:-10px 0 -10px 12px}
  .grid{height:100%;overflow-y:auto}.gridbox{flex:1;min-height:0;overflow:hidden}.grid a{display:block;height:72px;margin:0 8px;padding:12px}
  .main{width:100%;height:${H};padding-top:16px}.scroll{height:calc(100vh - 72px);overflow-y:auto}.scroll .card{margin:0 0 0 16px;flex:1;min-width:300px}
  .chead{height:64px;flex:none;display:flex;align-items:center;padding:0 16px;gap:8px}.log{flex:1;min-height:0;overflow-y:auto}.write{height:60px;flex:none;display:flex;padding:12px 4px}
  .write [role=textbox]{flex:1;min-width:0;background:#3a3b3c;border-radius:20px;padding:8px 12px;overflow:auto}.sr{position:absolute;width:1px;height:1px;overflow:hidden}`;
const bar2 = `<div role="banner"><div class="fix" style="left:0;margin-left:16px;width:40px"><a href="/" aria-label="Facebook" role="link"><svg width="40" height="40"></svg></a></div>
  <div class="fix" style="left:64px;width:80px"><input type="search" role="combobox" aria-label="Szukaj na Facebooku" style="width:32px;height:40px"></div>
  <div role="navigation" aria-label="Facebook" class="nav"></div><div class="fix" style="right:16px;width:136px"><div role="navigation" aria-label="Menu i ustawienia konta" class="z" style="display:flex;gap:8px"><div role="button" class="ic" aria-label="Menu"></div><div role="button" class="ic" aria-label="Powiadomienia"></div><div role="button" class="ic" aria-label="Twój profil"></div></div></div></div>`;
const nav2 = attr => `<div role="navigation" aria-label="Lista wątków" class="z col card lst" ${attr}><div class="fill"><div><div class="abs col">
  <div class="z head"><div class="z t"><span><h1><a role="link" href="/messages/t/">Czaty</a></h1></span></div><div role="button" class="ic" aria-label="Ustawienia czatów"></div><a role="link" class="ic" href="/messages/new/" aria-label="Nowa wiadomość"></a></div>
  <div style="padding:0 16px"><input type="search" aria-label="Szukaj w Messengerze" style="width:100%;height:36px"></div>
  <div role="grid" aria-label="Czaty" class="z gridbox"><div class="grid"><div class="rows">${people.map((p, i) => `<a role="link" href="/messages/e2ee/t/10000${i}/">${p}: tajna treść ${i}</a>`).join("")}</div></div></div></div></div></div></div>`;
export const list2 = nav2("");
export const chat2 = nav2('style="position:absolute;height:0;width:300px"') + `<div role="main" aria-label="Rozmowa z ${people[0]}" class="z col main"><div class="z col scroll"><div class="z col card"><div class="chead">
  <div role="button" class="ic" aria-label="Wstecz"></div><a role="link" href="/1000/" style="flex:1">${people[0]}</a><div role="button" class="ic" aria-label="Rozpocznij połączenie głosowe"></div><div role="button" class="ic" aria-label="Rozpocznij połączenie wideo z ${people[0]}"></div></div>
  <div role="log" class="col log" aria-label="Wiadomości w konwersacji z ${people[0]}">${people.map(p => `<div role="article" style="min-height:60px" aria-label="${p} tajna treść">tajna treść</div>`).join("")}</div>
  <div role="region" class="write"><div role="button" class="ic" aria-label="Załącz plik"></div><div role="textbox" contenteditable="true" aria-label="Napisz do ${people[0]}"></div><div role="button" class="ic" aria-label="Wyślij"></div></div></div></div></div>`;
// Ekran nowej wiadomości i panel informacji, przepisane z raportów układu z telefonu (2.01.2027, wersja 0.5.0).
const hidden = 'style="position:absolute;height:0;width:300px"';
export const new2 = nav2(hidden) + `<div role="main" aria-label="Nowa wiadomość" class="z col main"><div class="z col scroll" style="overflow:visible"><div class="z col card to" style="overflow:visible"><div class="chead" style="border-bottom:1px solid #555">
  <div role="button" class="ic" aria-label="Wstecz"></div><span>Do:</span><div style="position:relative;flex:1"><input type="search" role="combobox" aria-expanded="true" aria-label="Wyślij wiadomość do" style="width:80px;height:31px">
  <div role="listbox" class="hints" style="position:absolute;top:40px;left:-60px;width:320px;height:420px;overflow-y:auto;background:#242526">${people.map(p => `<div role="option" style="height:52px">${p}</div>`).join("")}</div></div></div></div></div></div>`;
/** Otwarte informacje: Facebook nie usuwa czatu, tylko zwija go do 300x124 pod panelem. Pole pisania dalej ma rozmiar. */
export const info2 = nav2(hidden) + `<div role="main" aria-label="Rozmowa" class="z col main"><div class="z col" style="height:calc(100vh - 72px)"><div class="z" style="display:flex;height:calc(100vh - 72px);overflow-y:auto">
  <div class="col old" style="position:absolute;margin-left:16px;width:300px;height:124px;border-radius:8px;overflow:hidden"><div class="chead"></div><div role="region" class="write"><div style="width:144px;flex:none"></div><div role="textbox" contenteditable="true" aria-label="Napisz do ${people[0]}"></div></div></div>
  <div class="z col info" style="flex:1;min-width:300px;height:calc(100vh - 88px);margin-left:16px;border-radius:8px;background:#242526;overflow-y:auto"><div role="button" class="ic" aria-label="Wstecz" style="margin:10px 12px"></div><h2>${people[0]}</h2>
  <div role="list">${["Informacje o czacie", "Multimedia i pliki", "Prywatność i pomoc"].map(t => `<div role="listitem" style="height:120px"><div role="button" style="height:100%">${t}</div></div>`).join("")}</div></div></div></div></div>`;
export const page2 = (body, extra = "") => `<!doctype html><meta name=viewport content="width=device-width"><title>Messenger</title><style>:root{--header-height:56px}${css2}${extra}</style><body><div><div><div><div class="z"><div class="z"><div class="z col">
  ${bar2}<div class="col" style="position:relative;height:${H}"><h1 class="sr">Facebook</h1><div class="z col p8"><div class="z"><div class="z row" id="app">${body}</div></div></div></div></div></div></div></div></div></div><div role="alert" class="sr"></div>`;

/** Wiersz rozmowy przepisany z raportu układu nr 3 z telefonu (28.12.2026). */
export const row = c => `<a role="link" aria-current="false" href="/messages/${c.plain ? "" : "e2ee/"}t/${c.id}/" style="display:flex;gap:12px;position:relative;height:72px;padding:8px"><img alt="" width="56" height="56" style="flex:none" src="${c.face || "https://scontent-waw2-1.xx.fbcdn.net/v/a.jpg"}">
  <div style="flex:1;min-width:0;padding-top:7px"><div class="sr">Aktywny teraz</div><div class="sr">Czat z ${c.name}</div><div><span style="font-size:15px;line-height:20px;font-weight:${c.unread ? 600 : 500}">${c.name}</span></div>
  ${c.unread ? '<div class="sr">Nieprzeczytana wiadomość:</div>' : ""}<div style="font-size:13px;line-height:16px;margin-top:3px"><span style="font-weight:${c.unread ? 600 : 400}">${c.text}</span><span> · </span><abbr aria-label="${c.age} temu"><span>${c.age}</span></abbr>${c.hint ? `<span> · </span><span>${c.hint}</span>` : ""}</div></div>
  ${c.unread ? '<span style="position:absolute;right:20px;top:30px;width:12px;height:12px;border-radius:999px;background:rgb(90,167,255)"></span>' : ""}</a>`;
export const rows = list => list.map(row).join("");

/** Zachowanie strony: otwieranie czatu, wysyłanie, menu wiersza i połączenie. Działa w przeglądarce, więc bez zewnętrznych nazw. */
export const life = `
window.sent = []; window.calls = [];
window.setRows = l => { window.data = l; document.querySelector(".rows").innerHTML = l.map(c => '<div style="position:relative">' + row(c) + '<div role="button" aria-label="Więcej opcji dla ' + c.name + '" class="ic" style="position:absolute;right:4px;top:18px;opacity:0"></div></div>').join(""); };
const chatView = c => '<div role="main" class="z col main" style="position:absolute;inset:0;width:12px;overflow:hidden"><div role="region" class="write"><div role="textbox" contenteditable="true" aria-label="Napisz do ' + c.name + '" data-id="' + c.id + '"></div><div role="button" class="ic" aria-label="Wyślij kciuk w górę" onclick="sent.push([&quot;KCIUK&quot;])"></div><div role="button" class="ic" aria-label="Naciśnij Enter, aby wysłać" onclick="const f = this.parentElement.querySelector(&quot;[role=textbox]&quot;); if (f.go) return f.go(); sent.push([f.dataset.id, f.innerText]); f.textContent = &quot;&quot;"></div></div></div>';
window.mount = path => { const id = (/t\\/(\\d+)/.exec(path) || [])[1], c = data.find(x => String(x.id) === id); document.querySelector("[role=main]")?.remove(); if (!c) return;
  document.getElementById("app").insertAdjacentHTML("beforeend", chatView(c)); wire();
  if (window.remount) setTimeout(() => { const f = document.querySelector("[role=textbox]"); if (!f) return; const n = document.createElement("div"); for (const a of f.attributes) if (!a.name.startsWith("data-lexical")) n.setAttribute(a.name, a.value); f.replaceWith(n); wire(); }, window.remount); };
const wire = () => { const f = document.querySelector("[role=textbox]"); if (window.makeEditor && f) makeEditor(f, t => sent.push([f.dataset.id, t])); };
// Facebook oznacza otwarty czat jako przeczytany dopiero wtedy, gdy ktoś na niego patrzy.
const look = () => { const c = !document.hidden && data?.find(x => location.pathname.includes("/t/" + x.id)); if (c && c.unread && document.querySelector("[role=main]")) { c.unread = false; setRows(data); } };
addEventListener("load", () => { document.addEventListener("visibilitychange", () => setTimeout(look, 200)); });
document.addEventListener("click", e => {
  const a = e.target.closest("a"), more = e.target.closest('[aria-label^="Więcej opcji"]'), item = e.target.closest("[role=menuitem]");
  if (a) { e.preventDefault(); window.opened = a.getAttribute("href"); history.pushState(0, "", opened); setTimeout(() => mount(location.pathname), window.slow || 500); }
  if (more && !window.noMenu) { const i = [...document.querySelectorAll('[aria-label^="Więcej opcji"]')].indexOf(more); document.body.insertAdjacentHTML("beforeend", '<div role="menu"><div role="menuitem" data-i="' + i + '">Oznacz jako przeczytane</div><div role="menuitem">Usuń czat</div></div>'); }
  if (item) { if (item.dataset.i) { data[+item.dataset.i].unread = false; setRows(data); } else sent.push(["USUNIĘTO"]); document.querySelector("[role=menu]").remove(); }
});
addEventListener("popstate", () => mount(location.pathname));
window.ring = name => { window.ringer = setInterval(() => { document.title = document.title === "Messenger" ? "Dzwoni " + name : "Messenger"; }, 700);
  document.body.insertAdjacentHTML("beforeend", '<div id="ring" role="dialog" aria-label="Połączenie przychodzące" style="position:fixed;top:80px"><h2>' + name + ' dzwoni do Ciebie</h2><div role="button" aria-label="Zamknij" class="ic"></div><div role="button" aria-label="Odrzuć" class="ic" onclick="calls.push(&quot;nie&quot;); hang()"></div><div role="button" aria-label="Zaakceptuj" class="ic" onclick="calls.push(&quot;tak&quot;); hang()"></div></div>'); };
window.hang = () => { clearInterval(ringer); document.title = "Messenger"; document.getElementById("ring")?.remove(); };
`;
